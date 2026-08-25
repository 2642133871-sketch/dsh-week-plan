package com.dsh.planner.cli;

import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * propose 模式（待确认队列 + 增量重跑）测试。
 */
public class ProposeRunnerTest {

    private static final String[] TASKS = {
            "1. 周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
            "2. 给客户的报价单必须周二中午之前发出去,做完大概要两个小时,我想一口气做完不被打断。",
            "3. 周报每周五下班前要交,写周报大概一个小时,别安排太早,周五下午写才有内容可写。",
            "9. 抽空学下英语。"
    };

    @TempDir
    Path tempDir;

    private Path inputDir() throws Exception {

        Path input = tempDir.resolve("in");

        Files.createDirectories(input);

        return input;
    }

    private Path outputDir() throws Exception {

        Path output = tempDir.resolve("out");

        Files.createDirectories(output);

        return output;
    }

    private CliOptions proposeOptions(
            Path input,
            Path output) {

        return CliTestSupport.options(
                input,
                output,
                CliOptions.MODE_PROPOSE
        );
    }

    @Test
    public void fullProposeWritesPendingFailuresAndSnapshot()
            throws Exception {

        Path input = inputDir();

        Path output = outputDir();

        CliTestSupport.writeTasks(
                input,
                TASKS
        );

        CliTestSupport.writeConstraints(input);

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new ProposeRunner().run(
                                proposeOptions(
                                        input,
                                        output
                                )
                        )
                );

        JsonNode result =
                CliTestSupport.parseJson(stdout);

        assertEquals(
                "propose",
                result.get("phase").asText()
        );

        JsonNode stats =
                result.get("stats");

        assertEquals(
                4,
                stats.get("total_tasks").asInt()
        );

        assertEquals(
                3,
                stats.get("pending").asInt(),
                "任务 1/2/3 应通过校验进入待确认"
        );

        assertEquals(
                1,
                stats.get("failed").asInt(),
                "任务 9 信息不足应失败"
        );

        assertEquals(
                0,
                stats.get("locked").asInt()
        );

        // 文件已写入
        assertTrue(
                Files.exists(
                        output.resolve("pending.json")
                )
        );

        assertTrue(
                Files.exists(
                        output.resolve("failures.json")
                )
        );

        assertTrue(
                Files.exists(
                        output.resolve(
                                "tasks_snapshot.json"
                        )
                )
        );

        // 终表不应在 propose 阶段写入
        assertFalse(
                Files.exists(
                        output.resolve(
                                "schedule_final.json"
                        )
                )
        );

        List<ScheduleSuggestion> pending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        assertEquals(
                3,
                pending.size()
        );

        List<FailureRecord> failures =
                CliSupport.readFailures(
                        output.resolve("failures.json")
                                .toString()
                );

        assertEquals(
                1,
                failures.size()
        );

        FailureRecord failure =
                failures.get(0);

        assertEquals(
                9,
                failure.getTaskId()
        );

        assertEquals(
                "input_problem",
                failure.getAttribution()
        );

        // 守恒：待确认 3 + 失败 1 = 全部 4，不重不漏
        JsonNode conservation =
                result.get("conservation");

        assertTrue(
                conservation.get("ok").asBoolean(),
                "propose 阶段待确认∪失败应覆盖全部待办"
        );

        assertEquals(
                0,
                conservation.get("missing").size()
        );

        assertEquals(
                0,
                conservation.get("duplicated").size()
        );
    }

    @Test
    public void incrementalOnlyRerunsChangedTask()
            throws Exception {

        Path input = inputDir();

        Path output = outputDir();

        CliTestSupport.writeTasks(
                input,
                TASKS
        );

        CliTestSupport.writeConstraints(input);

        // 第一次：全量 propose
        new ProposeRunner().run(
                proposeOptions(
                        input,
                        output
                )
        );

        List<ScheduleSuggestion> firstPending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        assertEquals(
                3,
                firstPending.size()
        );

        // 只改任务 3 的原文
        CliTestSupport.writeTasks(
                input,
                TASKS[0],
                TASKS[1],
                "3. 周报每周五下班前要交,写周报大概一个小时,别安排太早,周五下午写才有内容可写,这次要多写一倍的篇幅。",
                TASKS[3]
        );

        CliOptions options =
                proposeOptions(
                        input,
                        output
                );

        options.setIncremental(true);

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new ProposeRunner().run(
                                options
                        )
                );

        JsonNode result =
                CliTestSupport.parseJson(stdout);

        JsonNode rerun =
                result.get("stats")
                        .get("rerun_task_ids");

        assertEquals(
                1,
                rerun.size(),
                "只重跑改动过的任务 3"
        );

        assertEquals(
                3,
                rerun.get(0).asInt()
        );

        // 增量轮的守恒同样成立：待确认 3 + 失败 1 覆盖全部 4 条
        JsonNode conservation =
                result.get("conservation");

        assertTrue(
                conservation.get("ok").asBoolean(),
                "增量重跑后待确认∪失败仍应不重不漏"
        );

        // 未改动的任务 1/2 保持原排期不变
        List<ScheduleSuggestion> secondPending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        assertEquals(
                3,
                secondPending.size()
        );

        for (int taskId : new int[]{1, 2}) {

            ScheduleSuggestion before =
                    firstPending.stream()
                            .filter(
                                    s -> s.getTaskId()
                                            == taskId
                            )
                            .findFirst()
                            .orElseThrow();

            ScheduleSuggestion after =
                    secondPending.stream()
                            .filter(
                                    s -> s.getTaskId()
                                            == taskId
                            )
                            .findFirst()
                            .orElseThrow();

            assertEquals(
                    before.getDate(),
                    after.getDate()
            );

            assertEquals(
                    before.getStartTime(),
                    after.getStartTime()
            );

            assertEquals(
                    before.getEndTime(),
                    after.getEndTime()
            );
        }
    }

    @Test
    public void onlyTaskIdsKeepsOthersAndRespectsConfirmed()
            throws Exception {

        Path input = inputDir();

        Path output = outputDir();

        CliTestSupport.writeTasks(
                input,
                TASKS
        );

        CliTestSupport.writeConstraints(input);

        // 全量 propose
        new ProposeRunner().run(
                proposeOptions(
                        input,
                        output
                )
        );

        // 确认任务 1、拒绝任务 2（任务 3 未决定）
        var decisions =
                List.of(
                        new com.dsh.planner.model.Decision(
                                1,
                                "confirmed",
                                "2026-08-24T20:00:00+08:00"
                        ),
                        new com.dsh.planner.model.Decision(
                                2,
                                "rejected",
                                "2026-08-24T20:00:00+08:00"
                        )
                );

        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.DECISIONS_FILE,
                decisions
        );

        CliOptions finalize =
                CliTestSupport.options(
                        input,
                        output,
                        CliOptions.MODE_FINALIZE
                );

        new FinalizeRunner().run(finalize);

        // 确认任务 1 已在终表
        assertTrue(
                Files.exists(
                        output.resolve(
                                "schedule_final.json"
                        )
                )
        );

        // 只重跑任务 2
        CliOptions options =
                proposeOptions(
                        input,
                        output
                );

        options.getOnlyTaskIds().add(2);

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new ProposeRunner().run(
                                options
                        )
                );

        JsonNode result =
                CliTestSupport.parseJson(stdout);

        JsonNode stats =
                result.get("stats");

        assertEquals(
                1,
                stats.get("locked").asInt(),
                "只有已确认的任务 1 成为锁定占用"
        );

        JsonNode rerun =
                stats.get("rerun_task_ids");

        assertEquals(
                1,
                rerun.size()
        );

        assertEquals(
                2,
                rerun.get(0).asInt()
        );

        // 待确认队列：任务 1/2/3 都在（2 是重跑结果，1/3 保留）
        List<ScheduleSuggestion> pending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        assertEquals(
                3,
                pending.size()
        );

        long task2Count =
                pending.stream()
                        .filter(
                                s -> s.getTaskId() == 2
                        )
                        .count();

        assertEquals(
                1,
                task2Count,
                "任务 2 只出现一次，不重不漏"
        );
    }

    @Test
    public void mockModelIncrementalOnlyRerunsModifiedTask()
            throws Exception {

        Path input = inputDir();

        Path output = outputDir();

        CliTestSupport.writeTasks(
                input,
                "1. 周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
                "4. 这周想去一次健身,一个小时,最好安排在工作日午休之后精神好的时候。",
                "9. 抽空学下英语。"
        );

        CliTestSupport.writeConstraints(input);

        // 第一次：全量规则 propose
        new ProposeRunner().run(
                proposeOptions(
                        input,
                        output
                )
        );

        // 确认任务 1 与任务 4（终表锁定）
        var decisions =
                List.of(
                        new com.dsh.planner.model.Decision(
                                1,
                                "confirmed",
                                "2026-08-24T20:00:00+08:00"
                        ),
                        new com.dsh.planner.model.Decision(
                                4,
                                "confirmed",
                                "2026-08-24T20:00:00+08:00"
                        )
                );

        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.DECISIONS_FILE,
                decisions
        );

        new FinalizeRunner().run(
                CliTestSupport.options(
                        input,
                        output,
                        CliOptions.MODE_FINALIZE
                )
        );

        // 只修改任务 4：1 小时 → 2 小时
        CliTestSupport.writeTasks(
                input,
                "1. 周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
                "4. 这周想去一次健身,两个小时,最好安排在工作日午休之后精神好的时候。",
                "9. 抽空学下英语。"
        );

        CliOptions options =
                proposeOptions(
                        input,
                        output
                );

        options.setIncremental(true);

        options.setModel("mock");

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new ProposeRunner().run(
                                options
                        )
                );

        JsonNode result =
                CliTestSupport.parseJson(stdout);

        JsonNode stats =
                result.get("stats");

        // 只重跑任务 4
        JsonNode rerun =
                stats.get("rerun_task_ids");

        assertEquals(
                1,
                rerun.size(),
                "只应识别任务 4 为改动"
        );

        assertEquals(
                4,
                rerun.get(0).asInt()
        );

        // 真实模型调用：只有任务 4 一次（suggest 直接合法，无 fix 轮）
        assertEquals(
                1,
                stats.get("llm_total_calls").asInt()
        );

        assertEquals(
                1,
                stats.get("llm_calls_by_task")
                        .get("4")
                        .asInt()
        );

        assertEquals(
                0,
                stats.get("llm_calls_by_task")
                        .get("1")
                        .asInt(),
                "任务 1 不得重新调用模型"
        );

        assertEquals(
                0,
                stats.get("llm_calls_by_task")
                        .get("9")
                        .asInt(),
                "任务 9 不得重新调用模型"
        );

        // 任务 4 找到新槽位（2 小时）：锁定只有任务 1（周三），
        // 周一午后空闲 → 14:00-16:00
        List<ScheduleSuggestion> pending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        ScheduleSuggestion taskFour =
                pending.stream()
                        .filter(
                                s -> s.getTaskId() == 4
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                "2026-08-24",
                taskFour.getDate()
        );

        assertEquals(
                "14:00",
                taskFour.getStartTime()
        );

        assertEquals(
                "16:00",
                taskFour.getEndTime()
        );

        // 任务 1 保持原排期不变
        ScheduleSuggestion taskOne =
                pending.stream()
                        .filter(
                                s -> s.getTaskId() == 1
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                "2026-08-26",
                taskOne.getDate()
        );

        assertEquals(
                "15:00",
                taskOne.getStartTime()
        );

        assertEquals(
                "16:30",
                taskOne.getEndTime()
        );

        // 守恒不重不漏
        assertTrue(
                result.get("conservation")
                        .get("ok")
                        .asBoolean()
        );
    }

    @Test
    public void ruleGeneratorParsesDurationFromText()
            throws Exception {

        Path input = inputDir();

        Path output = outputDir();

        // 任务 4 只改时长：一个小时 → 两个小时
        CliTestSupport.writeTasks(
                input,
                "1. 周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
                "4. 这周想去一次健身,两个小时,最好安排在工作日午休之后精神好的时候。"
        );

        CliTestSupport.writeConstraints(input);

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new ProposeRunner().run(
                                proposeOptions(
                                        input,
                                        output
                                )
                        )
                );

        JsonNode result =
                CliTestSupport.parseJson(stdout);

        List<ScheduleSuggestion> pending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        ScheduleSuggestion taskFour =
                pending.stream()
                        .filter(
                                s -> s.getTaskId() == 4
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                "14:00",
                taskFour.getStartTime(),
                "任务 4 应解析出 2 小时时长（初始 13:30 校验失败后重排到 14:00）"
        );

        assertEquals(
                "16:00",
                taskFour.getEndTime(),
                "任务 4 新时长必须是 2 小时（14:00-16:00）"
        );

        assertEquals(
                2,
                result.get("stats").get("pending").asInt(),
                "任务 1 与任务 4 都应通过校验进入待确认"
        );
    }
}
