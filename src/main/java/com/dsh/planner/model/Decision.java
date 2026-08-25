package com.dsh.planner.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 用户对一条待确认排期的决定。
 *
 * decisions.json 的元素：
 *
 * - task_id   待办编号
 * - decision  confirmed（确认，写入终表）
 *             或 rejected（拒绝，不写入终表）
 * - decided_at 拍板时刻（ISO 8601，可选；缺省由引擎补当前时间）
 */
public class Decision {

    public static final String CONFIRMED =
            "confirmed";

    public static final String REJECTED =
            "rejected";

    @JsonProperty("task_id")
    private int taskId;

    @JsonProperty("decision")
    private String decision;

    @JsonProperty("decided_at")
    private String decidedAt;

    public Decision() {
    }

    public Decision(
            int taskId,
            String decision,
            String decidedAt
    ) {
        this.taskId = taskId;
        this.decision = decision;
        this.decidedAt = decidedAt;
    }

    public int getTaskId() {
        return taskId;
    }

    public void setTaskId(int taskId) {
        this.taskId = taskId;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public String getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(String decidedAt) {
        this.decidedAt = decidedAt;
    }

    /**
     * 是否为确认。
     *
     * @JsonIgnore：避免 Jackson 把 boolean getter
     * 序列化成多余字段。
     */
    @JsonIgnore
    public boolean isConfirmed() {
        return CONFIRMED.equals(decision);
    }

    /**
     * 是否为拒绝。
     */
    @JsonIgnore
    public boolean isRejected() {
        return REJECTED.equals(decision);
    }

    @Override
    public String toString() {
        return "Decision{" +
                "taskId=" + taskId +
                ", decision='" + decision + '\'' +
                ", decidedAt='" + decidedAt + '\'' +
                '}';
    }
}
