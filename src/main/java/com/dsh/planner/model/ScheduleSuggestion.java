package com.dsh.planner.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public class ScheduleSuggestion {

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

    public ScheduleSuggestion() {
    }

    public ScheduleSuggestion(
            int taskId,
            String date,
            String startTime,
            String endTime,
            String priority,
            String reason
    ) {
        this.taskId = taskId;
        this.date = date;
        this.startTime = startTime;
        this.endTime = endTime;
        this.priority = priority;
        this.reason = reason;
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

    @Override
    public String toString() {
        return "ScheduleSuggestion{" +
                "taskId=" + taskId +
                ", date='" + date + '\'' +
                ", startTime='" + startTime + '\'' +
                ", endTime='" + endTime + '\'' +
                ", priority='" + priority + '\'' +
                ", reason='" + reason + '\'' +
                '}';
    }
}