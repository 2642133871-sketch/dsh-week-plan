package com.dsh.planner.cli;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.Decision;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.dsh.planner.service.EngineLog;
import com.dsh.planner.service.FailureAttributor;
import com.dsh.planner.service.PlannerEngine;
import com.dsh.planner.service.ScheduleService;
import com.dsh.planner.validator.InputInspectionValidator;
import com.dsh.planner.validator.ScheduleValidator;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型流程收尾：对模型建议做最终校验并按用户决定写入。
 *
 * 对应任务书「用户在界面上逐条拍板后再写入终表」+「仍失败写入 failures.json」：
 *
 * - 模型建议先做完整校验（防模型绕过校验直接写文件）；
 * - 校验通过的按 decisions 分 confirmed（进 schedule_final.json）
 *   与 rejected（进 decisions.json，不进终表）；
 * - 校验失败的、以及模型漏给建议的任务 → failures.json（带归因）；
 * - 输出守恒检查（所有待办不重不漏）。
 *
 * attempts 语义说明：模型流程中引擎只做一次校验，
 * 重试次数由模型在 agent 循环里控制；这里对校验失败
 * 记录 attempts=1、信息不足/约束矛盾记录 attempts=0。
 */
public class CommitRunner implements ModeRunner {

    private static final Pattern TASK_ID_PATTERN =
            Pattern.compile("任务\\s*(\\d+)");

    private static final Pattern DATE_PATTERN =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public void run(CliOptions options) {

        List<Task> tasks =
                CliSupport.readTasks(options);

        Constraints constraints =
                CliSupport.readConstraints(options);

        Map<Integer, String> taskTexts =
                CliSupport.taskTexts(tasks);

        List<ScheduleSuggestion> suggestions =
                options.getSuggestionsFile() == null ||
                        options.getSuggestionsFile().isBlank()
                        ? List.of()
                        : CliSupport.readSuggestions(
                        options.getSuggestionsFile()
                );

        String decisionsPath =
                CliSupport.resolve(
                        options.getOutputDir(),
                        options.getDecisionsFile() == null ||
                                options.getDecisionsFile().isBlank()
                                ? CliSupport.DECISIONS_FILE
                                : options.getDecisionsFile()
                );

        Map<Integer, Decision> decisions =
                CliSupport.decisionMap(
                        CliSupport.readDecisions(
                                decisionsPath
                        )
                );

        String now =
                CliSupport.nowIso();

        ScheduleValidator validator =
                new ScheduleValidator();

        ScheduleService scheduleService =
                new ScheduleService();

        PlannerEngine engine =
                new PlannerEngine();

        InputInspectionValidator inputInspection =
                new InputInspectionValidator();

        // ==================================================
        // 按 task_id 归集建议（重复条目取第一次）
        // ==================================================

        Map<Integer, ScheduleSuggestion> byId =
                new LinkedHashMap<>();

        for (ScheduleSuggestion suggestion :
                suggestions) {

            if (suggestion != null &&
                    !byId.containsKey(
                            suggestion.getTaskId()
                    )) {

                byId.put(
                        suggestion.getTaskId(),
                        suggestion
                );
            }
        }

        // ==================================================
        // 逐条最终校验 + 决定分派
        // ==================================================

        List<FailureRecord> failures =
                new ArrayList<>();

        List<ScheduleSuggestion> confirmedCandidates =
                new ArrayList<>();

        List<Decision> normalized =
                new ArrayList<>();

        List<Integer> undecided =
                new ArrayList<>();

        Map<Integer, String> decidedAtMap =
                new HashMap<>();

        // 本次运行日志（decision / summary 节点）
        List<Map<String, Object>> runLog =
                new ArrayList<>();

        // 模型漏给建议的任务
        for (Task task : tasks) {

            if (task == null ||
                    byId.containsKey(
                            task.getTaskId()
                    )) {

                continue;
            }

            failures.add(
                    new FailureRecord(
                            task.getTaskId(),
                            0,
                            FailureAttributor.MODEL_ERROR,
                            task.getContent(),
                            "模型未给出该任务的排期建议"
                                    + "（建议列表缺少 task_id="
                                    + task.getTaskId()
                                    + "）。"
                    )
            );
        }

        for (ScheduleSuggestion suggestion :
                byId.values()) {

            List<String> messages =
                    new ArrayList<>();

            List<String> basicErrors =
                    validator.validateBasic(
                            suggestion
                    );

            List<String> infoErrors =
                    inputInspection.validate(
                            suggestion
                    );

            String attribution =
                    FailureAttributor.RULE_TOO_STRICT;

            int attempts = 1;

            if (!infoErrors.isEmpty()) {

                messages.addAll(infoErrors);
                attribution =
                        FailureAttributor.INPUT_PROBLEM;
                attempts = 0;

            } else if (!basicErrors.isEmpty()) {

                messages.addAll(basicErrors);
                attribution =
                        FailureAttributor.MODEL_ERROR;

            } else {

                messages.addAll(
                        scheduleService
                                .validateSuggestion(
                                        suggestion,
                                        constraints
                                )
                );

                messages.addAll(
                        engine.validateRuleLayer(
                                suggestion,
                                constraints
                        )
                );

                if (engine.isTaskConstraintImpossible(
                        suggestion,
                        constraints
                )) {

                    attribution =
                            FailureAttributor
                                    .INPUT_PROBLEM;
                    attempts = 0;
                }
            }

            if (!messages.isEmpty()) {

                failures.add(
                        new FailureRecord(
                                suggestion.getTaskId(),
                                attempts,
                                attribution,
                                taskTexts.getOrDefault(
                                        suggestion.getTaskId(),
                                        suggestion.getReason()
                                ),
                                String.join(
                                        "; ",
                                        messages
                                )
                        )
                );

                continue;
            }

            Decision decision =
                    decisions.get(
                            suggestion.getTaskId()
                    );

            if (decision == null) {

                undecided.add(
                        suggestion.getTaskId()
                );

                continue;
            }

            String status =
                    decision.isConfirmed()
                            ? ScheduleFinalRecord
                            .STATUS_CONFIRMED
                            : ScheduleFinalRecord
                            .STATUS_REJECTED;

            String decidedAt =
                    decision.getDecidedAt() == null ||
                            decision.getDecidedAt().isBlank()
                            ? now
                            : decision.getDecidedAt();

            // 用户确认/拒绝节点：stderr + JSON run_log 双通道
            String action =
                    decision.isConfirmed()
                            ? "confirmed"
                            : "rejected";

            String decisionMessage =
                    "task="
                            + suggestion.getTaskId()
                            + " action="
                            + action
                            + " decided_at="
                            + decidedAt;

            EngineLog.log("decision: " + decisionMessage);

            EngineLog.raw(
                    "[CONFIRM] task_id="
                            + suggestion.getTaskId()
            );

            Map<String, Object> decisionEntry =
                    new LinkedHashMap<>();

            decisionEntry.put(
                    "point",
                    "decision"
            );

            decisionEntry.put(
                    "task_id",
                    suggestion.getTaskId()
            );

            decisionEntry.put(
                    "action",
                    action
            );

            decisionEntry.put(
                    "message",
                    decisionMessage
            );

            runLog.add(decisionEntry);

            normalized.add(
                    new Decision(
                            suggestion.getTaskId(),
                            status,
                            decidedAt
                    )
            );

            if (decision.isConfirmed()) {

                confirmedCandidates.add(
                        suggestion
                );

                decidedAtMap.put(
                        suggestion.getTaskId(),
                        decidedAt
                );
            }
        }

        // ==================================================
        // confirmed 之间的联合检查（重叠 / 每日工时）
        // ==================================================

        Set<Integer> jointFailed =
                new HashSet<>();

        Map<Integer, String> jointReasons =
                new HashMap<>();

        for (String error :
                validator.validateNoOverlap(
                        confirmedCandidates
                )) {

            for (Integer taskId :
                    extractTaskIds(error)) {

                jointFailed.add(taskId);
                jointReasons.put(
                        taskId,
                        error
                );
            }
        }

        for (String error :
                validator.validateDailyWorkLimit(
                        confirmedCandidates,
                        constraints
                )) {

            String date =
                    extractDate(error);

            if (date == null) {
                continue;
            }

            for (ScheduleSuggestion candidate :
                    confirmedCandidates) {

                if (date.equals(
                        candidate.getDate()
                )) {

                    jointFailed.add(
                            candidate.getTaskId()
                    );

                    jointReasons.put(
                            candidate.getTaskId(),
                            error
                    );
                }
            }
        }

        List<ScheduleSuggestion> confirmedFinal =
                new ArrayList<>();

        for (ScheduleSuggestion candidate :
                confirmedCandidates) {

            if (jointFailed.contains(
                    candidate.getTaskId()
            )) {

                failures.add(
                        new FailureRecord(
                                candidate.getTaskId(),
                                1,
                                FailureAttributor
                                        .RULE_TOO_STRICT,
                                taskTexts.getOrDefault(
                                        candidate.getTaskId(),
                                        candidate.getReason()
                                ),
                                jointReasons.getOrDefault(
                                        candidate.getTaskId(),
                                        "与其他已确认安排冲突。"
                                )
                        )
                );

                continue;
            }

            confirmedFinal.add(candidate);
        }

        // ==================================================
        // 写文件
        // ==================================================

        List<ScheduleFinalRecord> schedule =
                new ArrayList<>();

        for (ScheduleSuggestion suggestion :
                confirmedFinal) {

            schedule.add(
                    ScheduleFinalRecord.of(
                            suggestion,
                            ScheduleFinalRecord
                                    .STATUS_CONFIRMED,
                            decidedAtMap.getOrDefault(
                                    suggestion.getTaskId(),
                                    now
                            )
                    )
            );
        }

        schedule.sort(
                Comparator
                        .comparing(
                                ScheduleFinalRecord::getDate,
                                Comparator.nullsLast(
                                        Comparator.naturalOrder()
                                )
                        )
                        .thenComparing(
                                ScheduleFinalRecord::getStartTime,
                                Comparator.nullsLast(
                                        Comparator.naturalOrder()
                                )
                        )
        );

        normalized.sort(
                Comparator.comparingInt(
                        Decision::getTaskId
                )
        );

        undecided.sort(
                Comparator.naturalOrder()
        );

        failures.sort(
                Comparator.comparingInt(
                        FailureRecord::getTaskId
                )
        );

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                CliSupport.SCHEDULE_FINAL_FILE,
                schedule
        );

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                CliSupport.FAILURES_FILE,
                failures
        );

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                CliSupport.DECISIONS_FILE,
                normalized
        );

        CliSupport.writeSnapshot(
                options.getOutputDir(),
                taskTexts
        );

        // ==================================================
        // 守恒检查
        // ==================================================

        Set<Integer> allIds =
                taskIds(tasks);

        Set<Integer> confirmedIds =
                recordIds(schedule);

        Set<Integer> rejectedIds =
                new HashSet<>();

        for (Decision decision : normalized) {

            if (decision != null &&
                    decision.isRejected()) {

                rejectedIds.add(
                        decision.getTaskId()
                );
            }
        }

        Set<Integer> undecidedIds =
                new HashSet<>(undecided);

        Set<Integer> failureIds =
                failureIds(failures);

        CliSupport.ConservationReport report =
                CliSupport.checkConservation(
                        allIds,
                        List.of(
                                confirmedIds,
                                rejectedIds,
                                undecidedIds,
                                failureIds
                        )
                );

        // ==================================================
        // 文件级完整性检查：写盘后的两个产物必须互斥且恰好覆盖
        // ==================================================

        CliSupport.FileIntegrityReport integrity =
                CliSupport.checkFileIntegrity(
                        allIds,
                        schedule,
                        failures,
                        rejectedIds,
                        undecidedIds
                );

        EngineLog.raw(
                "========== 文件完整性检查 =========="
        );

        EngineLog.raw(
                "schedule_final.json 与 failures.json "
                        + "的 task_id 互斥："
                        + (integrity.getInBoth().isEmpty()
                        ? "是"
                        : "否（同时出现："
                        + sorted(integrity.getInBoth())
                        + "）")
        );

        EngineLog.raw(
                "成功 " + integrity.getSuccessCount()
                        + " 条 / 失败 "
                        + integrity.getFailureCount()
                        + " 条"
        );

        EngineLog.raw(
                "全部待办恰好出现在两文件之一："
                        + (integrity.getMissingFromBoth().isEmpty()
                        ? "是"
                        : "否（两者之外："
                        + sorted(integrity.getMissingFromBoth())
                        + "）")
        );

        // ==================================================
        // 输出
        // ==================================================

        long rejectedCount =
                normalized.stream()
                        .filter(
                                Decision::isRejected
                        )
                        .count();

        // 处理结束汇总（commit 阶段每建议校验一次）
        String summaryMessage =
                "commit confirmed="
                        + schedule.size()
                        + " rejected="
                        + rejectedCount
                        + " undecided="
                        + undecided.size()
                        + " failed="
                        + failures.size()
                        + " total_calls="
                        + byId.size();

        EngineLog.log("summary: " + summaryMessage);

        Map<String, Object> summaryEntry =
                new LinkedHashMap<>();

        summaryEntry.put(
                "point",
                "summary"
        );

        summaryEntry.put(
                "message",
                summaryMessage
        );

        runLog.add(summaryEntry);

        if (options.isJsonStdout()) {

            var result =
                    mapper.createObjectNode();

            result.put(
                    "phase",
                    "commit"
            );

            result.set(
                    "schedule",
                    mapper.valueToTree(schedule)
            );

            result.set(
                    "decisions",
                    mapper.valueToTree(normalized)
            );

            result.set(
                    "undecided",
                    mapper.valueToTree(undecided)
            );

            result.set(
                    "failures",
                    mapper.valueToTree(failures)
            );

            var stats =
                    mapper.createObjectNode();

            stats.put(
                    "total_tasks",
                    tasks.size()
            );

            stats.put(
                    "confirmed",
                    schedule.size()
            );

            stats.put(
                    "rejected",
                    rejectedCount
            );

            stats.put(
                    "undecided",
                    undecided.size()
            );

            stats.put(
                    "failed",
                    failures.size()
            );

            stats.put(
                    "total_calls",
                    byId.size()
            );

            result.set(
                    "stats",
                    stats
            );

            result.set(
                    "run_log",
                    mapper.valueToTree(runLog)
            );

            var conservation =
                    mapper.createObjectNode();

            conservation.put(
                    "ok",
                    report.isOk()
            );

            conservation.set(
                    "missing",
                    mapper.valueToTree(
                            sorted(report.getMissing())
                    )
            );

            conservation.set(
                    "duplicated",
                    mapper.valueToTree(
                            sorted(report.getDuplicated())
                    )
            );

            result.set(
                    "conservation",
                    conservation
            );

            var fileIntegrity =
                    mapper.createObjectNode();

            fileIntegrity.put(
                    "ok",
                    integrity.isOk()
            );

            fileIntegrity.put(
                    "success_count",
                    integrity.getSuccessCount()
            );

            fileIntegrity.put(
                    "failure_count",
                    integrity.getFailureCount()
            );

            fileIntegrity.set(
                    "in_both",
                    mapper.valueToTree(
                            sorted(integrity.getInBoth())
                    )
            );

            fileIntegrity.set(
                    "missing",
                    mapper.valueToTree(
                            sorted(integrity.getMissingFromBoth())
                    )
            );

            result.set(
                    "file_integrity",
                    fileIntegrity
            );

            CliSupport.printStdoutJson(
                    result,
                    System.out
            );

        } else if (!options.isQuiet()) {

            System.out.println(
                    "========== 模型建议提交（commit） =========="
            );

            System.out.println(
                    "确认：" + schedule.size()
                            + " 条，拒绝："
                            + rejectedCount
                            + " 条，未决定："
                            + undecided.size()
                            + " 条，失败："
                            + failures.size()
                            + " 条。"
            );

            System.out.println(
                    report.isOk()
                            ? "任务完整性检查通过：不重不漏。"
                            : "警告：缺失 "
                            + report.getMissing()
                            + "，重复 "
                            + report.getDuplicated()
            );
        }
    }

    private Set<Integer> extractTaskIds(
            String error) {

        Set<Integer> ids =
                new HashSet<>();

        if (error == null) {
            return ids;
        }

        Matcher matcher =
                TASK_ID_PATTERN.matcher(error);

        while (matcher.find()) {

            try {

                ids.add(
                        Integer.parseInt(
                                matcher.group(1)
                        )
                );

            } catch (NumberFormatException ignored) {
            }
        }

        return ids;
    }

    private String extractDate(
            String error) {

        if (error == null) {
            return null;
        }

        Matcher matcher =
                DATE_PATTERN.matcher(error);

        if (matcher.find()) {
            return matcher.group();
        }

        return null;
    }

    private Set<Integer> taskIds(
            List<Task> tasks) {

        Set<Integer> ids =
                new HashSet<>();

        for (Task task : tasks) {

            if (task != null) {
                ids.add(task.getTaskId());
            }
        }

        return ids;
    }

    private Set<Integer> recordIds(
            List<ScheduleFinalRecord> records) {

        Set<Integer> ids =
                new HashSet<>();

        for (ScheduleFinalRecord record : records) {

            if (record != null) {
                ids.add(record.getTaskId());
            }
        }

        return ids;
    }

    private Set<Integer> failureIds(
            List<FailureRecord> failures) {

        Set<Integer> ids =
                new HashSet<>();

        for (FailureRecord failure : failures) {

            if (failure != null) {
                ids.add(failure.getTaskId());
            }
        }

        return ids;
    }

    private List<Integer> sorted(
            Set<Integer> ids) {

        List<Integer> list =
                new ArrayList<>(ids);

        list.sort(
                Comparator.naturalOrder()
        );

        return list;
    }
}
