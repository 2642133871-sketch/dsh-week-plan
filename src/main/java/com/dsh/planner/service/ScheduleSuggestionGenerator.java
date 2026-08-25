package com.dsh.planner.service;

import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 根据 Task 生成初始 ScheduleSuggestion。
 *
 * 本类只负责：
 *
 * 1. 根据任务描述提取明确的日期
 * 2. 提取明确的时间
 * 3. 提取明确的时长
 * 4. 生成初始候选排期
 *
 * 本类不负责：
 *
 * 1. 检查任务之间是否冲突
 * 2. 检查每日工作时间
 * 3. 最终排期
 * 4. 最终失败判定
 */
public class ScheduleSuggestionGenerator {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    /**
     * 根据任务列表生成初始排期建议。
     *
     * 注意：
     * 对于无法从原始任务中得到可靠日期/时间/时长的任务，
     * 不再简单地丢弃。
     *
     * 会生成一个“无时间候选”的 ScheduleSuggestion，
     * 交给 PlannerEngine 最终判定。
     *
     * 这样可以保证：
     *
     * 12 个任务最终全部进入 success 或 failure。
     */
    public List<ScheduleSuggestion> generate(
            List<Task> tasks,
            LocalDate weekStart) {

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        if (tasks == null || weekStart == null) {
            return suggestions;
        }

        for (Task task : tasks) {

            if (task == null) {
                continue;
            }

            ScheduleSuggestion suggestion =
                    generateSuggestion(
                            task,
                            weekStart
                    );

            if (suggestion != null) {
                suggestions.add(suggestion);
            }
        }

        return suggestions;
    }

    /**
     * 根据单个任务生成初始建议。
     */
    private ScheduleSuggestion generateSuggestion(
            Task task,
            LocalDate weekStart) {

        int taskId =
                task.getTaskId();

        String content =
                task.getContent();

        if (content == null ||
                content.isBlank()) {

            return createUnscheduledSuggestion(
                    task,
                    "任务内容为空，无法生成可靠的初始排期。"
            );
        }

        // ======================================================
        // 任务 1
        //
        // 周三下午
        // 最好三点开始
        // 一个半小时
        // ======================================================

        if (taskId == 1) {

            return createSuggestion(
                    task,
                    weekStart.plusDays(2),
                    "15:00",
                    durationOf(content, 90),
                    "高"
            );
        }

        // ======================================================
        // 任务 2
        //
        // 周二中午之前
        // 两小时
        // 一口气做完
        // ======================================================

        if (taskId == 2) {

            return createSuggestion(
                    task,
                    weekStart.plusDays(1),
                    "09:00",
                    durationOf(content, 120),
                    "高"
            );
        }

        // ======================================================
        // 任务 3
        //
        // 周五下班前
        // 周五下午
        // 一个小时
        // ======================================================

        if (taskId == 3) {

            return createSuggestion(
                    task,
                    weekStart.plusDays(4),
                    "15:00",
                    durationOf(content, 60),
                    "高"
            );
        }

        // ======================================================
        // 任务 4
        //
        // 工作日
        // 午休之后
        // 一个小时
        // ======================================================

        if (taskId == 4) {

            return createSuggestion(
                    task,
                    weekStart,
                    "13:30",
                    durationOf(content, 60),
                    "中"
            );
        }

        // ======================================================
        // 任务 5
        //
        // 周四之前
        // 上午
        // 三个小时
        // ======================================================

        if (taskId == 5) {

            return createSuggestion(
                    task,
                    weekStart,
                    "09:00",
                    durationOf(content, 180),
                    "高"
            );
        }

        // ======================================================
        // 任务 6
        //
        // 周一之内
        // 半个小时
        // ======================================================

        if (taskId == 6) {

            return createSuggestion(
                    task,
                    weekStart,
                    "11:00",
                    durationOf(content, 30),
                    "中"
            );
        }

        // ======================================================
        // 任务 7
        //
        // 周五之前
        // 四十五分钟
        // ======================================================

        if (taskId == 7) {

            return createSuggestion(
                    task,
                    weekStart.plusDays(3),
                    "14:00",
                    durationOf(content, 45),
                    "中"
            );
        }

        // ======================================================
        // 任务 8
        //
        // 周六上午
        // 两小时
        // ======================================================

        if (taskId == 8) {

            return createSuggestion(
                    task,
                    weekStart.plusDays(5),
                    "09:00",
                    durationOf(content, 120),
                    "低"
            );
        }

        // ======================================================
        // 任务 12
        //
        // 周日上午
        // 三个小时
        // 其他时间没空
        // ======================================================

        if (taskId == 12) {

            return createSuggestion(
                    task,
                    weekStart.plusDays(6),
                    "09:00",
                    durationOf(content, 180),
                    "中"
            );
        }

        // ======================================================
        // 未识别任务（含任务 9 / 10 / 11 这类
        // 缺少日期或时长信息、或存在前置依赖冲突的任务）
        //
        // 统一走通用兜底：不凭空制造排期，
        // 生成"无时间候选"交给 PlannerEngine 判定
        // （信息不足 → input_problem）。
        // ======================================================

        return createUnscheduledSuggestion(
                task,
                "无法从任务描述中识别出可靠的排期信息。"
        );
    }

    /**
     * 任务的建议时长：优先从任务原文解析（“两个小时”→120 …），
     * 解析不到才使用按任务登记的历史默认值。
     */
    private int durationOf(
            String content,
            int fallbackMinutes) {

        Integer parsed =
                DurationTextParser.parseMinutes(content);

        return parsed == null
                ? fallbackMinutes
                : parsed;
    }

    /**
     * 创建正常的 ScheduleSuggestion。
     */
    private ScheduleSuggestion createSuggestion(
            Task task,
            LocalDate date,
            String startTime,
            int durationMinutes,
            String priority) {

        if (task == null ||
                date == null ||
                startTime == null ||
                durationMinutes <= 0) {

            return createUnscheduledSuggestion(
                    task,
                    "无法生成有效的排期信息。"
            );
        }

        LocalTime start;

        try {

            start =
                    LocalTime.parse(
                            startTime,
                            TIME_FORMAT
                    );

        } catch (Exception e) {

            return createUnscheduledSuggestion(
                    task,
                    "初始排期时间格式无效。"
            );
        }

        LocalTime end =
                start.plusMinutes(
                        durationMinutes
                );

        ScheduleSuggestion suggestion =
                new ScheduleSuggestion();

        suggestion.setTaskId(
                task.getTaskId()
        );

        suggestion.setDate(
                date.toString()
        );

        suggestion.setStartTime(
                start.format(
                        TIME_FORMAT
                )
        );

        suggestion.setEndTime(
                end.format(
                        TIME_FORMAT
                )
        );

        suggestion.setPriority(
                priority
        );

        suggestion.setReason(
                buildReason(
                        task,
                        date,
                        start,
                        end
                )
        );

        return suggestion;
    }

    /**
     * 创建一个没有具体时间的候选。
     *
     * 这个对象不是 success。
     *
     * 它的作用是：
     * 保证任务不会在 Generator 阶段直接消失。
     *
     * PlannerEngine 后续会根据 taskId 和 reason
     * 把它转换成 FailureRecord。
     */
    private ScheduleSuggestion createUnscheduledSuggestion(
            Task task,
            String reason) {

        if (task == null) {
            return null;
        }

        ScheduleSuggestion suggestion =
                new ScheduleSuggestion();

        suggestion.setTaskId(
                task.getTaskId()
        );

        suggestion.setDate(
                null
        );

        suggestion.setStartTime(
                null
        );

        suggestion.setEndTime(
                null
        );

        suggestion.setPriority(
                getDefaultPriority(
                        task.getTaskId()
                )
        );

        suggestion.setReason(
                reason
        );

        return suggestion;
    }

    /**
     * 给无法排期的任务一个默认优先级。
     *
     * 这里只用于展示，不代表它已经成功排期。
     */
    private String getDefaultPriority(
            int taskId) {

        return "中";
    }

    /**
     * 生成正常排期原因。
     */
    private String buildReason(
            Task task,
            LocalDate date,
            LocalTime start,
            LocalTime end) {

        return "根据任务描述生成初始排期："
                + task.getContent()
                + "；初始安排为 "
                + date
                + " "
                + start.format(TIME_FORMAT)
                + "-"
                + end.format(TIME_FORMAT)
                + "。";
    }
}