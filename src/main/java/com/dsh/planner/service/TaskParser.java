package com.dsh.planner.service;

import com.dsh.planner.model.Task;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class TaskParser {

    /**
     * 把 tasks.txt 的原始文本解析成 Task 列表
     *
     * 重复的 task_id 取第一次出现，忽略后续并打警告日志——
     * 重复编号会同时产出两条排期建议，直接破坏
     * 「每条待办恰好出现在两个文件之一」的守恒。
     */
    public static List<Task> parse(String text) {

        List<Task> tasks = new ArrayList<>();

        Set<Integer> seenTasks =
                new LinkedHashSet<>();

        String[] lines = text.split("\\R");

        for (String line : lines) {

            line = line.trim();

            // 跳过空行与注释行
            if (line.isEmpty()) {
                continue;
            }

            if (line.startsWith("#")) {
                continue;
            }

            // 只处理类似：
            // 1. xxx
            // 2. xxx
            if (!line.matches("^\\d+\\..+")) {
                continue;
            }

            int dotIndex = line.indexOf('.');

            int taskId = Integer.parseInt(
                    line.substring(0, dotIndex)
            );

            if (!seenTasks.add(taskId)) {

                EngineLog.log(
                        "warn: tasks.txt 出现重复编号 " + taskId
                                + "，忽略后一条（取第一条）："
                                + line
                );

                continue;
            }

            String content = line.substring(dotIndex + 1).trim();

            tasks.add(new Task(taskId, content));
        }

        return tasks;
    }
}