package com.dsh.planner.cli;

import com.dsh.planner.model.ScheduleSuggestion;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * validate 模式（模型建议校验 + 错误回灌）测试。
 */
public class ValidateRunnerTest {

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
                "9. 抽空学下英语。",
                "11. 项目方案周三必须交,但是素材周四才能拿到,拿到素材之后还得花三个小时整理进方案。"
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

    private JsonNode runValidate(
            List<ScheduleSuggestion> suggestions)
            throws Exception {

        Path suggestionsFile =
                output.resolve("suggestions.json");

        CliSupport.writeJsonFile(
                output.toString(),
                "suggestions.json",
                suggestions
        );

        CliOptions options =
                CliTestSupport.options(
                        input,
                        output,
                        CliOptions.MODE_VALIDATE
                );

        options.setSuggestionsFile(
                suggestionsFile.toString()
        );

        String stdout =
                CliTestSupport.captureStdout(
                        () -> new ValidateRunner().run(
                                options
                        )
                );

        return CliTestSupport.parseJson(stdout);
    }

    @Test
    public void validSuggestionPasses() throws Exception {

        JsonNode result =
                runValidate(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "高"
                                )
                        )
                );

        assertEquals(
                "validate",
                result.get("phase").asText()
        );

        assertTrue(
                result.get("ok").asBoolean()
        );

        assertEquals(
                0,
                result.get("errors").size()
        );

        assertEquals(
                0,
                result.get("global_errors").size()
        );
    }

    @Test
    public void schemaViolationIsModelError()
            throws Exception {

        JsonNode result =
                runValidate(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "紧急"
                                )
                        )
                );

        assertFalse(
                result.get("ok").asBoolean()
        );

        JsonNode errors =
                result.get("errors");

        assertEquals(
                1,
                errors.size()
        );

        JsonNode error =
                errors.get(0);

        assertEquals(
                1,
                error.get("task_id").asInt()
        );

        assertEquals(
                "model_error",
                error.get("attribution").asText()
        );

        assertTrue(
                error.get("messages").size() >= 1
        );

        assertEquals(
                "周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
                error.get("evidence").asText(),
                "校验失败的 evidence 必须对应任务原文"
        );
    }

    @Test
    public void insufficientInfoIsInputProblem()
            throws Exception {

        ScheduleSuggestion incomplete =
                new ScheduleSuggestion();

        incomplete.setTaskId(9);

        incomplete.setPriority("中");

        incomplete.setReason(
                "无法从任务描述中识别出可靠的排期信息。"
        );

        JsonNode result =
                runValidate(
                        List.of(incomplete)
                );

        assertFalse(
                result.get("ok").asBoolean()
        );

        JsonNode error =
                result.get("errors").get(0);

        assertEquals(
                9,
                error.get("task_id").asInt()
        );

        assertEquals(
                "input_problem",
                error.get("attribution").asText()
        );

        assertEquals(
                "抽空学下英语。",
                error.get("evidence").asText(),
                "信息不足的 evidence 同样对应任务原文"
        );
    }

    @Test
    public void outsideAvailableHoursIsRuleTooStrict()
            throws Exception {

        JsonNode result =
                runValidate(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "23:00",
                                        "23:30",
                                        "高"
                                )
                        )
                );

        assertFalse(
                result.get("ok").asBoolean()
        );

        JsonNode error =
                result.get("errors").get(0);

        assertEquals(
                "rule_too_strict",
                error.get("attribution").asText(),
                "格式合法但落不进可用时段/规则 → rule_too_strict"
        );
    }

    @Test
    public void impossibleConstraintIsInputProblem()
            throws Exception {

        JsonNode result =
                runValidate(
                        List.of(
                                suggestion(
                                        11,
                                        "2026-08-26",
                                        "15:00",
                                        "18:00",
                                        "高"
                                )
                        )
                );

        assertFalse(
                result.get("ok").asBoolean()
        );

        JsonNode error =
                result.get("errors").get(0);

        assertEquals(
                11,
                error.get("task_id").asInt()
        );

        assertEquals(
                "input_problem",
                error.get("attribution").asText()
        );

        // 错误信息对模型可操作（说明矛盾在哪）
        boolean messageExplainsConflict =
                error.get("messages").toString()
                        .contains("矛盾");

        assertTrue(
                messageExplainsConflict
        );
    }

    @Test
    public void overlapReportedAsGlobalError()
            throws Exception {

        JsonNode result =
                runValidate(
                        List.of(
                                suggestion(
                                        1,
                                        "2026-08-26",
                                        "15:00",
                                        "16:30",
                                        "高"
                                ),
                                suggestion(
                                        11,
                                        "2026-08-26",
                                        "16:00",
                                        "17:00",
                                        "高"
                                )
                        )
                );

        assertFalse(
                result.get("ok").asBoolean()
        );

        boolean hasOverlap =
                result.get("global_errors")
                        .toString()
                        .contains("重叠");

        assertTrue(
                hasOverlap,
                "两条建议时间重叠应出现在全局错误"
        );
    }
}
