package com.dsh.planner.service;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.dsh.planner.validator.InputInspectionValidator;
import com.dsh.planner.validator.ScheduleValidator;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 模型建议流程（逐任务）：对每一个 task_id 单独调用模型——
 * 生成（suggest）→ 三层校验 + 与已占用安排的联合检查 → 校验失败把
 * 具体错误回灌模型修正（fix，最多 3 轮）→ 通过进待确认队列 /
 * 仍失败进 failures.json（归因 model_error / input_problem /
 * rule_too_strict）。
 *
 * <p>增量语义（{@link #runIncremental}）：只对 rerunTaskIds 里的任务
 * 走「建议 → 校验 → 确认」流程并调用模型；其余任务的已确认安排
 * （lockedSchedule）只作为「已占用时段」参与新建议的重叠 / 日工时
 * 检查，<b>不重新调用模型、不重新生成建议、不重新校验、不重新确认</b>。
 * 每次模型调用都发生在 {@link DeepSeekModelService#callModel} 真实
 * 入口并打印 [LLM CALL] task_id=… 行——不是"全部重算再比较"。</p>
 */
public class ModelScheduleFlow {

    private static final int MAX_ROUNDS = 3;

    private final DeepSeekModelService model;

    private final ScheduleValidator validator;

    private final InputInspectionValidator inputInspection;

    private final ScheduleService scheduleService;

    private final PlannerEngine engine;

    private int lastLoggedCalls = 0;

    public ModelScheduleFlow(DeepSeekModelService model) {
        this.model = model;
        this.validator = new ScheduleValidator();
        this.inputInspection = new InputInspectionValidator();
        this.scheduleService = new ScheduleService();
        this.engine = new PlannerEngine();
    }

    /** 模型流程结果：通过的建议 + 失败记录 + 真实模型调用次数。 */
    public static class Result {

        private final List<ScheduleSuggestion> accepted;

        private final List<FailureRecord> failures;

        private final int apiCalls;

        private final List<Map<String, Object>> runLog;

        public Result(
                List<ScheduleSuggestion> accepted,
                List<FailureRecord> failures,
                int apiCalls,
                List<Map<String, Object>> runLog) {
            this.accepted = accepted;
            this.failures = failures;
            this.apiCalls = apiCalls;
            this.runLog = runLog;
        }

        public List<ScheduleSuggestion> getAccepted() {

            return accepted;
        }

        public List<FailureRecord> getFailures() {

            return failures;
        }

        public int getApiCalls() {

            return apiCalls;
        }

        public List<Map<String, Object>> getRunLog() {

            return runLog;
        }
    }

    /**
     * 全量运行：按任务编号顺序逐任务走「建议 → 校验 → 回灌修正」。
     *
     * @throws Exception 模型不可用（无 key / 网络故障 / 解析失败），
     *                   由调用方决定回退规则引擎
     */
    public Result run(
            List<Task> tasks,
            Constraints constraints) throws Exception {

        model.markIncrementalRun(
                false,
                null
        );

        lastLoggedCalls = 0;

        Map<Integer, String> taskTexts =
                texts(tasks);

        List<ScheduleSuggestion> occupied =
                new ArrayList<>();

        List<ScheduleSuggestion> accepted =
                new ArrayList<>();

        List<FailureRecord> failures =
                new ArrayList<>();

        List<Map<String, Object>> runLog =
                new ArrayList<>();

        for (Task task : sorted(tasks)) {

            if (task == null) {
                continue;
            }

            processTask(
                    task,
                    constraints,
                    taskTexts,
                    occupied,
                    accepted,
                    failures,
                    runLog
            );
        }

        finish(
                runLog,
                accepted,
                failures
        );

        return new Result(
                accepted,
                failures,
                model.getTotalCalls(),
                runLog
        );
    }

    /**
     * 增量运行：只对 rerunTaskIds 中的任务重新「建议 → 校验 → 确认」。
     *
     * <p>lockedSchedule 里<b>非重跑</b>任务的条目原样作为已占用时段
     * （不重新校验其自身合法性），重跑任务自己的旧条目被丢弃，
     * 由新结果决定去留。返回的 accepted / failures 只含重跑任务——
     * 合并（旧结果保留 + 新结果替换）由调用方（ProposeRunner）完成。</p>
     *
     * @param tasks         当前任务列表（evidence 来源）
     * @param constraints   时间约束
     * @param lockedSchedule 已确认的终表条目（锁定占用）
     * @param rerunTaskIds  需要重跑的任务编号；null/空 = 全部（等价 run）
     * @throws Exception 模型不可用（同上）
     */
    public Result runIncremental(
            List<Task> tasks,
            Constraints constraints,
            List<ScheduleSuggestion> lockedSchedule,
            Set<Integer> rerunTaskIds) throws Exception {

        if (rerunTaskIds == null) {

            return run(
                    tasks,
                    constraints
            );
        }

        if (rerunTaskIds.isEmpty()) {

            // 没有改动任务：不调用模型、不生成建议，
            // 返回空结果（旧结果由调用方原样保留）。
            model.markIncrementalRun(
                    false,
                    null
            );

            return new Result(
                    List.of(),
                    List.of(),
                    0,
                    new ArrayList<>()
            );
        }

        // 标记增量上下文：本次运行的真实模型调用都会带
        // incremental=true（[LLM CALL] 日志与 run_log 双通道）。
        model.markIncrementalRun(
                true,
                rerunTaskIds
        );

        lastLoggedCalls = 0;

        Map<Integer, String> taskTexts =
                texts(tasks);

        List<ScheduleSuggestion> occupied =
                new ArrayList<>();

        for (ScheduleSuggestion locked :
                lockedSchedule == null
                        ? List.<ScheduleSuggestion>of()
                        : lockedSchedule) {

            if (locked != null &&
                    !rerunTaskIds.contains(
                            locked.getTaskId()
                    )) {

                occupied.add(locked);
            }
        }

        List<ScheduleSuggestion> accepted =
                new ArrayList<>();

        List<FailureRecord> failures =
                new ArrayList<>();

        List<Map<String, Object>> runLog =
                new ArrayList<>();

        for (Task task : sorted(tasks)) {

            if (task == null ||
                    !rerunTaskIds.contains(
                            task.getTaskId()
                    )) {

                // 未修改的任务：不进流程、不调用模型、
                // 不重新生成/校验/确认。
                continue;
            }

            processTask(
                    task,
                    constraints,
                    taskTexts,
                    occupied,
                    accepted,
                    failures,
                    runLog
            );
        }

        finish(
                runLog,
                accepted,
                failures
        );

        return new Result(
                accepted,
                failures,
                model.getTotalCalls(),
                runLog
        );
    }

    // ==================================================
    // 单任务处理：suggest → validate → fix 回灌（≤3 轮）
    // ==================================================

    private void processTask(
            Task task,
            Constraints constraints,
            Map<Integer, String> taskTexts,
            List<ScheduleSuggestion> occupied,
            List<ScheduleSuggestion> accepted,
            List<FailureRecord> failures,
            List<Map<String, Object>> runLog) throws Exception {

        int taskId =
                task.getTaskId();

        ScheduleSuggestion firstCandidate =
                null;

        ScheduleSuggestion acceptedOne =
                null;

        List<String> lastErrors =
                List.of();

        int rounds =
                0;

        for (int attempt = 1;
             attempt <= MAX_ROUNDS && acceptedOne == null;
             attempt++) {

            rounds = attempt;

            List<ScheduleSuggestion> candidates =
                    attempt == 1
                            ? model.generateOne(
                            task,
                            constraints,
                            occupied
                    )
                            : model.fixOne(
                            task,
                            constraints,
                            firstCandidate,
                            lastErrors,
                            occupied
                    );

            appendNewCallLogs(runLog);

            ScheduleSuggestion candidate =
                    pickForTask(
                            candidates,
                            taskId
                    );

            if (firstCandidate == null) {
                firstCandidate = candidate;
            }

            addLog(
                    runLog,
                    "model",
                    "round=" + attempt
                            + " task=" + taskId
                            + " got=" + (candidate == null ? 0 : 1)
            );

            if (candidate == null) {

                // 模型没给出建议：修正无从谈起，直接失败
                lastErrors =
                        List.of(
                                "模型未给出该任务的排期建议"
                                        + "（建议列表缺少 task_id="
                                        + taskId
                                        + "）。"
                        );

                break;
            }

            List<String> errors =
                    perSuggestionErrors(
                            candidate,
                            constraints
                    );

            errors.addAll(
                    jointErrorsFor(
                            candidate,
                            occupied,
                            constraints
                    )
            );

            EngineLog.raw(
                    "[VALIDATE] task_id=" + taskId
            );

            addLog(
                    runLog,
                    "validate",
                    "task=" + taskId
                            + " round=" + attempt
                            + " errors=" + errors.size()
            );

            if (errors.isEmpty()) {

                acceptedOne =
                        candidate;

                break;
            }

            lastErrors =
                    errors;

            if (attempt < MAX_ROUNDS) {

                addLog(
                        runLog,
                        "retry",
                        "task=" + taskId
                                + " round=" + attempt
                                + " 校验失败(errors="
                                + errors.size()
                                + ")，错误回灌模型重试"
                );
            }
        }

        if (acceptedOne != null) {

            accepted.add(
                    acceptedOne
            );

            occupied.add(
                    acceptedOne
            );

        } else {

            failures.add(
                    buildFailure(
                            taskId,
                            firstCandidate,
                            rounds,
                            lastErrors,
                            taskTexts
                    )
            );
        }
    }

    // ==================================================
    // 校验
    // ==================================================

    /**
     * 单条建议的错误：信息不足 → schema/available_hours → 规则层。
     *
     * schema 层（基础格式）由 validateSuggestion 一并检查
     * （基础格式有错时不再重复检查 available_hours），
     * 这里不再单独调用 validateBasic，避免同一条
     * 基础格式错误在回灌清单里出现两次。
     */
    private List<String> perSuggestionErrors(
            ScheduleSuggestion suggestion,
            Constraints constraints) {

        List<String> errors =
                new ArrayList<>();

        if (suggestion == null) {
            errors.add("排期建议对象不能为空。");
            return errors;
        }

        errors.addAll(
                inputInspection.validate(suggestion)
        );

        errors.addAll(
                scheduleService.validateSuggestion(
                        suggestion,
                        constraints
                )
        );

        errors.addAll(
                engine.validateRuleLayer(
                        suggestion,
                        constraints
                )
        );

        if (engine.isTaskConstraintImpossible(
                suggestion,
                constraints
        )) {

            errors.add(
                    "任务时间约束自相矛盾，无法排期。"
            );
        }

        return errors;
    }

    /**
     * 候选建议与已占用安排的联合检查（重叠 / 日工时）：
     * 只对候选自身判错；已占用条目只作为参照，不重新校验。
     */
    private List<String> jointErrorsFor(
            ScheduleSuggestion candidate,
            List<ScheduleSuggestion> occupied,
            Constraints constraints) {

        List<String> errors =
                new ArrayList<>();

        if (occupied == null ||
                occupied.isEmpty()) {

            return errors;
        }

        List<ScheduleSuggestion> combined =
                new ArrayList<>(occupied);

        combined.add(candidate);

        String idToken =
                "任务 " + candidate.getTaskId();

        for (String error :
                validator.validateNoOverlap(combined)) {

            if (error.contains(idToken)) {
                errors.add(error);
            }
        }

        String date = candidate.getDate();

        if (date == null) {
            return errors;
        }

        for (String error :
                validator.validateDailyWorkLimit(
                        combined,
                        constraints
                )) {

            if (error.contains(date)) {
                errors.add(error);
            }
        }

        return errors;
    }

    // ==================================================
    // 失败归因与结果组装
    // ==================================================

    private FailureRecord buildFailure(
            int taskId,
            ScheduleSuggestion firstCandidate,
            int rounds,
            List<String> lastErrors,
            Map<Integer, String> taskTexts) {

        String attribution;

        int attempts;

        if (firstCandidate == null) {

            attribution =
                    FailureAttributor.MODEL_ERROR;

            attempts =
                    rounds;

        } else if (!inputInspection.validate(
                firstCandidate
        ).isEmpty()) {

            attribution =
                    FailureAttributor.INPUT_PROBLEM;

            attempts = 0;

        } else if (!validator.validateBasic(
                firstCandidate
        ).isEmpty()) {

            attribution =
                    FailureAttributor.MODEL_ERROR;

            attempts =
                    rounds;

        } else {

            attribution =
                    FailureAttributor.RULE_TOO_STRICT;

            attempts =
                    rounds;
        }

        String evidence =
                taskTexts.get(taskId);

        if (evidence == null || evidence.isBlank()) {

            evidence = firstCandidate == null
                    ? "无法定位导致失败的原始任务描述。"
                    : firstCandidate.getReason();
        }

        return new FailureRecord(
                taskId,
                attempts,
                attribution,
                evidence,
                String.join(
                        "; ",
                        new LinkedHashSet<>(
                                lastErrors == null
                                        ? List.of("未知错误。")
                                        : lastErrors
                        )
                )
        );
    }

    private void finish(
            List<Map<String, Object>> runLog,
            List<ScheduleSuggestion> accepted,
            List<FailureRecord> failures) {

        accepted.sort(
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

        addLog(
                runLog,
                "summary",
                "model accepted=" + accepted.size()
                        + " failed=" + failures.size()
                        + " api_calls=" + model.getTotalCalls()
        );
    }

    private void appendNewCallLogs(
            List<Map<String, Object>> runLog) {

        List<Map<String, Object>> all =
                model.getCallLog();

        if (lastLoggedCalls < all.size()) {

            runLog.addAll(
                    all.subList(
                            lastLoggedCalls,
                            all.size()
                    )
            );

            lastLoggedCalls = all.size();
        }
    }

    private ScheduleSuggestion pickForTask(
            List<ScheduleSuggestion> candidates,
            int taskId) {

        if (candidates == null) {
            return null;
        }

        for (ScheduleSuggestion candidate :
                candidates) {

            if (candidate != null &&
                    candidate.getTaskId() == taskId) {

                return candidate;
            }
        }

        for (ScheduleSuggestion candidate :
                candidates) {

            if (candidate != null) {
                return candidate;
            }
        }

        return null;
    }

    private Map<Integer, String> texts(
            List<Task> tasks) {

        Map<Integer, String> map =
                new HashMap<>();

        if (tasks != null) {

            for (Task task : tasks) {

                if (task != null) {

                    map.put(
                            task.getTaskId(),
                            task.getContent()
                    );
                }
            }
        }

        return map;
    }

    private List<Task> sorted(
            List<Task> tasks) {

        if (tasks == null) {
            return List.of();
        }

        List<Task> copy =
                new ArrayList<>(tasks);

        copy.sort(
                Comparator.comparingInt(
                        Task::getTaskId
                )
        );

        return copy;
    }

    private void addLog(
            List<Map<String, Object>> runLog,
            String point,
            String message) {

        Map<String, Object> entry =
                new LinkedHashMap<>();

        entry.put("point", point);
        entry.put("message", message);

        runLog.add(entry);

        EngineLog.log(point + ": " + message);
    }
}
