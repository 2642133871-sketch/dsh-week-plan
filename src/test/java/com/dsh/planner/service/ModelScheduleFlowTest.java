package com.dsh.planner.service;

import com.dsh.planner.TestFixtures;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模型建议流程（ModelScheduleFlow）测试：
 *
 * 1. 假模型第 1 轮产出非法建议 → 引擎校验失败 →
 *    打 retry 日志并回灌 → 第 2 轮修正后通过；
 * 2. 增量运行只对重跑任务调用模型（验收核心场景）。
 */
public class ModelScheduleFlowTest {

    private static final String BAD_JSON =
            "{\"suggestions\":[{"
                    + "\"task_id\":1,"
                    + "\"date\":\"2026-08-26\","
                    + "\"start_time\":\"15:00\","
                    + "\"end_time\":\"16:30\","
                    + "\"priority\":\"紧急\","
                    + "\"reason\":\"周三下午电话会安排，最好三点开始\""
                    + "}]}";

    private static final String GOOD_JSON =
            "{\"suggestions\":[{"
                    + "\"task_id\":1,"
                    + "\"date\":\"2026-08-26\","
                    + "\"start_time\":\"15:00\","
                    + "\"end_time\":\"16:30\","
                    + "\"priority\":\"高\","
                    + "\"reason\":\"周三下午电话会，安排在下午三点开始\""
                    + "}]}";

    @Test
    void failedRoundLogsRetryAndFeedsErrorsBack()
            throws Exception {

        int[] calls = {0};

        DeepSeekModelService model =
                new DeepSeekModelService(
                        (systemPrompt, userPrompt) ->
                                calls[0]++ == 0
                                        ? BAD_JSON
                                        : GOOD_JSON
                );

        List<Task> tasks =
                List.of(
                        new Task(
                                1,
                                "周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。"
                        )
                );

        ModelScheduleFlow.Result result =
                new ModelScheduleFlow(model).run(
                        tasks,
                        TestFixtures.buildConstraints()
                );

        // 第 1 轮失败 + 第 2 轮修正通过 = 2 次模型调用
        assertEquals(
                2,
                result.getApiCalls()
        );

        List<ScheduleSuggestion> accepted =
                result.getAccepted();

        assertEquals(
                1,
                accepted.size(),
                "修正后的建议应被接受"
        );

        assertEquals(
                1,
                accepted.get(0).getTaskId()
        );

        List<FailureRecord> failures =
                result.getFailures();

        assertEquals(
                0,
                failures.size()
        );

        // 验收埋点：校验失败触发回灌重试时必须有 retry 日志节点
        boolean hasRetryLog =
                result.getRunLog().stream()
                        .anyMatch(
                                entry ->
                                        "retry".equals(
                                                entry.get("point")
                                        )
                                                &&
                                                String.valueOf(
                                                        entry.get("message")
                                                ).contains(
                                                        "回灌模型重试"
                                                )
                        );

        assertTrue(
                hasRetryLog,
                "run_log 应包含校验失败回灌重试节点："
                        + result.getRunLog()
        );

        // 校验节点记录错误数（第 1 轮 1 条错误）
        boolean validateRoundOne =
                result.getRunLog().stream()
                        .anyMatch(
                                entry ->
                                        "validate".equals(
                                                entry.get("point")
                                        )
                                                &&
                                                String.valueOf(
                                                        entry.get("message")
                                                ).contains(
                                                        "round=1 errors=1"
                                                )
                        );

        assertTrue(
                validateRoundOne,
                "validate 节点应记录第 1 轮 1 条错误："
                        + result.getRunLog()
        );

        // 每轮都有 model 信息节点
        long modelRounds =
                result.getRunLog().stream()
                        .filter(
                                entry ->
                                        "model".equals(
                                                entry.get("point")
                                        )
                        )
                        .count();

        assertEquals(
                2,
                modelRounds
        );

        // 2 次真实调用都有 [LLM CALL] 日志，归属 task 1
        long llmCallsForTaskOne =
                result.getRunLog().stream()
                        .filter(
                                entry ->
                                        "llm_call".equals(
                                                entry.get("point")
                                        )
                                        &&
                                        Integer.valueOf(1).equals(
                                                entry.get("task_id")
                                        )
                        )
                        .count();

        assertEquals(
                2,
                llmCallsForTaskOne
        );
    }

    @Test
    void runIncrementalOnlyCallsModelForRerunTask()
            throws Exception {

        int[] calls = {0};

        DeepSeekModelService model =
                new DeepSeekModelService(
                        (systemPrompt, userPrompt) -> {
                            calls[0]++;
                            return "{\"suggestions\":[{"
                                    + "\"task_id\":4,"
                                    + "\"date\":\"2026-08-24\","
                                    + "\"start_time\":\"14:00\","
                                    + "\"end_time\":\"15:00\","
                                    + "\"priority\":\"中\","
                                    + "\"reason\":\"修改后的健身安排，工作日午后一小时\""
                                    + "}]}";
                        }
                );

        List<Task> tasks =
                List.of(
                        new Task(1, "周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。"),
                        new Task(2, "给客户的报价单必须周二中午之前发出去,做完大概要两个小时。"),
                        new Task(4, "这周想去一次健身，2小时，最好安排在工作日午休之后精神好的时候。")
                );

        // 已确认的锁定安排：任务 1 周三、任务 2 周二（不得被重新规划）
        ScheduleSuggestion lockedOne =
                TestFixtures.createSuggestion(
                        1,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "周三下午电话会，三点开始"
                );

        ScheduleSuggestion lockedTwo =
                TestFixtures.createSuggestion(
                        2,
                        "2026-08-25",
                        "09:00",
                        "11:00",
                        "高",
                        "周二上午发报价单，两小时"
                );

        ByteArrayOutputStream buffer =
                new ByteArrayOutputStream();

        PrintStream capture =
                new PrintStream(
                        buffer,
                        true,
                        StandardCharsets.UTF_8
                );

        EngineLog.sink(capture);

        ModelScheduleFlow.Result result;

        try {

            result =
                    new ModelScheduleFlow(model).runIncremental(
                            tasks,
                            TestFixtures.buildConstraints(),
                            List.of(lockedOne, lockedTwo),
                            Set.of(4)
                    );

        } finally {

            EngineLog.sink(null);
        }

        // 只重跑任务 4：真实模型调用只有 1 次
        assertEquals(
                1,
                calls[0],
                "其他任务不得重新调用模型"
        );

        assertEquals(
                1,
                result.getApiCalls()
        );

        assertEquals(
                Map.of(4, 1),
                model.getCallsByTask()
        );

        // 结果只含任务 4
        List<ScheduleSuggestion> accepted =
                result.getAccepted();

        assertEquals(
                1,
                accepted.size()
        );

        assertEquals(
                4,
                accepted.get(0).getTaskId()
        );

        assertEquals(
                0,
                result.getFailures().size()
        );

        // run_log 里的 [LLM CALL] 全部归属任务 4，没有任何任务 1/2 的调用
        List<Map<String, Object>> llmCalls =
                result.getRunLog().stream()
                        .filter(
                                entry ->
                                        "llm_call".equals(
                                                entry.get("point")
                                        )
                        )
                        .toList();

        assertEquals(
                1,
                llmCalls.size()
        );

        assertEquals(
                4,
                llmCalls.get(0).get("task_id")
        );

        boolean callsForOthers =
                llmCalls.stream()
                        .anyMatch(
                                entry ->
                                        !Integer.valueOf(4).equals(
                                                entry.get("task_id")
                                        )
                        );

        assertFalse(
                callsForOthers,
                "不得出现其他任务的模型调用日志"
        );

        // 控制台：只有 [VALIDATE] task_id=4，没有 task_id=1/2
        String console =
                buffer.toString(
                        StandardCharsets.UTF_8
                );

        assertTrue(
                console.contains("[VALIDATE] task_id=4"),
                "实际日志：" + console
        );

        assertFalse(
                console.contains("[VALIDATE] task_id=1"),
                "未修改任务不得重新校验："
                        + console
        );

        assertFalse(
                console.contains("[VALIDATE] task_id=2"),
                "未修改任务不得重新校验："
                        + console
        );

        assertTrue(
                console.contains(
                        "[LLM CALL] task_id=4 | phase=suggest | call_no=1"
                ),
                "实际日志：" + console
        );
    }
}
