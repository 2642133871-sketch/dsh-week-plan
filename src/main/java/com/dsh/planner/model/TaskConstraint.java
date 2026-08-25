package com.dsh.planner.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 单个任务的时间约束。
 *
 * 用于描述：
 *
 * 1. 固定星期
 * 2. 最早可执行日期
 * 3. 最晚可执行日期
 * 4. 只能上午
 * 5. 只能下午
 * 6. 最早执行时间
 * 7. 最晚完成时间
 *
 * TaskConstraint 只描述任务约束，
 * 不负责检查 available_hours，
 * 不负责检查任务冲突，
 * 不负责生成具体排期。
 */
public class TaskConstraint {

    private int taskId;

    /**
     * 固定星期。
     */
    private DayOfWeek fixedDayOfWeek;

    /**
     * 最早可执行日期。
     */
    private LocalDate earliestDate;

    /**
     * 最晚可执行日期。
     */
    private LocalDate latestDate;

    /**
     * 最早允许开始时间。
     */
    private LocalTime earliestTime;

    /**
     * 最晚必须完成时间。
     */
    private LocalTime latestTime;

    /**
     * 是否只能上午。
     */
    private boolean morningOnly;

    /**
     * 是否只能下午。
     */
    private boolean afternoonOnly;

    /**
     * 是否只允许安排在工作日（周一至周五）。
     */
    private boolean weekdaysOnly;


    public TaskConstraint() {
    }


    public TaskConstraint(int taskId) {

        this.taskId = taskId;
    }


    public int getTaskId() {

        return taskId;
    }


    public void setTaskId(int taskId) {

        this.taskId = taskId;
    }


    public DayOfWeek getFixedDayOfWeek() {

        return fixedDayOfWeek;
    }


    public void setFixedDayOfWeek(
            DayOfWeek fixedDayOfWeek) {

        this.fixedDayOfWeek =
                fixedDayOfWeek;
    }


    public LocalDate getEarliestDate() {

        return earliestDate;
    }


    public void setEarliestDate(
            LocalDate earliestDate) {

        this.earliestDate =
                earliestDate;
    }


    public LocalDate getLatestDate() {

        return latestDate;
    }


    public void setLatestDate(
            LocalDate latestDate) {

        this.latestDate =
                latestDate;
    }


    public LocalTime getEarliestTime() {

        return earliestTime;
    }


    public void setEarliestTime(
            LocalTime earliestTime) {

        this.earliestTime =
                earliestTime;
    }


    public LocalTime getLatestTime() {

        return latestTime;
    }


    public void setLatestTime(
            LocalTime latestTime) {

        this.latestTime =
                latestTime;
    }


    public boolean isMorningOnly() {

        return morningOnly;
    }


    public void setMorningOnly(
            boolean morningOnly) {

        this.morningOnly =
                morningOnly;
    }


    public boolean isAfternoonOnly() {

        return afternoonOnly;
    }


    public void setAfternoonOnly(
            boolean afternoonOnly) {

        this.afternoonOnly =
                afternoonOnly;
    }

    public boolean isWeekdaysOnly() {

        return weekdaysOnly;
    }

    public void setWeekdaysOnly(
            boolean weekdaysOnly) {

        this.weekdaysOnly =
                weekdaysOnly;
    }
}