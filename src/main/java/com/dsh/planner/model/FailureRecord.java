package com.dsh.planner.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public class FailureRecord {

    @JsonProperty("task_id")
    private int taskId;

    @JsonProperty("attempts")
    private int attempts;

    @JsonProperty("attribution")
    private String attribution;

    @JsonProperty("evidence")
    private String evidence;

    @JsonProperty("last_error")
    private String lastError;

    public FailureRecord() {
    }

    public FailureRecord(
            int taskId,
            int attempts,
            String attribution,
            String evidence,
            String lastError
    ) {
        this.taskId = taskId;
        this.attempts = attempts;
        this.attribution = attribution;
        this.evidence = evidence;
        this.lastError = lastError;
    }

    public int getTaskId() {
        return taskId;
    }

    public void setTaskId(int taskId) {
        this.taskId = taskId;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public String getAttribution() {
        return attribution;
    }

    public void setAttribution(String attribution) {
        this.attribution = attribution;
    }

    public String getEvidence() {
        return evidence;
    }

    public void setEvidence(String evidence) {
        this.evidence = evidence;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    @Override
    public String toString() {
        return "FailureRecord{" +
                "taskId=" + taskId +
                ", attempts=" + attempts +
                ", attribution='" + attribution + '\'' +
                ", evidence='" + evidence + '\'' +
                ", lastError='" + lastError + '\'' +
                '}';
    }
}