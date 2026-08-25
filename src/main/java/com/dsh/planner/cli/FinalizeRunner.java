package com.dsh.planner.cli;

import com.dsh.planner.model.Decision;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.dsh.planner.service.EngineLog;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 两阶段流程之二：按用户决定写入终表。
 *
 * 对应任务书「仅确认写入终表」：
 *
 * - confirmed → schedule_final.json（六字段 + status=confirmed + decided_at）
 * - rejected  → decisions.json（不在终表中出现）
 * - 未决定的  → 保持 pending，等待下次决定
 *
 * failures.json 沿用 propose 阶段的结果原样写出。
 */
public class FinalizeRunner implements ModeRunner {

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public void run(CliOptions options) {

        List<Task> tasks =
                CliSupport.readTasks(options);

        String pendingPath =
                CliSupport.resolve(
                        options.getOutputDir(),
                        pendingFileName(
                                options
                        )
                );

        String decisionsPath =
                CliSupport.resolve(
                        options.getOutputDir(),
                        options.getDecisionsFile() == null ||
                                options.getDecisionsFile().isBlank()
                                ? CliSupport.DECISIONS_FILE
                                : options.getDecisionsFile()
                );

        List<ScheduleSuggestion> pending =
                CliSupport.readSuggestions(
                        pendingPath
                );

        Map<Integer, Decision> decisions =
                CliSupport.decisionMap(
                        CliSupport.readDecisions(
                                decisionsPath
                        )
                );

        List<FailureRecord> failures =
                CliSupport.readFailures(
                        CliSupport.resolve(
                                options.getOutputDir(),
                                CliSupport.FAILURES_FILE
                        )
                );

        String now =
                CliSupport.nowIso();

        List<ScheduleFinalRecord> schedule =
                new ArrayList<>();

        List<Decision> normalized =
                new ArrayList<>();

        List<Integer> undecided =
                new ArrayList<>();

        List<Map<String, Object>> runLog =
                new ArrayList<>();

        for (ScheduleSuggestion suggestion :
                pending) {

            if (suggestion == null) {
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

                schedule.add(
                        ScheduleFinalRecord.of(
                                suggestion,
                                ScheduleFinalRecord
                                        .STATUS_CONFIRMED,
                                decidedAt
                        )
                );
            }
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

        // ==================================================
        // 写文件：终表只含 confirmed
        // ==================================================

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                CliSupport.SCHEDULE_FINAL_FILE,
                schedule
        );

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                CliSupport.DECISIONS_FILE,
                normalized
        );

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                CliSupport.FAILURES_FILE,
                failures
        );

        // ==================================================
        // 守恒检查
        // ==================================================

        Set<Integer> allIds =
                taskIds(tasks);

        Set<Integer> confirmedIds =
                taskIdsOfRecords(schedule);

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
                taskIdsOfFailures(failures);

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

        // 处理结束汇总（finalize 阶段不重新调度，total_calls=0）
        String summaryMessage =
                "finalize confirmed="
                        + schedule.size()
                        + " rejected="
                        + rejectedCount
                        + " undecided="
                        + undecided.size()
                        + " failed="
                        + failures.size()
                        + " total_calls=0";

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
                    "finalize"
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
                    0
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
                    "========== 写入终表（finalize） =========="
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

    private String pendingFileName(
            CliOptions options) {

        String pendingFile =
                options.getPendingFile();

        return pendingFile == null ||
                pendingFile.isBlank()
                ? CliSupport.PENDING_FILE
                : pendingFile;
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

    private Set<Integer> taskIdsOfRecords(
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

    private Set<Integer> taskIdsOfFailures(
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
