package com.dsh.planner.cli;

import com.dsh.planner.model.Decision;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * commit 模式（模型建议提交 + 守恒）测试。
 */
public class CommitRunnerTest {

    @TempDir
    Path tempDir;

    private Path input;

    private Path output;

    @BeforeEach
    public void setup() throws Exception {

        input = tempDir.resolve("in");

        output = tempDir.resolve("out");

        Files.createDirectories(input);

        Files.createDirectories(output);

        CliTestSupport.writeTasks(
                input,
                "1. 周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
                "2. 给客户的报价单必须周二中午之前发出去,做完大概要两个小时,我想一口气做完不被打断。",
                "9. 抽空学下英语。"
        );

        CliTestSupport.writeConstraints(input);
    }

    private ScheduleSuggestion suggestion(
            int taskId,
            String date,
            String start,
            String end,
            String priority) {

        ScheduleSuggestion suggestion =
                new ScheduleSuggestion();

        suggestion.setTaskId(taskId);

        suggestion.setDate(date);

        suggestion.setStartTime(start);

        suggestion.setEndTime(end);

        suggestion.setPriority(priority);

        suggestion.setReason(
                "根据任务原文安排的时段，理由充分完整。"
        );

        return suggestion;
    }

    private JsonNode runCommit(
            List<ScheduleSuggestion> suggestions,
            List<Decision> decisions)
            throws Exception {

        Path suggestionsFile =
                output.resolve("suggestions.json");

        CliSupport.writeJsonFile(
                output.toString(),
                "suggestions.json",
                suggestions
        );

        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.DECISIONS_FILE,
                decisions == null
                        ? List.of()
                        : decisions
        );

        CliOptions options =
                CliTestSupport.options(
                        input,
                        output,
                        CliOptions.MODE_COMMIT
                );

        options.setSuggestionsFile(
                suggestionsFile.toString()
        );

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new CommitRunner().run(
                                options
                        )
                );

        return CliTestSupport.parseJson(stdout);
    }

    @Test
    public void confirmedOnlyWrittenAndRejectedKeptOut()
            throws Exception {

        JsonNode result =
                runCommit(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "高"
                                ),
                                suggestion(
                                        2,
                                        "2026-08-25",
                                        "09:00",
                                        "11:00",
                                        "高"
                                )
                        ),
                        List.of(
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

        assertEquals(
                "commit",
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
                1,
                result.get("stats")
                        .get("failed")
                        .asInt(),
                "任务 9 缺少建议 → 归因 model_error"
        );

        assertTrue(
                result.get("conservation")
                        .get("ok")
                        .asBoolean()
        );

        // 终表只有任务 1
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

        assertEquals(
                1,
                schedule.get(0).getTaskId()
        );

        // 拒绝决定保留在 decisions.json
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
    }

    @Test
    public void missingSuggestionBecomesModelErrorFailure()
            throws Exception {

        // 只给任务 1 的建议，任务 2 缺失
        JsonNode result =
                runCommit(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "高"
                                )
                        ),
                        List.of(
                                new Decision(
                                        1,
                                        Decision.CONFIRMED,
                                        null
                                )
                        )
                );

        assertEquals(
                2,
                result.get("stats")
                        .get("failed")
                        .asInt(),
                "任务 2 与任务 9 都缺少建议"
        );

        List<FailureRecord> failures =
                CliSupport.readFailures(
                        output.resolve("failures.json")
                                .toString()
                );

        assertEquals(
                2,
                failures.size()
        );

        FailureRecord failure =
                failures.get(0);

        assertEquals(
                2,
                failure.getTaskId()
        );

        assertEquals(
                "model_error",
                failure.getAttribution()
        );

        assertEquals(
                0,
                failure.getAttempts()
        );

        // 守恒仍通过：任务 2 由 failures 覆盖
        assertTrue(
                result.get("conservation")
                        .get("ok")
                        .asBoolean()
        );
    }

    @Test
    public void invalidSuggestionGoesToFailuresNotFinal()
            throws Exception {

        // 任务 2 安排在晚上：格式合法但不在可用时段
        JsonNode result =
                runCommit(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "高"
                                ),
                                suggestion(
                                        2,
                                        "2026-08-25",
                                        "22:00",
                                        "23:00",
                                        "高"
                                )
                        ),
                        List.of(
                                new Decision(
                                        1,
                                        Decision.CONFIRMED,
                                        null
                                ),
                                new Decision(
                                        2,
                                        Decision.CONFIRMED,
                                        null
                                )
                        )
                );

        assertEquals(
                1,
                result.get("stats")
                        .get("confirmed")
                        .asInt()
        );

        assertEquals(
                2,
                result.get("stats")
                        .get("failed")
                        .asInt(),
                "任务 2 校验失败 + 任务 9 缺少建议"
        );

        List<FailureRecord> failures =
                CliSupport.readFailures(
                        output.resolve("failures.json")
                                .toString()
                );

        assertEquals(
                2,
                failures.get(0).getTaskId()
        );

        assertEquals(
                "rule_too_strict",
                failures.get(0).getAttribution()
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
                schedule.size()
        );

        assertEquals(
                1,
                schedule.get(0).getTaskId()
        );
    }

    @Test
    public void overlapBetweenConfirmedBecomesFailures()
            throws Exception {

        // 两条 confirmed 时间重叠（任务 9 无固定星期约束，可放周三）
        JsonNode result =
                runCommit(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "高"
                                ),
                                suggestion(
                                        9,
                                        "2026-08-26",
                                        "16:00",
                                        "17:00",
                                        "中"
                                )
                        ),
                        List.of(
                                new Decision(
                                        1,
                                        Decision.CONFIRMED,
                                        null
                                ),
                                new Decision(
                                        9,
                                        Decision.CONFIRMED,
                                        null
                                )
                        )
                );

        JsonNode stats =
                result.get("stats");

        assertEquals(
                0,
                stats.get("confirmed").asInt(),
                "重叠的两条都不能进入终表"
        );

        assertEquals(
                3,
                stats.get("failed").asInt(),
                "重叠的 1/9 两条 + 缺少建议的任务 2"
        );

        List<FailureRecord> failures =
                CliSupport.readFailures(
                        output.resolve("failures.json")
                                .toString()
                );

        for (FailureRecord failure : failures) {

            if (failure.getTaskId() == 1 ||
                    failure.getTaskId() == 9) {

                assertEquals(
                        "rule_too_strict",
                        failure.getAttribution(),
                        "任务 " + failure.getTaskId()
                                + " 因重叠归因 rule_too_strict"
                );

            } else if (failure.getTaskId() == 2) {

                assertEquals(
                        "model_error",
                        failure.getAttribution(),
                        "任务 2 因缺少建议归因 model_error"
                );
            }
        }

        // 守恒：任务 1、9 都在 failures 里，任务 2 因缺失建议也覆盖
        assertTrue(
                result.get("conservation")
                        .get("ok")
                        .asBoolean()
        );
    }

    @Test
    public void undecidedNotWrittenToFinal()
            throws Exception {

        // 任务 2 通过校验但没有决定
        JsonNode result =
                runCommit(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "高"
                                ),
                                suggestion(
                                        2,
                                        "2026-08-25",
                                        "09:00",
                                        "11:00",
                                        "高"
                                )
                        ),
                        List.of(
                                new Decision(
                                        1,
                                        Decision.CONFIRMED,
                                        null
                                )
                        )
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
                        .get("undecided")
                        .asInt()
        );

        assertTrue(
                result.get("conservation")
                        .get("ok")
                        .asBoolean()
        );
    }
}
