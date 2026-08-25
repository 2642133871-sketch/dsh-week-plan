package com.dsh.planner.cli;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.dsh.planner.service.DeepSeekModelService;
import com.dsh.planner.service.EngineLog;
import com.dsh.planner.service.ModelScheduleFlow;
import com.dsh.planner.service.PlannerEngine;
import com.dsh.planner.service.ScheduleSuggestionGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.PrintStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 两阶段流程之一：生成「待确认队列」。
 *
 * 对应任务书：模型出建议 → 三层校验 → 最多 3 次重试 →
 * 校验通过的全部进入 pending.json 等待用户逐条确认，
 * 仍失败的写入 failures.json。此阶段不写 schedule_final.json
 * （用户在界面上逐条拍板后，由 finalize 模式写入终表）。
 *
 * 增量重排：--incremental 对比 tasks_snapshot.json 自动找出
 * 改动的任务，或 --only-task-ids 显式指定；只重跑这些任务，
 * 已确认的终表条目作为「已占用时段」参与重叠 / 日工时检查。
 */
public class ProposeRunner implements ModeRunner {

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public void run(CliOptions options) {

        List<Task> tasks =
                CliSupport.readTasks(options);

        Constraints constraints =
                CliSupport.readConstraints(options);

        Map<Integer, String> taskTexts =
                CliSupport.taskTexts(tasks);

        LocalDate weekStart =
                CliSupport.weekStart(constraints);

        boolean incremental =
                options.isIncremental()
                        ||
                        !options.getOnlyTaskIds()
                                .isEmpty();

        Set<Integer> rerunTaskIds = null;

        Map<Integer, String> beforeTexts =
                new LinkedHashMap<>();

        Map<String, String> snapshot =
                Map.of();

        List<ScheduleSuggestion> lockedSchedule =
                List.of();

        List<ScheduleSuggestion> oldPending =
                List.of();

        List<FailureRecord> oldFailures =
                List.of();

        if (incremental) {

            rerunTaskIds =
                    new LinkedHashSet<>();

            if (options.isIncremental()) {

                snapshot =
                        CliSupport.readSnapshot(
                                options.getOutputDir()
                        );

                rerunTaskIds.addAll(
                        diffWithSnapshot(
                                snapshot,
                                taskTexts
                        )
                );
            }

            rerunTaskIds.addAll(
                    options.getOnlyTaskIds()
            );

            // 重跑任务的「修改前原文」（来自快照），供验收块展示；
            // 快照缺失 / 显式指定时可能为 null（“无记录”）。
            for (Integer taskId : rerunTaskIds) {

                beforeTexts.put(
                        taskId,
                        snapshot.get(
                                String.valueOf(taskId)
                        )
                );
            }

            lockedSchedule =
                    CliSupport.finalRecordsAsSuggestions(
                            CliSupport.readFinalRecords(
                                    CliSupport.resolve(
                                            options.getOutputDir(),
                                            CliSupport
                                                    .SCHEDULE_FINAL_FILE
                                    )
                            )
                    );

            oldPending =
                    CliSupport.readSuggestions(
                            CliSupport.resolve(
                                    options.getOutputDir(),
                                    pendingFileName(
                                            options
                                    )
                            )
                    );

            oldFailures =
                    CliSupport.readFailures(
                            CliSupport.resolve(
                                    options.getOutputDir(),
                                    CliSupport.FAILURES_FILE
                            )
                    );
        }

        // ==================================================
        // 生成建议 / 校验 / 重试 / 归因
        //
        // 两种来源：
        // 1. --model deepseek：DeepSeek 逐任务生成 + 校验错误回灌（最多 3 轮），
        //    支持增量（只对重跑任务调用模型）；
        //    --model mock：离线确定性假模型，走同一真实调用入口（验收录制）。
        //    无 key / 调用失败自动回退规则生成器。
        // 2. 默认：确定性规则生成器 + 替代时间搜索重试。
        // ==================================================

        boolean modelMode =
                options.isModelMode()
                        || options.isMockModelMode();

        List<ScheduleSuggestion> suggestions;

        List<FailureRecord> newFailures =
                List.of();

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> finalSchedule =
                List.of();

        int totalCalls = 0;

        Map<Integer, Integer> llmCallsByTask =
                new LinkedHashMap<>();

        int llmTotalCalls = 0;

        int cumulativeCalls = 0;

        List<Map<String, Object>> runLog =
                new ArrayList<>();

        if (modelMode) {

            try {

                DeepSeekModelService service =
                        options.isMockModelMode()
                                ? DeepSeekModelService.fromMock()
                                : DeepSeekModelService.fromEnv();

                ModelScheduleFlow flow =
                        new ModelScheduleFlow(
                                service
                        );

                ModelScheduleFlow.Result modelResult =
                        incremental
                                ? flow.runIncremental(
                                tasks,
                                constraints,
                                lockedSchedule,
                                rerunTaskIds
                        )
                                : flow.run(
                                tasks,
                                constraints
                        );

                suggestions =
                        modelResult.getAccepted();

                newFailures =
                        modelResult.getFailures();

                finalSchedule =
                        suggestions;

                totalCalls =
                        modelResult.getApiCalls();

                llmCallsByTask =
                        new LinkedHashMap<>(
                                service.getCallsByTask()
                        );

                llmTotalCalls =
                        service.getTotalCalls();

                cumulativeCalls =
                        DeepSeekModelService.getCumulativeCalls();

                runLog =
                        new ArrayList<>(
                                modelResult.getRunLog()
                        );

            } catch (Exception e) {

                EngineLog.log(
                        "warn: DeepSeek 模型不可用（"
                                + e.getMessage()
                                + "），回退规则生成器"
                );

                modelMode = false;
            }
        }

        if (!modelMode) {

            ScheduleSuggestionGenerator generator =
                    new ScheduleSuggestionGenerator();

            suggestions =
                    generator.generate(
                            tasks,
                            weekStart
                    );

            finalSchedule =
                    incremental
                            ? engine.buildValidScheduleIncremental(
                            suggestions,
                            constraints,
                            taskTexts,
                            lockedSchedule,
                            rerunTaskIds
                    )
                            : engine.buildValidSchedule(
                            suggestions,
                            constraints,
                            taskTexts
                    );

            newFailures =
                    engine.getFailures();

            totalCalls =
                    engine.getScheduleCalls();

            runLog =
                    new ArrayList<>(
                            engine.getRunLog()
                    );
        }

        // ==================================================
        // 运行日志：增量重跑节点（规则 / 模型两种模式都打）
        // ==================================================

        if (incremental) {

            String message =
                    "增量重排，当前仅重跑 "
                            + rerunTaskIds.size()
                            + " 条 ("
                            + rerunTaskIds
                            + ")，总调用次数: "
                            + totalCalls;

            EngineLog.log("incremental: " + message);

            Map<String, Object> entry =
                    new LinkedHashMap<>();

            entry.put(
                    "point",
                    "incremental"
            );

            entry.put(
                    "task_ids",
                    new ArrayList<>(rerunTaskIds)
            );

            entry.put(
                    "total_calls",
                    totalCalls
            );

            entry.put(
                    "message",
                    message
            );

            runLog.add(entry);
        }

        // ==================================================
        // 守恒检查：待确认 ∪ 失败 恰好覆盖全部待办，不重不漏。
        //
        // 增量轮同样成立：已确认的条目仍保留在 pending 队列里
        // （队列语义：终表由 finalize 按 decisions 决定），
        // 因此不会出现"锁定条目被判缺失"的误报。
        // ==================================================

        List<ScheduleSuggestion> pending =
                new ArrayList<>();

        List<FailureRecord> failures =
                new ArrayList<>();

        if (incremental) {

            for (ScheduleSuggestion suggestion :
                    finalSchedule) {

                if (suggestion != null &&
                        rerunTaskIds.contains(
                                suggestion.getTaskId()
                        )
                        &&
                        taskTexts.containsKey(
                                suggestion.getTaskId()
                        )) {

                    pending.add(suggestion);
                }
            }

            for (ScheduleSuggestion suggestion :
                    oldPending) {

                if (suggestion != null &&
                        !rerunTaskIds.contains(
                                suggestion.getTaskId()
                        )) {

                    pending.add(suggestion);
                }
            }

            failures.addAll(
                    newFailures
            );

            for (FailureRecord failure :
                    oldFailures) {

                if (failure != null &&
                        !rerunTaskIds.contains(
                                failure.getTaskId()
                        )) {

                    failures.add(failure);
                }
            }

        } else {

            pending.addAll(finalSchedule);
            failures.addAll(newFailures);
        }

        pending.sort(
                Comparator
                        .comparing(
                                ScheduleSuggestion::getDate,
                                Comparator.nullsLast(
                                        Comparator.naturalOrder()
                                )
                        )
                        .thenComparing(
                                ScheduleSuggestion::getStartTime,
                                Comparator.nullsLast(
                                        Comparator.naturalOrder()
                                )
                        )
        );

        failures.sort(
                Comparator.comparingInt(
                        FailureRecord::getTaskId
                )
        );

        // 其他任务（非重跑集合）的排期是否与本次运行前完全一致：
        // 由 oldPending / oldFailures 与新一轮 pending / failures
        // 逐条比对得出，作为「增量重跑验收」的真实依据。
        boolean othersScheduleUnchanged =
                !incremental
                        ? true
                        : othersScheduleUnchanged(
                        oldPending,
                        oldFailures,
                        pending,
                        failures,
                        rerunTaskIds
                );

        // ==================================================
        // 模型调用统计 / 增量检查 / 增量重跑验收（真实调用入口
        // 打点后的汇总；规则模式下全为 0——没有真实模型调用）
        // ==================================================

        printModelCallStats(
                tasks,
                llmCallsByTask,
                llmTotalCalls,
                cumulativeCalls,
                incremental,
                rerunTaskIds,
                beforeTexts,
                taskTexts,
                othersScheduleUnchanged
        );

        // ==================================================
        // 守恒检查：待确认 ∪ 失败 恰好覆盖全部待办，不重不漏。
        //
        // 增量轮同样成立：已确认的条目仍保留在 pending 队列里
        // （队列语义：终表由 finalize 按 decisions 决定），
        // 因此不会出现"锁定条目被判缺失"的误报。
        // ==================================================

        Set<Integer> allIds =
                new LinkedHashSet<>();

        for (Task task : tasks) {

            if (task != null) {
                allIds.add(task.getTaskId());
            }
        }

        Set<Integer> pendingIds =
                new LinkedHashSet<>();

        for (ScheduleSuggestion suggestion : pending) {

            if (suggestion != null) {
                pendingIds.add(suggestion.getTaskId());
            }
        }

        Set<Integer> failureIds =
                new LinkedHashSet<>();

        for (FailureRecord failure : failures) {

            if (failure != null) {
                failureIds.add(failure.getTaskId());
            }
        }

        CliSupport.ConservationReport report =
                CliSupport.checkConservation(
                        allIds,
                        List.of(
                                pendingIds,
                                failureIds
                        )
                );

        String conservationMessage =
                report.isOk()
                        ? "待确认+失败覆盖全部待办，不重不漏"
                        : "缺失 " + sortedIds(report.getMissing())
                                + "，重复 "
                                + sortedIds(report.getDuplicated());

        EngineLog.log(
                "conservation: " + conservationMessage
        );

        // ==================================================
        // 写文件
        // ==================================================

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                pendingFileName(options),
                pending
        );

        CliSupport.writeJsonFile(
                options.getOutputDir(),
                CliSupport.FAILURES_FILE,
                failures
        );

        CliSupport.writeSnapshot(
                options.getOutputDir(),
                taskTexts
        );

        // ==================================================
        // 输出
        // ==================================================

        if (options.isJsonStdout()) {

            var result =
                    mapper.createObjectNode();

            result.put(
                    "phase",
                    "propose"
            );

            result.set(
                    "pending",
                    mapper.valueToTree(pending)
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
                    "pending",
                    pending.size()
            );

            stats.put(
                    "failed",
                    failures.size()
            );

            stats.put(
                    "locked",
                    lockedSchedule.size()
            );

            stats.put(
                    "total_calls",
                    totalCalls
            );

            stats.put(
                    "llm_total_calls",
                    llmTotalCalls
            );

            // 本次请求的真实模型调用次数（= llm_total_calls 语义别名）
            // 与 JVM / session 级累计值，区分"本次 1 次"与"历史累计 N 次"。
            stats.put(
                    "request_calls",
                    llmTotalCalls
            );

            stats.put(
                    "cumulative_calls",
                    cumulativeCalls
            );

            var llmByTask =
                    mapper.createObjectNode();

            for (Task task : sortedTasks(tasks)) {

                llmByTask.put(
                        String.valueOf(
                                task.getTaskId()
                        ),
                        llmCallsByTask.getOrDefault(
                                task.getTaskId(),
                                0
                        )
                );
            }

            stats.set(
                    "llm_calls_by_task",
                    llmByTask
            );

            stats.put(
                    "rerun_count",
                    rerunTaskIds == null
                            ? 0
                            : rerunTaskIds.size()
            );

            var rerun =
                    mapper.createArrayNode();

            if (rerunTaskIds != null) {

                rerunTaskIds.stream()
                        .sorted()
                        .forEach(rerun::add);
            }

            stats.set(
                    "rerun_task_ids",
                    rerun
            );

            // 增量重跑验收字段：重跑任务调用数 / 其他任务调用数 /
            // 其他任务排期是否保持不变 / 修改前后任务原文。
            int rerunCalls = 0;

            if (rerunTaskIds != null) {

                for (Integer taskId : rerunTaskIds) {

                    rerunCalls += llmCallsByTask.getOrDefault(
                            taskId,
                            0
                    );
                }
            }

            stats.put(
                    "rerun_calls",
                    rerunCalls
            );

            stats.put(
                    "others_calls",
                    Math.max(
                            0,
                            llmTotalCalls - rerunCalls
                    )
            );

            stats.put(
                    "others_schedule_unchanged",
                    othersScheduleUnchanged
            );

            var textChanges =
                    mapper.createArrayNode();

            if (rerunTaskIds != null) {

                rerunTaskIds.stream()
                        .sorted()
                        .forEach(taskId -> {

                            var change =
                                    mapper.createObjectNode();

                            change.put(
                                    "task_id",
                                    taskId
                            );

                            change.put(
                                    "before",
                                    beforeTexts.get(taskId)
                            );

                            change.put(
                                    "after",
                                    taskTexts.get(taskId)
                            );

                            textChanges.add(change);
                        });
            }

            stats.set(
                    "task_text_changes",
                    textChanges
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
                            sortedIds(report.getMissing())
                    )
            );

            conservation.set(
                    "duplicated",
                    mapper.valueToTree(
                            sortedIds(report.getDuplicated())
                    )
            );

            result.set(
                    "conservation",
                    conservation
            );

            CliSupport.printStdoutJson(
                    result,
                    System.out
            );

        } else if (!options.isQuiet()) {

            System.out.println(
                    "========== 待确认队列（propose） =========="
            );

            System.out.println(
                    "待确认：" + pending.size()
                            + " 条，失败："
                            + failures.size()
                            + " 条。"
            );

            if (rerunTaskIds != null) {

                System.out.println(
                        "本次重跑任务："
                                + rerunTaskIds
                );
            }

            System.out.println(
                    report.isOk()
                            ? "任务完整性检查通过：不重不漏。"
                            : "守恒警告：" + conservationMessage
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

    private List<Integer> sortedIds(
            Set<Integer> ids) {

        List<Integer> list =
                new ArrayList<>(ids);

        list.sort(
                Comparator.naturalOrder()
        );

        return list;
    }

    private List<Task> sortedTasks(
            List<Task> tasks) {

        List<Task> list =
                new ArrayList<>(tasks);

        list.sort(
                Comparator.comparingInt(
                        Task::getTaskId
                )
        );

        return list;
    }

    /**
     * 打印验收要求的「模型调用统计 / 增量重排 / 增量检查 / 增量重跑验收」四个块。
     *
     * 数据来自 DeepSeekModelService 真实调用入口的统计
     * （规则模式下无真实模型调用，全部为 0）。
     */
    private void printModelCallStats(
            List<Task> tasks,
            Map<Integer, Integer> llmCallsByTask,
            int llmTotalCalls,
            int cumulativeCalls,
            boolean incremental,
            Set<Integer> rerunTaskIds,
            Map<Integer, String> beforeTexts,
            Map<Integer, String> taskTexts,
            boolean othersScheduleUnchanged) {

        EngineLog.raw(
                "========== 模型调用统计 =========="
        );

        EngineLog.raw(
                "总模型调用次数：" + llmTotalCalls
        );

        EngineLog.raw(
                "本次请求调用（request_calls）："
                        + llmTotalCalls
                        + " 次"
        );

        EngineLog.raw(
                "全局累计调用（cumulative_calls）："
                        + cumulativeCalls
                        + " 次"
        );

        for (Task task : sortedTasks(tasks)) {

            EngineLog.raw(
                    "task_id="
                            + task.getTaskId()
                            + " -> "
                            + llmCallsByTask.getOrDefault(
                            task.getTaskId(),
                            0
                    )
                            + " 次"
            );
        }

        if (!incremental ||
                rerunTaskIds == null ||
                rerunTaskIds.isEmpty()) {

            return;
        }

        List<Integer> rerun =
                sortedIds(rerunTaskIds);

        int rerunCalls = 0;

        for (Integer taskId : rerun) {

            rerunCalls += llmCallsByTask.getOrDefault(
                    taskId,
                    0
            );
        }

        int othersCalls =
                Math.max(
                        0,
                        llmTotalCalls - rerunCalls
                );

        EngineLog.raw(
                "========== 增量重排 =========="
        );

        for (Integer taskId : rerun) {

            EngineLog.raw(
                    "修改任务：task_id=" + taskId
            );

            String before =
                    beforeTexts == null
                            ? null
                            : beforeTexts.get(taskId);

            String after =
                    taskTexts == null
                            ? null
                            : taskTexts.get(taskId);

            if (before != null || after != null) {

                EngineLog.raw(
                        "修改前任务内容："
                                + (before == null
                                ? "（无快照记录）"
                                : before)
                );

                EngineLog.raw(
                        "修改后任务内容："
                                + (after == null
                                ? "（任务已删除）"
                                : after)
                );
            }
        }

        EngineLog.raw(
                "========== 增量检查 =========="
        );

        EngineLog.raw(
                "修改任务："
                        + rerun.stream()
                        .map(
                                id -> "task_id=" + id
                        )
                        .collect(
                                java.util.stream.Collectors
                                        .joining(", ")
                        )
        );

        EngineLog.raw(
                "重新调用模型："
                        + (rerunCalls > 0 ? "是" : "否")
        );

        for (Integer taskId : rerun) {

            EngineLog.raw(
                    "task_id=" + taskId
                            + " 本次新增模型调用："
                            + llmCallsByTask.getOrDefault(
                            taskId,
                            0
                    )
                            + " 次"
            );
        }

        EngineLog.raw(
                "其他任务重新调用模型："
                        + (othersCalls > 0 ? "是" : "否")
        );

        EngineLog.raw(
                "其他任务本次新增模型调用："
                        + othersCalls
                        + " 次"
        );

        EngineLog.raw(
                "其他任务结果保持不变："
                        + (othersScheduleUnchanged ? "是" : "否")
        );

        EngineLog.raw(
                "========== 增量重跑验收 =========="
        );

        EngineLog.raw(
                "修改任务："
                        + rerun.stream()
                        .map(
                                id -> "task_id=" + id
                        )
                        .collect(
                                java.util.stream.Collectors
                                        .joining(", ")
                        )
        );

        EngineLog.raw(
                "本次模型调用（request_calls）："
                        + llmTotalCalls
                        + " 次"
        );

        for (Integer taskId : rerun) {

            EngineLog.raw(
                    "task_id=" + taskId
                            + "："
                            + llmCallsByTask.getOrDefault(
                            taskId,
                            0
                    )
                            + " 次"
            );
        }

        EngineLog.raw(
                "其他 "
                        + Math.max(
                        0,
                        tasks.size() - rerun.size()
                )
                        + " 个任务："
                        + othersCalls
                        + " 次"
        );

        EngineLog.raw(
                "其他任务是否重新调用："
                        + (othersCalls > 0 ? "是" : "否")
        );

        EngineLog.raw(
                "其他任务排期是否变化："
                        + (othersScheduleUnchanged ? "否" : "是")
        );

        if (llmTotalCalls == 0) {

            EngineLog.raw(
                    "增量验收：N/A（规则模式无真实模型调用）"
            );

        } else if (rerunCalls > 0
                && othersCalls == 0
                && othersScheduleUnchanged) {

            EngineLog.raw(
                    "增量验收：PASS"
            );

        } else {

            EngineLog.raw(
                    "增量验收：FAIL"
                            + "（重跑任务调用="
                            + rerunCalls
                            + "，其他任务调用="
                            + othersCalls
                            + "，其他任务排期不变="
                            + othersScheduleUnchanged
                            + "）"
            );
        }
    }

    /**
     * 比对本次运行前后「非重跑任务」的排期与失败记录是否完全一致。
     *
     * 增量重跑只处理重跑集合：老队列里非重跑条目原样保留、重跑条目
     * 换成新结果；任何非重跑条目的日期 / 起止时间 / 优先级或失败
     * 归因发生变化，本方法都返回 false（增量验收据此判定 FAIL）。
     */
    private boolean othersScheduleUnchanged(
            List<ScheduleSuggestion> oldPending,
            List<FailureRecord> oldFailures,
            List<ScheduleSuggestion> newPending,
            List<FailureRecord> newFailures,
            Set<Integer> rerunTaskIds) {

        List<Integer> others = new ArrayList<>();

        for (ScheduleSuggestion suggestion :
                oldPending) {

            if (suggestion != null &&
                    !rerunTaskIds.contains(
                            suggestion.getTaskId()
                    )) {

                others.add(
                        suggestion.getTaskId()
                );
            }
        }

        for (FailureRecord failure :
                oldFailures) {

            if (failure != null &&
                    !rerunTaskIds.contains(
                            failure.getTaskId()
                    )) {

                others.add(
                        failure.getTaskId()
                );
            }
        }

        for (Integer taskId : others) {

            ScheduleSuggestion beforePending =
                    findSuggestion(
                            oldPending,
                            taskId
                    );

            ScheduleSuggestion afterPending =
                    findSuggestion(
                            newPending,
                            taskId
                    );

            if (!suggestionEquals(
                    beforePending,
                    afterPending
            )) {

                return false;
            }

            FailureRecord beforeFailure =
                    findFailure(
                            oldFailures,
                            taskId
                    );

            FailureRecord afterFailure =
                    findFailure(
                            newFailures,
                            taskId
                    );

            if (!failureEquals(
                    beforeFailure,
                    afterFailure
            )) {

                return false;
            }
        }

        return true;
    }

    private boolean suggestionEquals(
            ScheduleSuggestion a,
            ScheduleSuggestion b) {

        if (a == null || b == null) {

            return a == b;
        }

        return a.getTaskId() == b.getTaskId()
                && eq(a.getDate(), b.getDate())
                && eq(a.getStartTime(), b.getStartTime())
                && eq(a.getEndTime(), b.getEndTime())
                && eq(a.getPriority(), b.getPriority());
    }

    private boolean failureEquals(
            FailureRecord a,
            FailureRecord b) {

        if (a == null || b == null) {

            return a == b;
        }

        return a.getTaskId() == b.getTaskId()
                && eq(a.getAttribution(), b.getAttribution())
                && eq(a.getEvidence(), b.getEvidence());
    }

    private boolean eq(
            String a,
            String b) {

        return a == null ? b == null : a.equals(b);
    }

    private ScheduleSuggestion findSuggestion(
            List<ScheduleSuggestion> list,
            int taskId) {

        if (list == null) {

            return null;
        }

        for (ScheduleSuggestion suggestion : list) {

            if (suggestion != null &&
                    suggestion.getTaskId() == taskId) {

                return suggestion;
            }
        }

        return null;
    }

    private FailureRecord findFailure(
            List<FailureRecord> list,
            int taskId) {

        if (list == null) {

            return null;
        }

        for (FailureRecord failure : list) {

            if (failure != null &&
                    failure.getTaskId() == taskId) {

                return failure;
            }
        }

        return null;
    }

    /**
     * 对比任务原文快照，找出内容有变化的 task_id。
     *
     * 快照缺失（首次运行）时视为全部变化。
     */
    private Set<Integer> diffWithSnapshot(
            Map<String, String> snapshot,
            Map<Integer, String> taskTexts) {

        Set<Integer> changed =
                new LinkedHashSet<>();

        if (snapshot.isEmpty()) {

            changed.addAll(
                    taskTexts.keySet()
            );

            return changed;
        }

        for (Map.Entry<Integer, String> entry :
                taskTexts.entrySet()) {

            String oldText =
                    snapshot.get(
                            String.valueOf(
                                    entry.getKey()
                            )
                    );

            String newText =
                    entry.getValue();

            if (oldText == null ||
                    !oldText.equals(newText)) {

                changed.add(
                        entry.getKey()
                );
            }
        }

        // 快照里有、当前任务里已经没有的编号（任务被删除）：
        // 同样需要重跑，否则旧待确认/失败记录会残留，破坏守恒。
        for (String key : snapshot.keySet()) {

            int snapshotId;

            try {

                snapshotId =
                        Integer.parseInt(key);

            } catch (NumberFormatException e) {

                continue;
            }

            if (!taskTexts.containsKey(
                    snapshotId
            )) {

                changed.add(
                        snapshotId
                );

                EngineLog.log(
                        "warn: 任务 " + snapshotId
                                + " 已从任务列表中删除，重跑清理旧记录"
                );
            }
        }

        return changed;
    }

    private PrintStream realOut(
            CliOptions options) {

        if (options.isJsonStdout()) {
            return System.out;
        }

        return System.out;
    }
}
