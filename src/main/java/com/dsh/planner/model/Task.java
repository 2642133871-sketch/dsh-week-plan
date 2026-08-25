package com.dsh.planner.model;

public class Task {

    private final int taskId;
    private final String content;

    public Task(int taskId, String content) {
        this.taskId = taskId;
        this.content = content;
    }

    public int getTaskId() {
        return taskId;
    }

    public String getContent() {
        return content;
    }

    @Override
    public String toString() {
        return "Task{" +
                "taskId=" + taskId +
                ", content='" + content + '\'' +
                '}';
    }
}