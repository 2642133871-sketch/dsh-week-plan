package com.dsh.planner.cli;

import com.dsh.planner.model.Decision;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;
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
 * finalize 模式（仅确认写入终表）测试。
 */
public class FinalizeRunnerTest {

    @TempDir
    Path tempDir;

    private ScheduleSuggestion suggestion1() {

        return suggestion(
                1,
                "2026-08-26",
                "15:00",
                "16:30"
        );
    }

    private ScheduleSuggestion suggestion2() {

        return suggestion(
                2,
                "2026-08-25",
                "09:00",
                "11:00"
        );
    }

    private ScheduleSuggestion suggestion(
            int taskId,
            String date,
            String start,
            String end) {

        ScheduleSuggestion suggestion =
                new ScheduleSuggestion();

        suggestion.setTaskId(taskId);

        suggestion.setDate(date);

        suggestion.setStartTime(start);

        suggestion.setEndTime(end);

        suggestion.setPriority("高");

        suggestion.setReason(
                "根据任务描述生成初始排期，理由充分完整。"
        );

        return suggestion;
    }

    private Path setup(
            boolean withUndecided) throws Exception {

        Path input = tempDir.resolve("in");

        Path output = tempDir.resolve("out");

        Files.createDirectories(input);

        Files.createDirectories(output);

        CliTestSupport.writeTasks(
                input,
                "1. 周三下午要跟供应商开个电话会。",
                "2. 给客户的报价单必须周二中午之前发出去。"
        );

        CliTestSupport.writeConstraints(input);

        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.PENDING_FILE,
                List.of(
                        suggestion1(),
                        suggestion2()
                )
        );

        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.DECISIONS_FILE,
                withUndecided
                        ? List.of(
                        new Decision(
                                1,
                                Decision.CONFIRMED,
                                "2026-08-24T20:00:00+08:00"
                        )
                )
                        : List.of(
                        new Decision(
                                1,
                                Decision.CONFIRMED,
                                "2026-08-24T20:00:00+08:00"
                        ),
                        new Decision(
                                2,
                                Decision.REJECTED,
                                "2026-08-24T20:05:00+08:00"
                        )
                )
        );

        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.FAILURES_FILE,
                List.<FailureRecord>of()
        );

        return output;
    }

    @Test
    public void onlyConfirmedWrittenToFinalTable()
            throws Exception {

        Path output = setup(false);

        CliOptions options =
                CliTestSupport.options(
                        tempDir.resolve("in"),
                        output,
                        CliOptions.MODE_FINALIZE
                );

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new FinalizeRunner().run(
                                options
                        )
                );

        // 终表只有 confirmed
        List<ScheduleFinalRecord> schedule =
                CliSupport.readFinalRecords(
                        output.resolve(
                                        CliSupport.SCHEDULE_FINAL_FILE
                                )
                                .toString()
                );

        assertEquals(
                1,
                schedule.size()
        );

        ScheduleFinalRecord record =
                schedule.get(0);

        assertEquals(
                1,
                record.getTaskId()
        );

        assertEquals(
                "confirmed",
                record.getStatus()
        );

        assertEquals(
                "2026-08-24T20:00:00+08:00",
                record.getDecidedAt()
        );

        // 决定归一化：两条都在 decisions.json
        List<Decision> decisions =
                CliSupport.readDecisions(
                        output.resolve(
                                        CliSupport.DECISIONS_FILE
                                )
                                .toString()
                );

        assertEquals(
                2,
                decisions.size()
        );

        assertTrue(
                decisions.stream().anyMatch(
                        Decision::isConfirmed
                )
        );

        assertTrue(
                decisions.stream().anyMatch(
                        Decision::isRejected
                )
        );

        // stdout JSON 校验
        JsonNode result =
                CliTestSupport.parseJson(stdout);

        assertEquals(
                "finalize",
                result.get("phase").asText()
        );

        assertEquals(
                1,
                result.get("stats")
                        .get("confirmed")
                        .asInt()
        );

        assertEquals(
                1,
                result.get("stats")
                        .get("rejected")
                        .asInt()
        );

        assertEquals(
                0,
                result.get("stats")
                        .get("undecided")
                        .asInt()
        );

        assertTrue(
                result.get("conservation")
                        .get("ok")
                        .asBoolean()
        );

        // 文件级完整性：拒绝条目按设计只进 decisions.json，
        // 因此成功(1) ∪ 失败(0) 可放宽缺失 = 拒绝集合；互斥成立。
        assertTrue(
                result.get("file_integrity")
                        .get("ok")
                        .asBoolean()
        );

        assertEquals(
                0,
                result.get("file_integrity")
                        .get("in_both")
                        .size()
        );
    }

    @Test
    public void failedTaskNeverEntersFinalTableAndFilesStayExclusive()
            throws Exception {

        Path input = tempDir.resolve("in12");

        Path output = tempDir.resolve("out12");

        Files.createDirectories(input);

        Files.createDirectories(output);

        CliTestSupport.writeTasks(
                input,
                "1. 周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
                "12. 周日上午安排三个小时做大扫除,就周日,其他时间没空。"
        );

        CliTestSupport.writeConstraints(input);

        // 全量 propose（规则引擎）：任务 12 周日无可用时间 → 3 次重试失败
        String proposeStdout =
                CliTestSupport.captureStdout(
                        () -> new ProposeRunner().run(
                                CliTestSupport.options(
                                        input,
                                        output,
                                        CliOptions.MODE_PROPOSE
                                )
                        )
                );

        JsonNode propose =
                CliTestSupport.parseJson(proposeStdout);

        assertEquals(
                1,
                propose.get("stats").get("pending").asInt(),
                "只有任务 1 进入待确认队列"
        );

        JsonNode failure12 =
                propose.get("failures").get(0);

        assertEquals(12, failure12.get("task_id").asInt());
        assertEquals("rule_too_strict", failure12.get("attribution").asText());
        assertEquals(3, failure12.get("attempts").asInt());
        assertTrue(
                failure12.get("last_error")
                        .asText()
                        .contains("固定周日"),
                "last_error 应说明固定周日约束："
                        + failure12.get("last_error").asText()
        );
        assertTrue(
                failure12.get("last_error")
                        .asText()
                        .contains("180 分钟"),
                "last_error 应说明连续 3 小时要求："
                        + failure12.get("last_error").asText()
        );
        assertTrue(
                failure12.get("evidence")
                        .asText()
                        .contains("周日")
        );

        // 只确认任务 1 → finalize
        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.DECISIONS_FILE,
                List.of(
                        new Decision(
                                1,
                                Decision.CONFIRMED,
                                "2026-08-24T20:00:00+08:00"
                        )
                )
        );

        String finalizeStdout =
                CliTestSupport.captureStdout(
                        () -> new FinalizeRunner().run(
                                CliTestSupport.options(
                                        input,
                                        output,
                                        CliOptions.MODE_FINALIZE
                                )
                        )
                );

        JsonNode finalized =
                CliTestSupport.parseJson(finalizeStdout);

        // 终表不含任务 12
        List<ScheduleFinalRecord> schedule =
                CliSupport.readFinalRecords(
                        output.resolve(
                                        CliSupport.SCHEDULE_FINAL_FILE
                                )
                                .toString()
                );

        assertEquals(
                1,
                schedule.size(),
                "schedule_final.json 不得包含失败任务"
        );

        assertEquals(
                1,
                schedule.get(0).getTaskId()
        );

        // failures.json 必须含任务 12
        List<FailureRecord> failures =
                CliSupport.readFailures(
                        output.resolve(
                                        CliSupport.FAILURES_FILE
                                )
                                .toString()
                );

        assertEquals(
                1,
                failures.size()
        );

        assertEquals(
                12,
                failures.get(0).getTaskId()
        );

        // 文件完整性：success ∪ failures 互斥且恰好覆盖全部待办
        JsonNode integrity =
                finalized.get("file_integrity");

        assertTrue(
                integrity.get("ok").asBoolean()
        );

        assertEquals(
                1,
                integrity.get("success_count").asInt()
        );

        assertEquals(
                1,
                integrity.get("failure_count").asInt()
        );

        assertEquals(
                0,
                integrity.get("in_both").size()
        );

        assertEquals(
                0,
                integrity.get("missing").size()
        );
    }

    @Test
    public void undecidedStaysOutOfFinalTable()
            throws Exception {

        Path output = setup(true);

        CliOptions options =
                CliTestSupport.options(
                        tempDir.resolve("in"),
                        output,
                        CliOptions.MODE_FINALIZE
                );

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new FinalizeRunner().run(
                                options
                        )
                );

        List<ScheduleFinalRecord> schedule =
                CliSupport.readFinalRecords(
                        output.resolve(
                                        CliSupport.SCHEDULE_FINAL_FILE
                                )
                                .toString()
                );

        assertEquals(
                1,
                schedule.size(),
                "未决定的任务 2 不得进入终表"
        );

        JsonNode result =
                CliTestSupport.parseJson(stdout);

        assertEquals(
                1,
                result.get("stats")
                        .get("undecided")
                        .asInt()
        );

        // 守恒：确认 1 + 未决 1 = 全部 2
        assertTrue(
                result.get("conservation")
                        .get("ok")
                        .asBoolean()
        );

        // pending.json 保持不变（未决条目仍在待确认队列）
        List<ScheduleSuggestion> pending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        assertEquals(
                2,
                pending.size()
        );
    }

    @Test
    public void rejectedDecisionNotInFinalAndInDecisions()
            throws Exception {

        Path output = setup(false);

        CliOptions options =
                CliTestSupport.options(
                        tempDir.resolve("in"),
                        output,
                        CliOptions.MODE_FINALIZE
                );

        new FinalizeRunner().run(options);

        List<ScheduleFinalRecord> schedule =
                CliSupport.readFinalRecords(
                        output.resolve(
                                        CliSupport.SCHEDULE_FINAL_FILE
                                )
                                .toString()
                );

        boolean containsRejected =
                schedule.stream()
                        .anyMatch(
                                record ->
                                        ScheduleFinalRecord
                                                .STATUS_REJECTED
                                                .equals(
                                                        record
                                                                .getStatus()
                                                )
                        );

        assertFalse(
                containsRejected,
                "终表不得包含 rejected 条目"
        );

        assertEquals(
                1,
                schedule.size()
        );

        assertEquals(
                1,
                schedule.get(0).getTaskId()
        );
    }
}
