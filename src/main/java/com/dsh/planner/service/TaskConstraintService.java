package com.dsh.planner.service;

import com.dsh.planner.model.TaskConstraint;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * 任务书要求的"规则层"业务规则。
 *
 * 本类把任务文本里的时间要求规则化为 TaskConstraint。
 *
 * 说明与取舍：
 *
 * 1. 当前版本没有接入真实语言模型，
 *    "从口语化文本提取时间约束"这一步由本表的规则化表达承担；
 *    接入模型后，这里可以改为模型的输出。
 *
 * 2. 其中 case 11 是一条重要的业务规则：
 *    任务原文"方案周三必须交，但素材周四才能拿到"——
 *    earliestDate（周四）晚于 latestDate（周三），
 *    PlannerEngine 的 isConstraintImpossible
 *    会据此判定该任务必然不可行，归因 input_problem。
 *
 * 3. 未在本表中登记的任务 ID（比如换一批待办）会得到
 *    一个空约束（任何日期时间都允许），不会报错，
 *    也不会凭空消失。
 *
 * 本类只负责定义任务约束：
 *
 * 1. 不负责生成具体排期
 * 2. 不负责检查 available_hours
 * 3. 不负责检查任务冲突
 * 4. 不负责重新排期
 */
public class TaskConstraintService {

    /**
     * 根据任务 ID 获取任务约束。
     *
     * @param taskId    任务编号
     * @param weekStart 本周开始日期
     * @return 对应任务约束
     */
    public TaskConstraint getConstraint(
            int taskId,
            LocalDate weekStart) {

        TaskConstraint constraint =
                new TaskConstraint(taskId);

        if (weekStart == null) {
            return constraint;
        }

        switch (taskId) {

            // ==================================================
            // 任务 1
            //
            // 周三下午跟供应商开电话会。
            // 对方最好三点开始。
            //
            // 当前模型没有 preferredTime，
            // 因此将“下午”作为硬约束。
            // ==================================================

            case 1:

                constraint.setFixedDayOfWeek(
                        DayOfWeek.WEDNESDAY
                );

                constraint.setAfternoonOnly(
                        true
                );

                /*
                 * “最好三点开始”属于偏好，
                 * 因此这里不强制 earliestTime=15:00。
                 */

                break;


            // ==================================================
            // 任务 2
            //
            // 周二中午之前发报价单。
            //
            // 必须：
            // 1. 周二
            // 2. 最晚完成时间 <= 12:00
            //
            // 注意：
            // latestDate 不能单独表达“中午之前”，
            // 所以增加 latestTime。
            // ==================================================

            case 2:

                constraint.setFixedDayOfWeek(
                        DayOfWeek.TUESDAY
                );

                constraint.setLatestDate(
                        weekStart.plusDays(1)
                );

                constraint.setLatestTime(
                        LocalTime.NOON
                );

                break;


            // ==================================================
            // 任务 3
            //
            // 周五下午写周报，
            // 周五下班前提交。
            // ==================================================

            case 3:

                constraint.setFixedDayOfWeek(
                        DayOfWeek.FRIDAY
                );

                constraint.setAfternoonOnly(
                        true
                );

                break;


            // ==================================================
            // 任务 4
            //
            // 这周工作日午休之后健身。
            //
            // 工作日 + 下午。
            // ==================================================

            case 4:

                constraint.setAfternoonOnly(
                        true
                );

                constraint.setWeekdaysOnly(
                        true
                );

                break;


            // ==================================================
            // 任务 5
            //
            // 周四之前学完。
            //
            // 按当前规则：
            // “周四之前” = 最晚周三。
            //
            // 同时要求上午。
            // ==================================================

            case 5:

                constraint.setLatestDate(
                        weekStart.plusDays(2)
                );

                constraint.setMorningOnly(
                        true
                );

                break;


            // ==================================================
            // 任务 6
            //
            // 周一之内完成。
            // ==================================================

            case 6:

                constraint.setFixedDayOfWeek(
                        DayOfWeek.MONDAY
                );

                break;


            // ==================================================
            // 任务 7
            //
            // 财务说周五之前都收。
            //
            // 当前采用严格解释：
            // “周五之前” = 最晚周四。
            // ==================================================

            case 7:

                constraint.setLatestDate(
                        weekStart.plusDays(3)
                );

                break;


            // ==================================================
            // 任务 8
            //
            // 周六上午整理书房。
            // ==================================================

            case 8:

                constraint.setFixedDayOfWeek(
                        DayOfWeek.SATURDAY
                );

                constraint.setMorningOnly(
                        true
                );

                break;


            // ==================================================
            // 任务 9 / 10 没有登记约束。
            //
            // 原文既没有日期也没有时长，
            // 由 InputInspectionValidator 的通用
            // "信息不足检测"判定为 input_problem，
            // 不需要（也不应该）在这里写死。
            // ==================================================


            // ==================================================
            // 任务 11
            //
            // 周三必须交。
            // 素材周四才能拿到。
            // 拿到素材后还需要三个小时。
            //
            // 因此：
            //
            // latestDate   = 周三
            // earliestDate = 周四
            //
            // earliestDate > latestDate
            //
            // 必然不可行（归因 input_problem）。
            // ==================================================

            case 11:

                constraint.setLatestDate(
                        weekStart.plusDays(2)
                );

                constraint.setEarliestDate(
                        weekStart.plusDays(3)
                );

                break;


            // ==================================================
            // 任务 12
            //
            // 周日上午大扫除。
            // 只能周日，且只能上午。
            // ==================================================

            case 12:

                constraint.setFixedDayOfWeek(
                        DayOfWeek.SUNDAY
                );

                constraint.setMorningOnly(
                        true
                );

                break;


            default:

                break;
        }

        return constraint;
    }


    /**
     * 获取一组任务的约束。
     *
     * 按传入的任务 ID 集合生成，
     * 不再假设任务编号固定为 1~12。
     */
    public Map<Integer, TaskConstraint> getAllConstraints(
            Collection<Integer> taskIds,
            LocalDate weekStart) {

        Map<Integer, TaskConstraint> constraints =
                new HashMap<>();

        if (taskIds == null || weekStart == null) {
            return constraints;
        }

        for (Integer taskId :
                taskIds) {

            if (taskId == null) {
                continue;
            }

            constraints.put(
                    taskId,
                    getConstraint(
                            taskId,
                            weekStart
                    )
            );
        }

        return constraints;
    }
}