package com.dsh.planner.service;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.TaskConstraint;
import com.dsh.planner.validator.InputInspectionValidator;
import com.dsh.planner.validator.ScheduleValidator;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 排期引擎。
 *
 * 处理流程（每个任务）：
 *
 * 1. 规则层约束自相矛盾 → 直接失败（input_problem，attempts=0）
 * 2. 输入信息不足 → 直接失败（input_problem，attempts=0）
 * 3. 最多 MAX_ATTEMPTS 次尝试：
 *    第 1 次用原始建议，之后每次基于当前排期重新寻找替代时间
 *    （替代搜索天然避开已占用时段，即"用校验错误驱动重排"）
 * 4. 全部失败 → 失败记录（attempts=实际尝试次数，
 *    归因 model_error / rule_too_strict 见 FailureAttributor）
 *
 * 所有判定都是通用规则，不针对具体 task_id。
 */
public class PlannerEngine {

    /**
     * 每个任务最多尝试次数（含第 1 次原始建议）。
     */
    private static final int MAX_ATTEMPTS = 3;

    private final List<FailureRecord> failures =
            new ArrayList<>();

    private final ScheduleService scheduleService;

    private final ScheduleValidator validator;

    private final TaskConstraintService taskConstraintService;

    private final InputInspectionValidator inputInspectionValidator;

    private final FailureAttributor failureAttributor;

    /**
     * taskId -> 任务原文。
     *
     * 用于生成失败记录里的 evidence
     * （任务书要求 evidence 是"输入原文里导致失败的那句话"）。
     */
    private Map<Integer, String> taskTexts =
            Map.of();

    /**
     * 本次调度「调用次数」：每个任务第 1 次建议处理计 1 次，
     * 每触发一次重试（校验失败后的替代重排）再计 1 次。
     *
     * 用于验收口径「增量是不是真增量」：全量 12 条 ≥ 12，
     * 只重跑 1 条时 = 1（+重试次数）。
     */
    private int scheduleCalls = 0;

    /**
     * 本次运行的日志事件（point: retry / summary 等），
     * 与 stderr 控制台日志同源，随 JSON 结果交给界面作状态提示。
     */
    private final List<Map<String, Object>> runLog =
            new ArrayList<>();

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");


    public PlannerEngine() {

        this.scheduleService =
                new ScheduleService();

        this.validator =
                new ScheduleValidator();

        this.taskConstraintService =
                new TaskConstraintService();

        this.inputInspectionValidator =
                new InputInspectionValidator();

        this.failureAttributor =
                new FailureAttributor();
    }


    // ==========================================================
    // 第一部分：失败任务
    // ==========================================================

    public List<FailureRecord> getFailures() {

        return new ArrayList<>(
                failures
        );
    }


    public void clearFailures() {

        failures.clear();
    }


    /** 本次调度的调用次数（初始建议 + 重试，见字段注释）。 */
    public int getScheduleCalls() {

        return scheduleCalls;
    }


    /** 本次运行的日志事件集合（副本）。 */
    public List<Map<String, Object>> getRunLog() {

        return new ArrayList<>(runLog);
    }


    /**
     * 记录一条运行日志：写入 stderr（控制台）并追加到 runLog（JSON 结果）。
     */
    private void addRunLog(
            String point,
            Integer taskId,
            Integer attempt,
            String message) {

        Map<String, Object> entry =
                new LinkedHashMap<>();

        entry.put(
                "point",
                point
        );

        if (taskId != null) {
            entry.put(
                    "task_id",
                    taskId
            );
        }

        if (attempt != null) {
            entry.put(
                    "attempt",
                    attempt
            );
        }

        entry.put(
                "message",
                message
        );

        runLog.add(entry);

        EngineLog.log(point + ": " + message);
    }


    // ==========================================================
    // 第二部分：单任务验证
    // ==========================================================

    public List<String> validate(
            ScheduleSuggestion suggestion,
            Constraints constraints) {

        if (suggestion == null ||
                constraints == null) {

            List<String> errors =
                    new ArrayList<>();

            errors.add(
                    "任务排期对象或约束为空。"
            );

            return errors;
        }

        return scheduleService.validateSuggestion(
                suggestion,
                constraints
        );
    }


    // ==========================================================
    // 第三部分：整体验证
    // ==========================================================

    public Map<Integer, List<String>> validateAll(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints) {

        Map<Integer, List<String>> results =
                new HashMap<>();

        if (suggestions == null ||
                constraints == null) {

            return results;
        }

        List<ScheduleSuggestion> validCandidates =
                new ArrayList<>();

        LocalDate weekStart =
                getWeekStart(
                        constraints
                );

        for (ScheduleSuggestion suggestion :
                suggestions) {

            if (suggestion == null) {
                continue;
            }

            if (!hasCompleteScheduleTime(
                    suggestion
            )) {

                continue;
            }

            List<String> errors =
                    validate(
                            suggestion,
                            constraints
                    );

            TaskConstraint taskConstraint =
                    taskConstraintService.getConstraint(
                            suggestion.getTaskId(),
                            weekStart
                    );

            if (!satisfiesTaskConstraint(
                    suggestion,
                    taskConstraint
            )) {

                errors =
                        new ArrayList<>(
                                errors
                        );

                errors.add(
                        buildConstraintConflictReason(
                                taskConstraint
                        )
                );
            }

            results.put(
                    suggestion.getTaskId(),
                    new ArrayList<>(
                            errors
                    )
            );

            validCandidates.add(
                    suggestion
            );
        }


        // ==================================================
        // 全局检查
        // ==================================================

        List<String> globalErrors =
                new ArrayList<>();

        globalErrors.addAll(
                validator.validateNoOverlap(
                        validCandidates
                )
        );

        globalErrors.addAll(
                validator.validateDailyWorkLimit(
                        validCandidates,
                        constraints
                )
        );


        for (String error :
                globalErrors) {

            List<Integer> taskIds =
                    extractTaskIds(
                            error
                    );

            for (Integer taskId :
                    taskIds) {

                results.computeIfAbsent(
                        taskId,
                        key -> new ArrayList<>()
                );

                results.get(taskId).add(
                        error
                );
            }
        }

        return results;
    }


    // ==========================================================
    // 第三部分之二：规则层校验（供外部模型建议流使用）
    // ==========================================================

    /**
     * 只执行规则层（业务规则）校验。
     *
     * 供「模型出建议 → 引擎校验 → 错误回灌模型」的流程使用：
     * ValidateRunner 对模型建议先做 schema / 约束层检查，
     * 再调用本方法检查任务自身的业务规则（固定星期、
     * 最早/最晚日期、上午/下午限制等）。
     *
     * @return 空列表表示通过；否则每项一条可读错误
     */
    public List<String> validateRuleLayer(
            ScheduleSuggestion suggestion,
            Constraints constraints) {

        List<String> errors =
                new ArrayList<>();

        if (suggestion == null ||
                constraints == null) {

            errors.add(
                    "任务排期对象或约束为空。"
            );

            return errors;
        }

        TaskConstraint taskConstraint =
                taskConstraintService.getConstraint(
                        suggestion.getTaskId(),
                        getWeekStart(
                                constraints
                        )
                );

        if (!satisfiesTaskConstraint(
                suggestion,
                taskConstraint
        )) {

            errors.add(
                    buildConstraintConflictReason(
                            taskConstraint
                    )
            );
        }

        return errors;
    }


    /**
     * 判断某任务的规则层约束是否本身矛盾
     * （无论怎么排都不可能满足）。
     *
     * 供 ValidateRunner / CommitRunner 对模型建议
     * 做归因时使用：约束矛盾 → input_problem。
     */
    public boolean isTaskConstraintImpossible(
            ScheduleSuggestion suggestion,
            Constraints constraints) {

        if (suggestion == null ||
                constraints == null) {

            return false;
        }

        TaskConstraint taskConstraint =
                taskConstraintService.getConstraint(
                        suggestion.getTaskId(),
                        getWeekStart(
                                constraints
                        )
                );

        return isConstraintImpossible(
                taskConstraint
        );
    }

    // ==========================================================
    // 第四部分：构建最终合法排期
    // ==========================================================

    /**
     * 兼容旧签名：不带任务原文的版本。
     *
     * 失败记录的 evidence 将退化为建议自身的 reason。
     */
    public List<ScheduleSuggestion> buildValidSchedule(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints) {

        return buildValidSchedule(
                suggestions,
                constraints,
                Map.of()
        );
    }

    /**
     * 构建最终合法排期。
     *
     * @param taskTexts taskId -> 任务原文，
     *                  用于失败记录的 evidence
     */
    public List<ScheduleSuggestion> buildValidSchedule(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints,
            Map<Integer, String> taskTexts) {

        return buildSchedule(
                suggestions,
                constraints,
                taskTexts,
                List.of(),
                null
        );
    }

    /**
     * 增量重排：只重新处理 rerunTaskIds 中的任务，
     * lockedSchedule 中的已有安排保持不动，仅作为
     * 「已占用时段」参与重叠 / 每日工时的联合检查。
     *
     * 用于任务书要求的「修改一条任务原文，只重跑该条」：
     * 改动的任务重新走 建议 → 校验 → 重试 流程，
     * 未改动的任务维持原排期，互不干扰。
     *
     * @param suggestions    全部建议（内部会按 rerunTaskIds 过滤）
     * @param constraints    时间约束
     * @param taskTexts      taskId -> 任务原文（失败记录 evidence）
     * @param lockedSchedule 已锁定的排期（如已确认的终表条目）
     * @param rerunTaskIds   需要重跑的任务编号；null 表示全部
     * @return 锁定排期 + 重跑后通过的排期（按日期时间排序）
     */
    public List<ScheduleSuggestion> buildValidScheduleIncremental(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints,
            Map<Integer, String> taskTexts,
            List<ScheduleSuggestion> lockedSchedule,
            Set<Integer> rerunTaskIds) {

        return buildSchedule(
                suggestions,
                constraints,
                taskTexts,
                lockedSchedule == null
                        ? List.of()
                        : lockedSchedule,
                rerunTaskIds
        );
    }

    /**
     * 构建排期的公共核心。
     *
     * @param lockedSchedule 已锁定的排期（仅作为占用参与校验）
     * @param rerunTaskIds   只处理这些任务；null 表示全部
     */
    private List<ScheduleSuggestion> buildSchedule(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints,
            Map<Integer, String> taskTexts,
            List<ScheduleSuggestion> lockedSchedule,
            Set<Integer> rerunTaskIds) {

        failures.clear();

        scheduleCalls = 0;

        runLog.clear();

        this.taskTexts =
                taskTexts == null
                        ? Map.of()
                        : taskTexts;

        List<ScheduleSuggestion> finalSchedule =
                new ArrayList<>();

        if (lockedSchedule != null) {

            for (ScheduleSuggestion locked :
                    lockedSchedule) {

                if (locked != null &&
                        hasCompleteScheduleTime(
                                locked
                        )) {

                    // 重跑任务自己的锁定条目（旧确认）不占用、不保留：
                    // 该条重新"提议—校验—确认"，由新结果决定去留。
                    if (rerunTaskIds != null &&
                            rerunTaskIds.contains(
                                    locked.getTaskId()
                            )) {

                        continue;
                    }

                    finalSchedule.add(
                            locked
                    );
                }
            }
        }

        if (suggestions == null ||
                constraints == null) {

            return finalSchedule;
        }

        LocalDate weekStart =
                getWeekStart(
                        constraints
                );

        LocalDate weekEnd =
                getWeekEnd(
                        constraints
                );

        if (weekStart == null ||
                weekEnd == null ||
                weekEnd.isBefore(
                        weekStart
                )) {

            return finalSchedule;
        }


        // ==================================================
        // 优先级排序
        // ==================================================

        List<ScheduleSuggestion> sortedSuggestions =
                new ArrayList<>(
                        suggestions
                );

        sortedSuggestions.removeIf(
                suggestion ->
                        suggestion == null
        );

        if (rerunTaskIds != null) {

            sortedSuggestions.removeIf(
                    suggestion ->
                            !rerunTaskIds.contains(
                                    suggestion.getTaskId()
                            )
            );
        }

        sortedSuggestions.sort(
                Comparator
                        .comparingInt(
                                this::priorityWeight
                        )
                        .reversed()
                        .thenComparingInt(
                                ScheduleSuggestion::getTaskId
                        )
        );


        // ==================================================
        // 逐任务处理（含重试与归因）
        // ==================================================

        for (ScheduleSuggestion original :
                sortedSuggestions) {

            // 每个任务的处理 = 1 次调用（重试另计）
            scheduleCalls++;

            processTask(
                    original,
                    finalSchedule,
                    constraints,
                    weekStart
            );
        }


        // ==================================================
        // 删除不完整任务
        // ==================================================

        finalSchedule.removeIf(
                suggestion ->
                        suggestion == null
                                ||
                                !hasCompleteScheduleTime(
                                        suggestion
                                )
        );


        // ==================================================
        // 最终排序
        // ==================================================

        finalSchedule.sort(
                Comparator
                        .comparing(
                                ScheduleSuggestion::getDate
                        )
                        .thenComparing(
                                ScheduleSuggestion::getStartTime
                        )
        );

        addRunLog(
                "summary",
                null,
                null,
                "accepted=" + finalSchedule.size()
                        + " failed=" + failures.size()
                        + " total_calls=" + scheduleCalls
        );

        return finalSchedule;
    }


    // ==========================================================
    // 第四部分之二：单任务处理（重试循环 + 归因）
    // ==========================================================

    private void processTask(
            ScheduleSuggestion original,
            List<ScheduleSuggestion> finalSchedule,
            Constraints constraints,
            LocalDate weekStart) {

        if (original == null) {

            return;
        }

        int taskId =
                original.getTaskId();

        TaskConstraint taskConstraint =
                taskConstraintService.getConstraint(
                        taskId,
                        weekStart
                );


        // ==================================================
        // 规则层约束自相矛盾：
        // 无论怎么排都不可能满足，重试没有意义。
        // ==================================================

        if (isConstraintImpossible(
                taskConstraint
        )) {

            addFailure(
                    original,
                    0,
                    FailureAttributor.INPUT_PROBLEM,
                    buildConstraintConflictReason(
                            taskConstraint
                    )
            );

            return;
        }


        // ==================================================
        // 输入信息不足：
        // 任务描述里没有日期 / 时长，重试没有意义。
        // ==================================================

        List<String> inputErrors =
                inputInspectionValidator.validate(
                        original
                );

        if (!inputErrors.isEmpty()) {

            addFailure(
                    original,
                    0,
                    FailureAttributor.INPUT_PROBLEM,
                    joinErrors(
                            inputErrors
                    )
            );

            return;
        }


        // ==================================================
        // 重试循环：最多 MAX_ATTEMPTS 次。
        //
        // 第 1 次用原始建议；
        // 之后每次基于当前排期重新寻找替代时间——
        // 替代搜索天然避开已占用时段与超限日期，
        // 相当于把上一次的校验错误作为重排依据。
        // ==================================================

        int attempts =
                0;

        List<String> lastErrors =
                new ArrayList<>();

        ScheduleSuggestion accepted =
                null;

        while (attempts < MAX_ATTEMPTS
                &&
                accepted == null) {

            attempts++;

            // 重试（第 2 次起）也是一次调度调用
            if (attempts > 1) {
                scheduleCalls++;
            }

            ScheduleSuggestion candidate;

            if (attempts == 1) {

                candidate =
                        original;

            } else {

                candidate =
                        findAlternativeSchedule(
                                original,
                                finalSchedule,
                                constraints
                        );
            }


            // ==============================================
            // 生成器给不出候选（信息或时段不满足）
            // ==============================================

            if (candidate == null) {

                lastErrors.add(
                        "原计划无法加入最终排期，"
                                + "并且在当前周时间约束和可用时间范围内"
                                + "没有找到合法的替代时间"
                                + buildNoSlotHint(
                                taskConstraint,
                                original
                        )
                                + "。"
                );

                continue;
            }


            // ==============================================
            // 校验候选
            // ==============================================

            List<String> errors =
                    validate(
                            candidate,
                            constraints
                    );


            if (errors.isEmpty()
                    &&
                    !satisfiesTaskConstraint(
                            candidate,
                            taskConstraint
                    )) {

                errors =
                        new ArrayList<>();

                errors.add(
                        buildConstraintConflictReason(
                                taskConstraint
                        )
                );
            }

            // 校验事件：无论通过与否，每次校验尝试都打点
            //（非模型事件，不计入模型调用次数）。
            EngineLog.raw(
                    "[VALIDATE] task_id="
                            + taskId
            );


            if (!errors.isEmpty()) {

                lastErrors =
                        errors;

                if (attempts < MAX_ATTEMPTS) {

                    addRunLog(
                            "retry",
                            taskId,
                            attempts + 1,
                            "task=" + taskId
                                    + " attempt=" + (attempts + 1)
                                    + " reason=" + errors.get(0)
                    );
                }

                continue;
            }


            // ==============================================
            // 与已有排期的联合检查（重叠 / 每日工时）
            // ==============================================

            if (canAddToSchedule(
                    candidate,
                    finalSchedule,
                    constraints
            )) {

                accepted =
                        candidate;

            } else {

                lastErrors =
                        new ArrayList<>();

                lastErrors.add(
                        "建议时间与已有安排重叠，"
                                + "或会使当日总工时超过上限。"
                );

                if (attempts < MAX_ATTEMPTS) {

                    addRunLog(
                            "retry",
                            taskId,
                            attempts + 1,
                            "task=" + taskId
                                    + " attempt=" + (attempts + 1)
                                    + " reason=与已有安排重叠或日工时超限"
                    );
                }
            }
        }


        if (accepted != null) {

            finalSchedule.add(
                    accepted
            );

        } else {

            String attribution =
                    failureAttributor.attribute(
                            original,
                            lastErrors
                    );

            addFailure(
                    original,
                    attempts,
                    attribution,
                    joinErrors(
                            lastErrors
                    )
            );
        }
    }


    // ==========================================================
    // 第五部分：失败记录
    // ==========================================================

    /**
     * 记录一个失败任务。
     *
     * evidence 优先取任务原文（taskTexts），
     * 没有原文时退化为建议自身的 reason。
     */
    private void addFailure(
            ScheduleSuggestion original,
            int attempts,
            String attribution,
            String lastError) {

        if (original == null) {
            return;
        }

        int taskId =
                original.getTaskId();

        String evidence =
                taskTexts.get(
                        taskId
                );

        if (evidence == null ||
                evidence.isBlank()) {

            evidence =
                    original.getReason();
        }

        if (evidence == null ||
                evidence.isBlank()) {

            evidence =
                    "无法定位导致失败的原始任务描述。";
        }

        FailureRecord record =
                new FailureRecord(
                        taskId,
                        attempts,
                        attribution,
                        evidence,
                        lastError
                );

        failures.removeIf(
                failure ->
                        failure != null
                                &&
                                failure.getTaskId()
                                        == taskId
        );

        failures.add(
                record
        );
    }

    /**
     * 合并错误列表为一段文字（去重、保持顺序）。
     */
    private String joinErrors(
            List<String> errors) {

        if (errors == null ||
                errors.isEmpty()) {

            return "未知错误。";
        }

        return String.join(
                "; ",
                new LinkedHashSet<>(
                        errors
                )
        );
    }


    // ==========================================================
    // 第八部分：寻找替代时间
    // ==========================================================

    private ScheduleSuggestion findAlternativeSchedule(
            ScheduleSuggestion original,
            List<ScheduleSuggestion> currentSchedule,
            Constraints constraints) {

        if (original == null ||
                constraints == null) {

            return null;
        }


        /*
         * 当前实现需要从原排期获得任务时长。
         */
        if (!hasCompleteScheduleTime(
                original
        )) {

            return null;
        }


        LocalDate weekStart =
                getWeekStart(
                        constraints
                );

        LocalDate weekEnd =
                getWeekEnd(
                        constraints
                );

        if (weekStart == null ||
                weekEnd == null ||
                weekEnd.isBefore(
                        weekStart
                )) {

            return null;
        }


        TaskConstraint taskConstraint =
                taskConstraintService.getConstraint(
                        original.getTaskId(),
                        weekStart
                );


        if (taskConstraint == null) {

            taskConstraint =
                    new TaskConstraint(
                            original.getTaskId()
                    );
        }


        if (isConstraintImpossible(
                taskConstraint
        )) {

            return null;
        }


        // ==================================================
        // 任务时长
        // ==================================================

        long durationMinutes;

        try {

            LocalTime start =
                    LocalTime.parse(
                            original.getStartTime(),
                            TIME_FORMAT
                    );

            LocalTime end =
                    LocalTime.parse(
                            original.getEndTime(),
                            TIME_FORMAT
                    );

            durationMinutes =
                    Duration.between(
                            start,
                            end
                    ).toMinutes();

        } catch (Exception e) {

            return null;
        }


        if (durationMinutes <= 0) {
            return null;
        }


        // ==================================================
        // 允许日期范围
        // ==================================================

        LocalDate allowedStart =
                weekStart;

        LocalDate allowedEnd =
                weekEnd;


        if (taskConstraint.getEarliestDate() != null
                &&
                taskConstraint
                        .getEarliestDate()
                        .isAfter(
                                allowedStart
                        )) {

            allowedStart =
                    taskConstraint
                            .getEarliestDate();
        }


        if (taskConstraint.getLatestDate() != null
                &&
                taskConstraint
                        .getLatestDate()
                        .isBefore(
                                allowedEnd
                        )) {

            allowedEnd =
                    taskConstraint
                            .getLatestDate();
        }


        if (allowedStart.isAfter(
                allowedEnd
        )) {

            return null;
        }


        // ==================================================
        // 原日期优先
        // ==================================================

        List<LocalDate> candidateDates =
                new ArrayList<>();

        LocalDate originalDate =
                parseDate(
                        original.getDate()
                );


        if (originalDate != null
                &&
                !originalDate.isBefore(
                        allowedStart
                )
                &&
                !originalDate.isAfter(
                        allowedEnd
                )
                &&
                matchesFixedDay(
                        originalDate,
                        taskConstraint
                )) {

            candidateDates.add(
                    originalDate
            );
        }


        // ==================================================
        // 其他日期
        // ==================================================

        LocalDate date =
                allowedStart;

        while (!date.isAfter(
                allowedEnd
        )) {

            if (matchesFixedDay(
                    date,
                    taskConstraint
            )
                    &&
                    (!taskConstraint.isWeekdaysOnly()
                            ||
                            isWeekday(date))
                    &&
                    !candidateDates.contains(
                            date
                    )) {

                candidateDates.add(
                        date
                );
            }

            date =
                    date.plusDays(1);
        }


        // ==================================================
        // 遍历日期
        // ==================================================

        for (LocalDate candidateDate :
                candidateDates) {

            List<TimeSlot> slots =
                    getAvailableSlots(
                            candidateDate,
                            constraints
                    );


            for (TimeSlot slot :
                    slots) {

                LocalTime candidateStart =
                        slot.start;


                // ==================================================
                // 上午限制
                // ==================================================

                if (taskConstraint.isMorningOnly()) {

                    if (!candidateStart.isBefore(
                            LocalTime.NOON
                    )) {

                        continue;
                    }
                }


                // ==================================================
                // 下午限制
                // ==================================================

                if (taskConstraint.isAfternoonOnly()) {

                    if (candidateStart.isBefore(
                            LocalTime.NOON
                    )) {

                        candidateStart =
                                LocalTime.NOON;
                    }

                    if (candidateStart.isAfter(
                            slot.end
                    )) {

                        continue;
                    }
                }


                // ==================================================
                // 最早时间限制
                // ==================================================

                if (taskConstraint.getEarliestTime() != null
                        &&
                        candidateStart.isBefore(
                                taskConstraint
                                        .getEarliestTime()
                        )) {

                    candidateStart =
                            taskConstraint
                                    .getEarliestTime();
                }


                /*
                 * 到这里 candidateStart 只可能被向上调整
                 * （NOON 或 earliestTime），不会早于 slot.start，
                 * 因此无需再检查是否回落到 slot 之前。
                 */

                if (candidateStart.isAfter(
                        slot.end
                )) {

                    continue;
                }


                // ==================================================
                // 15 分钟粒度搜索
                // ==================================================

                while (!candidateStart.isAfter(
                        slot.end
                )) {

                    LocalTime candidateEnd;

                    try {

                        candidateEnd =
                                candidateStart.plusMinutes(
                                        durationMinutes
                                );

                    } catch (Exception e) {

                        break;
                    }


                    // 超出 available slot
                    if (candidateEnd.isAfter(
                            slot.end
                    )) {

                        break;
                    }


                    // 上午任务不能超过 12:00
                    if (taskConstraint.isMorningOnly()
                            &&
                            candidateEnd.isAfter(
                                    LocalTime.NOON
                            )) {

                        break;
                    }


                    // 下午任务必须从 12:00 后开始
                    if (taskConstraint.isAfternoonOnly()
                            &&
                            candidateStart.isBefore(
                                    LocalTime.NOON
                            )) {

                        candidateStart =
                                LocalTime.NOON;

                        continue;
                    }


                    // 最早开始时间
                    if (taskConstraint.getEarliestTime() != null
                            &&
                            candidateStart.isBefore(
                                    taskConstraint
                                            .getEarliestTime()
                            )) {

                        candidateStart =
                                taskConstraint
                                        .getEarliestTime();

                        continue;
                    }


                    // 最晚完成时间
                    if (taskConstraint.getLatestTime() != null
                            &&
                            candidateEnd.isAfter(
                                    taskConstraint
                                            .getLatestTime()
                            )) {

                        break;
                    }


                    ScheduleSuggestion candidate =
                            copySuggestion(
                                    original
                            );


                    candidate.setDate(
                            candidateDate.toString()
                    );

                    candidate.setStartTime(
                            candidateStart.format(
                                    TIME_FORMAT
                            )
                    );

                    candidate.setEndTime(
                            candidateEnd.format(
                                    TIME_FORMAT
                            )
                    );

                    candidate.setReason(
                            buildRescheduledReason(
                                    original,
                                    candidate
                            )
                    );


                    // ==================================================
                    // 任务约束
                    // ==================================================

                    if (!satisfiesTaskConstraint(
                            candidate,
                            taskConstraint
                    )) {

                        candidateStart =
                                candidateStart.plusMinutes(
                                        15
                                );

                        continue;
                    }


                    // ==================================================
                    // 单任务系统约束
                    // ==================================================

                    List<String> errors =
                            validate(
                                    candidate,
                                    constraints
                            );


                    if (errors.isEmpty()
                            &&
                            canAddToSchedule(
                                    candidate,
                                    currentSchedule,
                                    constraints
                            )) {

                        return candidate;
                    }


                    candidateStart =
                            candidateStart.plusMinutes(
                                    15
                            );
                }
            }
        }

        return null;
    }


    // ==========================================================
    // 第九部分：固定星期
    // ==========================================================

    private boolean matchesFixedDay(
            LocalDate date,
            TaskConstraint constraint) {

        if (date == null ||
                constraint == null) {

            return false;
        }


        if (constraint.getFixedDayOfWeek() == null) {

            return true;
        }


        return date.getDayOfWeek()
                ==
                constraint.getFixedDayOfWeek();
    }


    // ==========================================================
    // 第十部分：任务自身约束
    // ==========================================================

    private boolean satisfiesTaskConstraint(
            ScheduleSuggestion suggestion,
            TaskConstraint constraint) {

        if (suggestion == null ||
                constraint == null) {

            return false;
        }


        LocalDate date;
        LocalTime start;
        LocalTime end;


        try {

            date =
                    LocalDate.parse(
                            suggestion.getDate()
                    );

            start =
                    LocalTime.parse(
                            suggestion.getStartTime(),
                            TIME_FORMAT
                    );

            end =
                    LocalTime.parse(
                            suggestion.getEndTime(),
                            TIME_FORMAT
                    );

        } catch (Exception e) {

            return false;
        }


        // ==================================================
        // 固定星期
        // ==================================================

        if (constraint.getFixedDayOfWeek() != null
                &&
                date.getDayOfWeek()
                        !=
                        constraint.getFixedDayOfWeek()) {

            return false;
        }


        // ==================================================
        // 只允许工作日
        // ==================================================

        if (constraint.isWeekdaysOnly()
                &&
                (date.getDayOfWeek()
                        == DayOfWeek.SATURDAY
                        ||
                        date.getDayOfWeek()
                                == DayOfWeek.SUNDAY)) {

            return false;
        }


        // ==================================================
        // 最早日期
        // ==================================================

        if (constraint.getEarliestDate() != null
                &&
                date.isBefore(
                        constraint.getEarliestDate()
                )) {

            return false;
        }


        // ==================================================
        // 最晚日期
        // ==================================================

        if (constraint.getLatestDate() != null
                &&
                date.isAfter(
                        constraint.getLatestDate()
                )) {

            return false;
        }


        // ==================================================
        // 最早时间
        // ==================================================

        if (constraint.getEarliestTime() != null
                &&
                start.isBefore(
                        constraint.getEarliestTime()
                )) {

            return false;
        }


        // ==================================================
        // 最晚完成时间
        // ==================================================

        if (constraint.getLatestTime() != null
                &&
                end.isAfter(
                        constraint.getLatestTime()
                )) {

            return false;
        }


        // ==================================================
        // 上午
        // ==================================================

        if (constraint.isMorningOnly()
                &&
                end.isAfter(
                        LocalTime.NOON
                )) {

            return false;
        }


        // ==================================================
        // 下午
        // ==================================================

        if (constraint.isAfternoonOnly()
                &&
                start.isBefore(
                        LocalTime.NOON
                )) {

            return false;
        }


        // ==================================================
        // 上午 + 下午同时出现
        // ==================================================

        if (constraint.isMorningOnly()
                &&
                constraint.isAfternoonOnly()) {

            return false;
        }


        return true;
    }


    // ==========================================================
    // 第十一部分：判断约束是否本身矛盾
    // ==========================================================

    private boolean isConstraintImpossible(
            TaskConstraint constraint) {

        if (constraint == null) {
            return false;
        }


        // earliestDate > latestDate
        if (constraint.getEarliestDate() != null
                &&
                constraint.getLatestDate() != null
                &&
                constraint.getEarliestDate()
                        .isAfter(
                                constraint.getLatestDate()
                        )) {

            return true;
        }


        // earliestTime > latestTime
        if (constraint.getEarliestTime() != null
                &&
                constraint.getLatestTime() != null
                &&
                constraint.getEarliestTime()
                        .isAfter(
                                constraint.getLatestTime()
                        )) {

            return true;
        }


        // 上午 + 下午
        if (constraint.isMorningOnly()
                &&
                constraint.isAfternoonOnly()) {

            return true;
        }


        // 固定星期 + 日期范围
        if (constraint.getFixedDayOfWeek() != null) {
            LocalDate earliest =
                    constraint.getEarliestDate();

            LocalDate latest =
                    constraint.getLatestDate();


            if (earliest != null &&
                    latest != null) {

                boolean found =
                        false;

                LocalDate date =
                        earliest;

                while (!date.isAfter(
                        latest
                )) {

                    if (date.getDayOfWeek()
                            ==
                            constraint
                                    .getFixedDayOfWeek()) {

                        found = true;

                        break;
                    }

                    date =
                            date.plusDays(1);
                }


                if (!found) {
                    return true;
                }
            }
        }


        // 只允许工作日 + 固定星期为周六/周日 → 必然矛盾
        if (constraint.isWeekdaysOnly()
                &&
                (constraint.getFixedDayOfWeek()
                        == DayOfWeek.SATURDAY
                        ||
                        constraint.getFixedDayOfWeek()
                                == DayOfWeek.SUNDAY)) {

            return true;
        }


        return false;
    }


    // ==========================================================
    // 第十二部分：约束冲突原因
    // ==========================================================

    private String buildConstraintConflictReason(
            TaskConstraint constraint) {

        if (constraint == null) {

            return "任务时间约束不可行。";
        }


        if (constraint.getEarliestDate() != null
                &&
                constraint.getLatestDate() != null
                &&
                constraint.getEarliestDate()
                        .isAfter(
                                constraint
                                        .getLatestDate()
                        )) {

            return "任务的最早可执行日期 "
                    + constraint.getEarliestDate()
                    + " 晚于最晚可执行日期 "
                    + constraint.getLatestDate()
                    + "，时间约束互相矛盾。";
        }


        if (constraint.getEarliestTime() != null
                &&
                constraint.getLatestTime() != null
                &&
                constraint.getEarliestTime()
                        .isAfter(
                                constraint.getLatestTime()
                        )) {

            return "任务的最早执行时间 "
                    + constraint.getEarliestTime()
                    + " 晚于最晚完成时间 "
                    + constraint.getLatestTime()
                    + "，时间约束互相矛盾。";
        }


        if (constraint.isMorningOnly()
                &&
                constraint.isAfternoonOnly()) {

            return "任务同时要求上午和下午执行，"
                    + "时间约束互相矛盾。";
        }


        if (constraint.isWeekdaysOnly()
                &&
                (constraint.getFixedDayOfWeek()
                        == DayOfWeek.SATURDAY
                        ||
                        constraint.getFixedDayOfWeek()
                                == DayOfWeek.SUNDAY)) {

            return "任务只允许安排在工作日，"
                    + "却又要求安排在周六/周日，"
                    + "时间约束互相矛盾。";
        }


        return "任务时间约束不可行。";
    }

    /**
     * 是否是工作日（周一至周五）。
     */
    private boolean isWeekday(
            LocalDate date) {

        if (date == null) {
            return false;
        }

        return date.getDayOfWeek()
                != DayOfWeek.SATURDAY
                &&
                date.getDayOfWeek()
                        != DayOfWeek.SUNDAY;
    }

    /**
     * 生成“找不到合法槽位”的约束说明：
     * 任务要求的固定星期 / 时段 / 时长等组合，
     * 供 failures.last_error 说明当前周内为何不存在合法时间段。
     */
    private String buildNoSlotHint(
            TaskConstraint constraint,
            ScheduleSuggestion original) {

        StringBuilder sb =
                new StringBuilder();

        if (constraint != null) {

            if (constraint.getFixedDayOfWeek() != null) {

                sb.append("固定")
                        .append(weekdayLabel(
                                constraint.getFixedDayOfWeek()
                        ))
                        .append("、");
            }

            if (constraint.isMorningOnly()) {

                sb.append("仅上午、");
            }

            if (constraint.isAfternoonOnly()) {

                sb.append("仅下午、");
            }

            if (constraint.isWeekdaysOnly()) {

                sb.append("仅工作日、");
            }

            if (constraint.getEarliestDate() != null) {

                sb.append("最早 ")
                        .append(constraint.getEarliestDate())
                        .append("、");
            }

            if (constraint.getLatestDate() != null) {

                sb.append("最晚 ")
                        .append(constraint.getLatestDate())
                        .append("、");
            }

            if (constraint.getEarliestTime() != null) {

                sb.append("最早不早于 ")
                        .append(constraint.getEarliestTime())
                        .append("、");
            }

            if (constraint.getLatestTime() != null) {

                sb.append("最晚不迟于 ")
                        .append(constraint.getLatestTime())
                        .append("、");
            }
        }

        if (original != null &&
                hasCompleteScheduleTime(original)) {

            try {

                long minutes =
                        Duration.between(
                                LocalTime.parse(
                                        original.getStartTime(),
                                        TIME_FORMAT
                                ),
                                LocalTime.parse(
                                        original.getEndTime(),
                                        TIME_FORMAT
                                )
                        ).toMinutes();

                if (minutes >= 30) {

                    sb.append("需连续 ")
                            .append(minutes)
                            .append(" 分钟、");
                }

            } catch (Exception e) {
                // 时长解析失败：仅放弃时长提示
            }
        }

        if (sb.length() == 0) {

            return "（当前周内不存在满足可用时段约束的合法时间段）";
        }

        return "（任务要求"
                + sb.substring(
                0,
                sb.length() - 1
        )
                + "；当前周内不存在同时满足这些条件的合法时间段）";
    }

    private String weekdayLabel(
            DayOfWeek dayOfWeek) {

        switch (dayOfWeek) {

            case MONDAY:
                return "周一";

            case TUESDAY:
                return "周二";

            case WEDNESDAY:
                return "周三";

            case THURSDAY:
                return "周四";

            case FRIDAY:
                return "周五";

            case SATURDAY:
                return "周六";

            case SUNDAY:
                return "周日";

            default:
                return "";
        }
    }


    /**
     * 判断是否可以把一条候选安排加入当前排期。
     *
     * @param candidate      候选安排
     * @param currentSchedule 当前排期（含锁定条目）
     * @param constraints    时间约束
     * @return 无冲突则 true
     */

    private boolean canAddToSchedule(
            ScheduleSuggestion candidate,
            List<ScheduleSuggestion> currentSchedule,
            Constraints constraints) {

        if (candidate == null ||
                constraints == null) {

            return false;
        }


        if (!hasCompleteScheduleTime(
                candidate
        )) {

            return false;
        }


        // ==================================================
        // 任务自身约束
        // ==================================================

        LocalDate weekStart =
                getWeekStart(
                        constraints
                );

        if (weekStart != null) {

            TaskConstraint taskConstraint =
                    taskConstraintService.getConstraint(
                            candidate.getTaskId(),
                            weekStart
                    );

            if (!satisfiesTaskConstraint(
                    candidate,
                    taskConstraint
            )) {

                return false;
            }
        }


        if (currentSchedule == null) {
            return true;
        }


        LocalDate candidateDate;
        LocalTime candidateStart;
        LocalTime candidateEnd;


        try {

            candidateDate =
                    LocalDate.parse(
                            candidate.getDate()
                    );

            candidateStart =
                    LocalTime.parse(
                            candidate.getStartTime(),
                            TIME_FORMAT
                    );

            candidateEnd =
                    LocalTime.parse(
                            candidate.getEndTime(),
                            TIME_FORMAT
                    );

        } catch (Exception e) {

            return false;
        }


        long candidateMinutes =
                Duration.between(
                        candidateStart,
                        candidateEnd
                ).toMinutes();


        if (candidateMinutes <= 0) {
            return false;
        }


        // ==================================================
        // 时间重叠
        // ==================================================

        for (ScheduleSuggestion existing :
                currentSchedule) {

            if (existing == null ||
                    !hasCompleteScheduleTime(
                            existing
                    )) {

                continue;
            }


            try {

                LocalDate existingDate =
                        LocalDate.parse(
                                existing.getDate()
                        );


                if (!candidateDate.equals(
                        existingDate
                )) {

                    continue;
                }


                LocalTime existingStart =
                        LocalTime.parse(
                                existing.getStartTime(),
                                TIME_FORMAT
                        );

                LocalTime existingEnd =
                        LocalTime.parse(
                                existing.getEndTime(),
                                TIME_FORMAT
                        );


                boolean overlap =
                        candidateStart.isBefore(
                                existingEnd
                        )
                                &&
                                existingStart.isBefore(
                                        candidateEnd
                                );


                if (overlap) {
                    return false;
                }

            } catch (Exception ignored) {
            }
        }


        // ==================================================
        // 每日工作时长
        // ==================================================

        double dailyHours =
                0.0;


        for (ScheduleSuggestion existing :
                currentSchedule) {

            if (existing == null ||
                    !hasCompleteScheduleTime(
                            existing
                    )) {

                continue;
            }


            try {

                LocalDate existingDate =
                        LocalDate.parse(
                                existing.getDate()
                        );


                if (!candidateDate.equals(
                        existingDate
                )) {

                    continue;
                }


                LocalTime existingStart =
                        LocalTime.parse(
                                existing.getStartTime(),
                                TIME_FORMAT
                        );

                LocalTime existingEnd =
                        LocalTime.parse(
                                existing.getEndTime(),
                                TIME_FORMAT
                        );


                long minutes =
                        Duration.between(
                                existingStart,
                                existingEnd
                        ).toMinutes();


                if (minutes > 0) {

                    dailyHours +=
                            minutes / 60.0;
                }

            } catch (Exception ignored) {
            }
        }


        dailyHours +=
                candidateMinutes / 60.0;


        double dailyLimit =
                constraints
                        .getDaily_work_limit_hours();


        return dailyHours <= dailyLimit;
    }


    // ==========================================================
    // 第十四部分：获取当天可用时间
    // ==========================================================

    private List<TimeSlot> getAvailableSlots(
            LocalDate date,
            Constraints constraints) {

        List<TimeSlot> slots =
                new ArrayList<>();


        if (date == null ||
                constraints == null) {

            return slots;
        }


        String dayName =
                getEnglishDayName(
                        date.getDayOfWeek()
                );


        Map<String, List<List<String>>>
                availableHours =
                constraints.getAvailable_hours();


        if (availableHours == null) {
            return slots;
        }


        List<List<String>> ranges =
                availableHours.get(
                        dayName
                );


        if (ranges == null ||
                ranges.isEmpty()) {

            return slots;
        }


        for (List<String> range :
                ranges) {

            if (range == null ||
                    range.size() != 2) {

                continue;
            }


            try {

                LocalTime start =
                        LocalTime.parse(
                                range.get(0),
                                TIME_FORMAT
                        );

                LocalTime end =
                        LocalTime.parse(
                                range.get(1),
                                TIME_FORMAT
                        );


                if (end.isAfter(start)) {

                    slots.add(
                            new TimeSlot(
                                    start,
                                    end
                            )
                    );
                }

            } catch (Exception ignored) {
            }
        }


        slots.sort(
                Comparator.comparing(
                        slot -> slot.start
                )
        );


        return slots;
    }


    // ==========================================================
    // 第十五部分：复制任务
    // ==========================================================

    private ScheduleSuggestion copySuggestion(
            ScheduleSuggestion original) {

        ScheduleSuggestion copy =
                new ScheduleSuggestion();


        copy.setTaskId(
                original.getTaskId()
        );

        copy.setDate(
                original.getDate()
        );

        copy.setStartTime(
                original.getStartTime()
        );

        copy.setEndTime(
                original.getEndTime()
        );

        copy.setPriority(
                original.getPriority()
        );

        copy.setReason(
                original.getReason()
        );


        return copy;
    }


    // ==========================================================
    // 第十六部分：重新排期 reason
    // ==========================================================

    private String buildRescheduledReason(
            ScheduleSuggestion original,
            ScheduleSuggestion candidate) {

        return "原计划为 "
                + original.getDate()
                + " "
                + original.getStartTime()
                + "-"
                + original.getEndTime()
                + "，由于原时间不可用，"
                + "已重新安排至 "
                + candidate.getDate()
                + " "
                + candidate.getStartTime()
                + "-"
                + candidate.getEndTime()
                + "。原任务原因："
                + original.getReason();
    }


    // ==========================================================
    // 第十七部分：优先级
    // ==========================================================

    private int priorityWeight(
            ScheduleSuggestion suggestion) {

        if (suggestion == null ||
                suggestion.getPriority() == null) {

            return 0;
        }


        switch (suggestion.getPriority()) {

            case "高":
                return 3;

            case "中":
                return 2;

            case "低":
                return 1;

            default:
                return 0;
        }
    }


    // ==========================================================
    // 第十八部分：星期转换
    // ==========================================================

    private String getEnglishDayName(
            DayOfWeek dayOfWeek) {

        switch (dayOfWeek) {

            case MONDAY:
                return "monday";

            case TUESDAY:
                return "tuesday";

            case WEDNESDAY:
                return "wednesday";

            case THURSDAY:
                return "thursday";

            case FRIDAY:
                return "friday";

            case SATURDAY:
                return "saturday";

            case SUNDAY:
                return "sunday";

            default:
                throw new IllegalArgumentException(
                        "未知星期：" + dayOfWeek
                );
        }
    }


    // ==========================================================
    // 第十九部分：提取 taskId
    // ==========================================================

    private List<Integer> extractTaskIds(
            String error) {

        List<Integer> taskIds =
                new ArrayList<>();


        if (error == null) {
            return taskIds;
        }


        String[] parts =
                error.split("任务");


        for (int i = 1;
             i < parts.length;
             i++) {

            String part =
                    parts[i].trim();


            StringBuilder number =
                    new StringBuilder();


            for (int j = 0;
                 j < part.length();
                 j++) {

                char c =
                        part.charAt(j);


                if (Character.isDigit(c)) {

                    number.append(c);

                } else {

                    break;
                }
            }


            if (number.length() > 0) {

                try {

                    int taskId =
                            Integer.parseInt(
                                    number.toString()
                            );


                    if (!taskIds.contains(
                            taskId
                    )) {

                        taskIds.add(
                                taskId
                        );
                    }

                } catch (
                        NumberFormatException ignored) {
                }
            }
        }


        return taskIds;
    }


    // ==========================================================
    // 第二十部分：判断全部有效
    // ==========================================================

    public boolean areAllValid(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints) {

        if (suggestions == null ||
                constraints == null) {

            return false;
        }


        Map<Integer, List<String>> results =
                validateAll(
                        suggestions,
                        constraints
                );


        for (List<String> errors :
                results.values()) {

            if (errors != null &&
                    !errors.isEmpty()) {

                return false;
            }
        }


        return true;
    }


    // ==========================================================
    // 第二十一部分：weekStart
    // ==========================================================

    private LocalDate getWeekStart(
            Constraints constraints) {

        if (constraints == null ||
                constraints.getWeek() == null) {

            return null;
        }


        return parseDate(
                constraints
                        .getWeek()
                        .getStart()
        );
    }


    // ==========================================================
    // 第二十二部分：weekEnd
    // ==========================================================

    private LocalDate getWeekEnd(
            Constraints constraints) {

        if (constraints == null ||
                constraints.getWeek() == null) {

            return null;
        }


        return parseDate(
                constraints
                        .getWeek()
                        .getEnd()
        );
    }


    // ==========================================================
    // 第二十三部分：日期解析
    // ==========================================================

    private LocalDate parseDate(
            String date) {

        if (date == null ||
                date.isBlank()) {

            return null;
        }


        try {

            return LocalDate.parse(
                    date
            );

        } catch (Exception e) {

            return null;
        }
    }


    // ==========================================================
    // 第二十四部分：完整排期判断
    // ==========================================================

    private boolean hasCompleteScheduleTime(
            ScheduleSuggestion suggestion) {

        if (suggestion == null) {
            return false;
        }


        if (suggestion.getDate() == null ||
                suggestion.getDate().isBlank()) {

            return false;
        }


        if (suggestion.getStartTime() == null ||
                suggestion.getStartTime().isBlank()) {

            return false;
        }


        if (suggestion.getEndTime() == null ||
                suggestion.getEndTime().isBlank()) {

            return false;
        }


        return true;
    }


    // ==========================================================
    // 第二十五部分：时间段
    // ==========================================================

    private static class TimeSlot {

        private final LocalTime start;

        private final LocalTime end;


        private TimeSlot(
                LocalTime start,
                LocalTime end) {

            this.start = start;

            this.end = end;
        }
    }
}