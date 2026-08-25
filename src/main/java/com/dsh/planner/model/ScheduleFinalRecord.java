package com.dsh.planner.model;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * schedule_final.json 的元素。
 *
 * 任务书规格：
 *
 * 数组，元素 = 建议全部字段
 * + status（confirmed / rejected）
 * + decided_at（ISO 时间戳）
 *
 * 通过校验、用户也确认的条目 status=confirmed；
 * 通过校验、但被用户拒绝的条目 status=rejected，
 * 同样保留在本文件中，保证 12 条待办不重不漏。
 */
public class ScheduleFinalRecord {

    public static final String STATUS_CONFIRMED =
            "confirmed";

    public static final String STATUS_REJECTED =
            "rejected";

    @JsonProperty("task_id")
    private int taskId;

    @JsonProperty("date")
    private String date;

    @JsonProperty("start_time")
    private String startTime;

    @JsonProperty("end_time")
    private String endTime;

    @JsonProperty("priority")
    private String priority;

    @JsonProperty("reason")
    private String reason;

    @JsonProperty("status")
    private String status;

    @JsonProperty("decided_at")
    private String decidedAt;

    public ScheduleFinalRecord() {
    }

    public ScheduleFinalRecord(
            int taskId,
            String date,
            String startTime,
            String endTime,
            String priority,
            String reason,
            String status,
            String decidedAt
    ) {
        this.taskId = taskId;
        this.date = date;
        this.startTime = startTime;
        this.endTime = endTime;
        this.priority = priority;
        this.reason = reason;
        this.status = status;
        this.decidedAt = decidedAt;
    }

    /**
     * 从一条排期建议生成最终记录。
     */
    public static ScheduleFinalRecord of(
            ScheduleSuggestion suggestion,
            String status,
            String decidedAt) {

        return new ScheduleFinalRecord(
                suggestion.getTaskId(),
                suggestion.getDate(),
                suggestion.getStartTime(),
                suggestion.getEndTime(),
                suggestion.getPriority(),
                suggestion.getReason(),
                status,
                decidedAt
        );
    }

    public int getTaskId() {
        return taskId;
    }

    public void setTaskId(int taskId) {
        this.taskId = taskId;
    }

    public String getDate() {
        return date;
    }

    public void setDate(String date) {
        this.date = date;
    }

    public String getStartTime() {
        return startTime;
    }

    public void setStartTime(String startTime) {
        this.startTime = startTime;
    }

    public String getEndTime() {
        return endTime;
    }

    public void setEndTime(String endTime) {
        this.endTime = endTime;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(String decidedAt) {
        this.decidedAt = decidedAt;
    }

    @Override
    public String toString() {
        return "ScheduleFinalRecord{" +
                "taskId=" + taskId +
                ", date='" + date + '\'' +
                ", startTime='" + startTime + '\'' +
                ", endTime='" + endTime + '\'' +
                ", priority='" + priority + '\'' +
                ", reason='" + reason + '\'' +
                ", status='" + status + '\'' +
                ", decidedAt='" + decidedAt + '\'' +
                '}';
    }
}
