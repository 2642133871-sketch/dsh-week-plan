package com.dsh.planner;

import com.dsh.planner.cli.CliOptions;
import com.dsh.planner.cli.CliSupport;
import com.dsh.planner.cli.CommitRunner;
import com.dsh.planner.cli.FinalizeRunner;
import com.dsh.planner.cli.ProposeRunner;
import com.dsh.planner.cli.ValidateRunner;
import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.dsh.planner.service.ConfirmationService;
import com.dsh.planner.service.OutputService;
import com.dsh.planner.service.PlannerEngine;
import com.dsh.planner.service.ScheduleSuggestionGenerator;
import com.dsh.planner.service.TaskParser;
import com.dsh.planner.util.FileLoader;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class Main {

    public static void main(String[] args) {

        CliOptions options = CliOptions.parse(args);

        // --json-stdout 模式：强制 UTF-8 输出，
        // 避免 Windows 控制台默认编码（GBK）破坏中文 JSON，
        // 保证 host 插件按 UTF-8 解析 stdout 不出乱码。
        if (options.isJsonStdout()) {

            try {

                System.setOut(
                        new PrintStream(
                                new java.io.FileOutputStream(
                                        java.io.FileDescriptor.out
                                ),
                                true,
                                java.nio.charset.StandardCharsets.UTF_8
                        )
                );

            } catch (Exception ignored) {
                // 保持默认输出
            }
        }

        switch (options.getMode()) {

            case CliOptions.MODE_PROPOSE -> {
                new ProposeRunner().run(options);
                return;
            }

            case CliOptions.MODE_FINALIZE -> {
                new FinalizeRunner().run(options);
                return;
            }

            case CliOptions.MODE_VALIDATE -> {
                new ValidateRunner().run(options);
                return;
            }

            case CliOptions.MODE_COMMIT -> {
                new CommitRunner().run(options);
                return;
            }

            default -> runInteractive(options);
        }
    }

    /**
     * 原始控制台交互流程（默认模式，向后兼容）。
     *
     * 任务书对齐的新流程走 propose / finalize 两阶段
     * （DSH 界面逐条拍板），本模式保留供命令行独立使用。
     */
    private static void runInteractive(
            CliOptions options) {

        // =====================================================
        // 0. 参数取值
        //
        // --input-dir <dir>    输入目录（默认 data）
        // --output-dir <dir>   输出目录（默认 . ）
        // --auto-confirm        跳过交互式确认，全部自动确认
        // --json-stdout         结果以 JSON 输出到 stdout（不写文件）
        // --quiet               减少控制台日志
        // =====================================================

        String inputDir = options.getInputDir();
        String outputDir = options.getOutputDir();
        boolean autoConfirm = options.isAutoConfirm();
        boolean jsonStdout = options.isJsonStdout();
        boolean quiet = options.isQuiet();

        // json-stdout 模式：抑制所有控制台输出，最后只输出 JSON
        PrintStream realOut = System.out;
        if (jsonStdout) {
            quiet = true;
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        }

        if (!quiet) {
            System.out.println("=================================");
            System.out.println("       DSH 周计划助手");
            System.out.println("=================================");
        }

        // =====================================================
        // 1. 读取 tasks.txt
        // =====================================================

        if (!quiet) {
            System.out.println();
            System.out.println("========== 读取任务 ==========");
        }

        String tasksText =
                FileLoader.readFile(
                        inputDir,
                        "tasks.txt");

        List<Task> tasks =
                TaskParser.parse(tasksText);

        if (tasks == null) {
            tasks = List.of();
        }

        System.out.println(
                "任务数量：" + tasks.size()
        );


        // =====================================================
        // 2. taskId -> 任务原文
        //
        // 失败记录的 evidence 需要"输入原文里
        // 导致失败的那句话"，建议对象本身
        // 不携带原文，所以在 Main 这里构建映射
        // 传给引擎。
        // =====================================================

        Map<Integer, String> taskTexts =
                new HashMap<>();

        for (Task task :
                tasks) {

            if (task != null) {

                taskTexts.put(
                        task.getTaskId(),
                        task.getContent()
                );
            }
        }

        // =====================================================
        // 3. 读取 constraints.json
        // =====================================================

        if (!quiet) {
            System.out.println();
            System.out.println("========== 读取约束 ==========");
        }

        String constraintsText =
                FileLoader.readFile(
                        inputDir,
                        "constraints.json");

        Constraints constraints;

        try {

            ObjectMapper objectMapper =
                    new ObjectMapper();

            constraints =
                    objectMapper.readValue(
                            constraintsText,
                            Constraints.class
                    );

        } catch (Exception e) {

            System.out.println(
                    "constraints.json 读取失败："
                            + e.getMessage()
            );

            e.printStackTrace();

            return;
        }

        // =====================================================
        // 4. 获取本周开始日期
        // =====================================================

        LocalDate weekStart;

        try {

            if (constraints.getWeek() == null ||
                    constraints.getWeek().getStart() == null) {

                throw new IllegalArgumentException(
                        "week.start 为空"
                );
            }

            weekStart =
                    LocalDate.parse(
                            constraints
                                    .getWeek()
                                    .getStart()
                    );

        } catch (Exception e) {

            System.out.println(
                    "本周开始日期解析失败"
            );

            e.printStackTrace();

            return;
        }

        System.out.println(
                "本周开始：" + weekStart
        );

        System.out.println(
                "本周结束：" +
                        constraints
                                .getWeek()
                                .getEnd()
        );

        System.out.println(
                "每日工作上限：" +
                        constraints
                                .getDaily_work_limit_hours() +
                        " 小时"
        );

        // =====================================================
        // 5. 生成初始排期建议
        // =====================================================

        System.out.println();
        System.out.println("========== 生成初始排期建议 ==========");

        ScheduleSuggestionGenerator generator =
                new ScheduleSuggestionGenerator();

        List<ScheduleSuggestion> suggestions =
                generator.generate(
                        tasks,
                        weekStart
                );

        if (suggestions == null) {
            suggestions = List.of();
        }

        System.out.println(
                "生成初始任务候选数量："
                        + suggestions.size()
        );

        for (ScheduleSuggestion suggestion :
                suggestions) {

            if (suggestion == null) {
                continue;
            }

            System.out.println();

            System.out.println(
                    "任务 "
                            + suggestion.getTaskId()
                            + " | "
                            + formatValue(
                            suggestion.getDate()
                    )
                            + " | "
                            + formatValue(
                            suggestion.getStartTime()
                    )
                            + "-"
                            + formatValue(
                            suggestion.getEndTime()
                    )
                            + " | 优先级："
                            + formatValue(
                            suggestion.getPriority()
                    )
            );

            System.out.println(
                    "  原因："
                            + suggestion.getReason()
            );
        }

        // =====================================================
        // 6. 构建最终合法排期
        //    （含重试与失败归因，见 PlannerEngine）
        // =====================================================

        System.out.println();
        System.out.println("========== 构建最终排期 ==========");

        PlannerEngine plannerEngine =
                new PlannerEngine();

        List<ScheduleSuggestion> finalSchedule;

        try {

            finalSchedule =
                    plannerEngine.buildValidSchedule(
                            suggestions,
                            constraints,
                            taskTexts
                    );

        } catch (Exception e) {

            System.out.println(
                    "构建最终排期失败："
                            + e.getMessage()
            );

            e.printStackTrace();

            return;
        }

        if (finalSchedule == null) {
            finalSchedule = List.of();
        }

        List<FailureRecord> failures =
                plannerEngine.getFailures();

        if (failures == null) {
            failures = List.of();
        }


        // =====================================================
        // 7. 失败任务
        // =====================================================

        System.out.println(
                "========== 失败任务 =========="
        );

        if (failures.isEmpty()) {

            System.out.println(
                    "没有失败任务。"
            );

        } else {

            for (FailureRecord failure :
                    failures) {

                if (failure == null) {
                    continue;
                }

                System.out.println(
                        "任务 "
                                + failure.getTaskId()
                                + " | attempts="
                                + failure.getAttempts()
                                + " | attribution="
                                + failure.getAttribution()
                );

                System.out.println(
                        "  evidence："
                                + failure.getEvidence()
                );

                System.out.println(
                        "  原因："
                                + failure.getLastError()
                );

                System.out.println();
            }
        }

        // =====================================================
        // 8. 逐条确认
        //
        // 任务书要求：通过校验的建议只是"待确认"，
        // 用户逐条拍板后才写入最终结果。
        // y = confirmed，n = rejected（仍保留在结果文件中）。
        // =====================================================

        System.out.println();
        System.out.println("========== 逐条确认排期 ==========");
        System.out.println(
                "对每条安排输入 y（确认）或 n（拒绝）。"
        );
        System.out.println(
                "拒绝的条目会以 status=rejected 保留在结果文件中。"
        );

        List<ScheduleFinalRecord> records =
                new ArrayList<>();

        if (autoConfirm) {

            // ==================================================
            // 非交互模式：全部自动确认
            // ==================================================

            if (!quiet) {
                System.out.println(
                        "（--auto-confirm 模式：跳过交互确认，全部自动确认）"
                );
            }

            DateTimeFormatter fmt =
                    DateTimeFormatter.ISO_OFFSET_DATE_TIME;

            for (ScheduleSuggestion suggestion :
                    finalSchedule) {

                if (suggestion == null) {
                    continue;
                }

                records.add(
                        ScheduleFinalRecord.of(
                                suggestion,
                                ScheduleFinalRecord
                                        .STATUS_CONFIRMED,
                                OffsetDateTime
                                        .now()
                                        .format(fmt)
                        )
                );
            }

        } else {

            // ==================================================
            // 交互模式：控制台逐条 y/n
            // ==================================================

            // =====================================================
            // 控制台使用系统默认编码（Windows 通常是 GBK），
            // 与 cmd 默认代码页保持一致，避免中文乱码。
            // 数据文件仍由 FileLoader / Jackson 按 UTF-8 读取。
            // =====================================================

            BufferedReader reader =
                    new BufferedReader(
                            new InputStreamReader(
                                    System.in,
                                    Charset.defaultCharset()
                            )
                    );

            ConfirmationService confirmationService =
                    new ConfirmationService(
                            reader
                    );

            for (ScheduleSuggestion suggestion :
                    finalSchedule) {

                if (suggestion == null) {
                    continue;
                }

                records.add(
                        confirmationService.confirm(
                                suggestion
                        )
                );
            }
        }

        long confirmedCount =
                records.stream()
                        .filter(record ->
                                record != null
                                        &&
                                        ScheduleFinalRecord
                                                .STATUS_CONFIRMED
                                                .equals(
                                                        record.getStatus()
                                                )
                        )
                        .count();

        long rejectedCount =
                records.size()
                        - confirmedCount;

        System.out.println();
        System.out.println(
                "确认：" + confirmedCount
                        + " 条，拒绝："
                        + rejectedCount + " 条。"
        );

        // =====================================================
        // 9. 输出结果
        //
        // --json-stdout 模式：合并 JSON 输出到 stdout
        // 普通模式：写 schedule_final.json + failures.json
        // =====================================================

        boolean outputSuccess = true;

        if (jsonStdout) {

            try {

                ObjectMapper mapper =
                        new ObjectMapper();

                var result =
                        mapper.createObjectNode();

                result.set(
                        "schedule",
                        mapper.valueToTree(records)
                );

                result.set(
                        "failures",
                        mapper.valueToTree(failures)
                );

                var stats =
                        mapper.createObjectNode();

                stats.put(
                        "total_tasks",
                        tasks.size()
                );

                stats.put(
                        "confirmed",
                        confirmedCount
                );

                stats.put(
                        "rejected",
                        rejectedCount
                );

                stats.put(
                        "failed",
                        failures.size()
                );

                result.set(
                        "stats",
                        stats
                );

                realOut.println(
                        mapper.writeValueAsString(
                                result
                        )
                );

            } catch (Exception e) {

                outputSuccess = false;

                System.err.println(
                        "JSON 输出失败："
                                + e.getMessage()
                );

                e.printStackTrace();
            }

        } else {

            if (!quiet) {
                System.out.println();
                System.out.println(
                        "========== 输出结果文件 =========="
                );
            }

            try {

                OutputService outputService =
                        new OutputService(
                                outputDir
                        );

                outputService.writeResults(
                        records,
                        failures
                );

                if (!quiet) {
                    System.out.println(
                            "schedule_final.json 已生成。"
                    );

                    System.out.println(
                            "failures.json 已生成。"
                    );
                }

            } catch (Exception e) {

                outputSuccess = false;

                System.out.println(
                        "结果文件生成失败："
                                + e.getMessage()
                );

                e.printStackTrace();
            }
        }

        // json-stdout 模式：输出完 JSON 即退出
        if (jsonStdout) {
            return;
        }

        // =====================================================
        // 10. 任务处理统计与守恒检查
        //
        // schedule_final.json（confirmed + rejected）
        // 与 failures.json 合起来必须覆盖全部待办，
        // 不重不漏。
        // =====================================================

        System.out.println();
        System.out.println(
                "========== 任务处理统计 =========="
        );

        Set<Integer> scheduledTaskIds =
                new HashSet<>();

        for (ScheduleFinalRecord record :
                records) {

            if (record != null) {

                scheduledTaskIds.add(
                        record.getTaskId()
                );
            }
        }

        Set<Integer> failureTaskIds =
                new HashSet<>();

        for (FailureRecord failure :
                failures) {

            if (failure != null) {

                failureTaskIds.add(
                        failure.getTaskId()
                );
            }
        }

        Set<Integer> allTaskIds =
                new HashSet<>();

        for (Task task :
                tasks) {

            if (task != null) {

                allTaskIds.add(
                        task.getTaskId()
                );
            }
        }

        System.out.println(
                "任务总数：" + allTaskIds.size()
        );

        System.out.println(
                "进入确认流程：" + scheduledTaskIds.size()
        );

        System.out.println(
                "  其中 confirmed："
                        + confirmedCount
        );

        System.out.println(
                "  其中 rejected："
                        + rejectedCount
        );

        System.out.println(
                "排期失败（failures.json）："
                        + failureTaskIds.size()
        );

        // =====================================================
        // 11. 守恒检查：不重不漏
        // =====================================================

        System.out.println();
        System.out.println(
                "========== 完整性检查 =========="
        );

        Set<Integer> processedTaskIds =
                new HashSet<>();

        processedTaskIds.addAll(
                scheduledTaskIds
        );

        processedTaskIds.addAll(
                failureTaskIds
        );

        boolean noOverlap =
                scheduledTaskIds.stream()
                        .noneMatch(
                                failureTaskIds::contains
                        );

        boolean allProcessed =
                processedTaskIds.size()
                        == allTaskIds.size();

        if (allProcessed && noOverlap) {

            System.out.println(
                    "任务完整性检查通过："
                            + "所有待办均出现在 schedule_final.json"
                            + " 或 failures.json 中，不重不漏。"
            );

        } else {

            if (!allProcessed) {

                Set<Integer> missingTaskIds =
                        new HashSet<>();

                for (Integer taskId :
                        allTaskIds) {

                    if (!processedTaskIds.contains(
                            taskId
                    )) {

                        missingTaskIds.add(
                                taskId
                        );
                    }
                }

                System.out.println(
                        "警告：以下任务没有处理结果："
                                + missingTaskIds
                );
            }

            if (!noOverlap) {

                System.out.println(
                        "警告：有任务同时出现在"
                                + "成功排期和失败记录中。"
                );
            }
        }

        // =====================================================
        // 11b. 文件级完整性检查（写盘后产物互斥 + 恰好覆盖）
        // =====================================================

        CliSupport.FileIntegrityReport integrity =
                CliSupport.checkFileIntegrity(
                        allTaskIds,
                        records,
                        failures,
                        Set.of(),
                        Set.of()
                );

        System.out.println(
                "========== 文件完整性检查 =========="
        );

        System.out.println(
                "schedule_final.json 与 failures.json "
                        + "的 task_id 互斥："
                        + (integrity.getInBoth().isEmpty()
                        ? "是"
                        : "否（同时出现："
                        + integrity.getInBoth()
                        + "）")
        );

        System.out.println(
                "成功 " + integrity.getSuccessCount()
                        + " 条 / 失败 "
                        + integrity.getFailureCount()
                        + " 条"
        );

        System.out.println(
                "全部待办恰好出现在两文件之一："
                        + (integrity.getMissingFromBoth().isEmpty()
                        ? "是"
                        : "否（两者之外："
                        + integrity.getMissingFromBoth()
                        + "）")
        );

        // =====================================================
        // 12. 最终排期验证
        // =====================================================

        System.out.println();
        System.out.println(
                "========== 最终排期验证 =========="
        );

        boolean valid;

        try {

            valid =
                    plannerEngine.areAllValid(
                            finalSchedule,
                            constraints
                    );

        } catch (Exception e) {

            valid = false;

            System.out.println(
                    "验证过程中发生异常："
                            + e.getMessage()
            );
        }

        if (valid) {

            System.out.println(
                    "进入确认流程的排期本身全部合法。"
            );

        } else {

            System.out.println(
                    "进入确认流程的排期仍然存在规则问题。"
            );
        }

        // =====================================================
        // 13. 最终状态
        // =====================================================

        System.out.println();

        if (!failures.isEmpty()) {

            System.out.println(
                    "注意：存在 "
                            + failures.size()
                            + " 个失败任务，"
                            + "已写入 failures.json。"
            );
        }

        if (allProcessed && noOverlap
                && valid && outputSuccess) {

            System.out.println(
                    "最终结果：排期验证通过，"
                            + "所有任务不重不漏，"
                            + "结果文件生成成功。"
            );

        } else {

            System.out.println(
                    "最终结果：仍需要检查排期、"
                            + "任务处理结果或结果文件。"
            );
        }

        System.out.println();

        System.out.println("=================================");
        System.out.println("       DSH 周计划生成完成！");
        System.out.println("=================================");
    }

    /**
     * null / 空字符串显示为“未安排”。
     */
    private static String formatValue(
            String value) {

        if (value == null ||
                value.isBlank()) {

            return "未安排";
        }

        return value;
    }
}
