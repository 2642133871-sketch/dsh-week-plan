package com.dsh.planner.service;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DeepSeek 模型服务的解析、调用打点与调用统计测试
 * （注入假 ModelCaller，不联网）。
 */
public class DeepSeekModelServiceTest {

    private Task taskOne() {
        return new Task(1, "周三下午跟供应商开电话会，最好三点开始");
    }

    private Constraints constraints() {

        Constraints constraints = new Constraints();

        Constraints.Week week = new Constraints.Week();
        week.setStart("2026-08-24");
        week.setEnd("2026-08-30");

        constraints.setWeek(week);
        constraints.setDaily_work_limit_hours(8.0);

        return constraints;
    }

    private String oneSuggestionJson() {

        return "{\"suggestions\":["
                + "{\"task_id\":1,\"date\":\"2026-08-26\",\"start_time\":\"15:00\","
                + "\"end_time\":\"16:30\",\"priority\":\"高\","
                + "\"reason\":\"周三下午供应商电话会，三点开始，一个半小时。\"}"
                + "]}";
    }

    @Test
    void generateOneParsesSuggestionAndLogsRealCall()
            throws Exception {

        DeepSeekModelService service = new DeepSeekModelService(
                (system, user) -> oneSuggestionJson()
        );

        List<ScheduleSuggestion> suggestions =
                service.generateOne(
                        taskOne(),
                        constraints(),
                        List.of()
                );

        assertEquals(1, suggestions.size());
        assertEquals(1, suggestions.get(0).getTaskId());
        assertEquals("2026-08-26", suggestions.get(0).getDate());

        // 真实调用入口统计：1 次调用，归属 task 1
        assertEquals(1, service.getTotalCalls());
        assertEquals(
                Map.of(1, 1),
                service.getCallsByTask()
        );

        Map<String, Object> entry =
                service.getCallLog().get(0);

        assertEquals("llm_call", entry.get("point"));
        assertEquals(1, entry.get("task_id"));
        assertEquals("suggest", entry.get("phase"));
        assertEquals(1, entry.get("call_no"));
        assertEquals(false, entry.get("incremental"), "非增量运行的调用 incremental 应为 false");
        assertNotNull(entry.get("timestamp"), "每次调用必须记录真实时间戳");

        String message =
                (String) entry.get("message");

        assertTrue(
                message.startsWith(
                        "[LLM CALL] task_id=1 | phase=suggest | call_no=1"
                ),
                message
        );

        assertTrue(
                message.contains("| incremental=false"),
                message
        );

        assertTrue(
                message.contains("| ts="),
                message
        );
    }

    @Test
    void incrementalRunMarksCallsAndAccumulatesCumulative()
            throws Exception {

        int before =
                DeepSeekModelService.getCumulativeCalls();

        // 增量运行：标记后，对重跑任务的调用带 incremental=true
        DeepSeekModelService service =
                new DeepSeekModelService(
                        (system, user) -> oneSuggestionJson()
                );

        service.markIncrementalRun(
                true,
                Set.of(4)
        );

        service.generateOne(
                new Task(
                        4,
                        "这周想去一次健身，两个小时，最好安排在工作日午休之后。"
                ),
                constraints(),
                List.of()
        );

        assertEquals(
                1,
                service.getTotalCalls(),
                "本次请求调用 = 1"
        );

        assertEquals(
                before + 1,
                DeepSeekModelService.getCumulativeCalls(),
                "全局累计调用 +1（跨实例累计）"
        );

        Map<String, Object> entry =
                service.getCallLog().get(0);

        assertEquals(
                true,
                entry.get("incremental"),
                "增量重跑任务 4 的调用必须标记 incremental=true"
        );

        // 非增量运行：incremental=false，累计继续 +1
        DeepSeekModelService full =
                new DeepSeekModelService(
                        (system, user) -> oneSuggestionJson()
                );

        full.generateOne(
                taskOne(),
                constraints(),
                List.of()
        );

        assertEquals(
                false,
                full.getCallLog().get(0).get("incremental")
        );

        assertEquals(
                before + 2,
                DeepSeekModelService.getCumulativeCalls()
        );
    }

    @Test
    void generateOneToleratesCodeFence() throws Exception {

        DeepSeekModelService service = new DeepSeekModelService(
                (system, user) -> "```json\n" + oneSuggestionJson() + "\n```"
        );

        List<ScheduleSuggestion> suggestions =
                service.generateOne(
                        taskOne(),
                        constraints(),
                        List.of()
                );

        assertEquals(1, suggestions.size());
        assertEquals(1, service.getTotalCalls());
    }

    @Test
    void generateOneRejectsNonJsonButStillCountsCall() {

        DeepSeekModelService service = new DeepSeekModelService(
                (system, user) -> "抱歉，我不会排计划"
        );

        assertThrows(
                Exception.class,
                () -> service.generateOne(
                        taskOne(),
                        constraints(),
                        List.of()
                )
        );

        // 调用已经真实发生（解析失败只是下游错误），必须计数
        assertEquals(1, service.getTotalCalls());
        assertEquals(1, service.getCallsByTask().get(1));
    }

    @Test
    void callsAccumulateWithSequenceNumbers()
            throws Exception {

        DeepSeekModelService service = new DeepSeekModelService(
                (system, user) -> oneSuggestionJson()
        );

        service.generateOne(
                taskOne(),
                constraints(),
                List.of()
        );

        service.fixOne(
                taskOne(),
                constraints(),
                new ScheduleSuggestion(),
                List.of("任务 1：priority 必须是：高、中、低"),
                List.of()
        );

        assertEquals(2, service.getTotalCalls());
        assertEquals(2, service.getCallsByTask().get(1));

        List<Map<String, Object>> log =
                service.getCallLog();

        assertEquals(2, log.size());
        assertEquals("suggest", log.get(0).get("phase"));
        assertEquals(1, log.get(0).get("call_no"));
        assertEquals("fix", log.get(1).get("phase"));
        assertEquals(2, log.get(1).get("call_no"));
    }

    @Test
    void fixOneFeedsErrorsAndOccupiedBackToModel()
            throws Exception {

        List<String> seenUserPrompts = new ArrayList<>();

        DeepSeekModelService service = new DeepSeekModelService(
                (system, user) -> {
                    seenUserPrompts.add(user);
                    return oneSuggestionJson();
                }
        );

        service.fixOne(
                taskOne(),
                constraints(),
                new ScheduleSuggestion(),
                List.of("任务 1：任务时间 15:00-16:30 不完整落在 wednesday 的可用时间段内"),
                List.of()
        );

        String lastPrompt =
                seenUserPrompts.get(
                        seenUserPrompts.size() - 1
                );

        assertTrue(lastPrompt.contains("上一轮的校验错误"));
        assertTrue(lastPrompt.contains("不完整落在 wednesday 的可用时间段内"));
        assertTrue(lastPrompt.contains("当前已占用时段"));
    }

    @Test
    void mockServicePlacesModifiedTaskFourOutsideOccupied()
            throws Exception {

        DeepSeekModelService service =
                DeepSeekModelService.fromMock();

        Task taskFour =
                new Task(
                        4,
                        "这周想去一次健身，2小时，最好安排在工作日午休之后精神好的时候。"
                );

        // 已占用：任务 5 周一上午 3 小时 + 任务 6 周一 15:00-15:30
        ScheduleSuggestion taskFive =
                new ScheduleSuggestion();

        taskFive.setTaskId(5);
        taskFive.setDate("2026-08-24");
        taskFive.setStartTime("09:00");
        taskFive.setEndTime("12:00");

        ScheduleSuggestion taskSix =
                new ScheduleSuggestion();

        taskSix.setTaskId(6);
        taskSix.setDate("2026-08-24");
        taskSix.setStartTime("15:00");
        taskSix.setEndTime("15:30");

        List<ScheduleSuggestion> suggestions =
                service.generateOne(
                        taskFour,
                        com.dsh.planner.TestFixtures.buildConstraints(),
                        List.of(taskFive, taskSix)
                );

        assertEquals(
                1,
                suggestions.size(),
                "mock 应为修改后的任务 4 找到 2 小时槽位"
        );

        ScheduleSuggestion placed =
                suggestions.get(0);

        assertEquals(4, placed.getTaskId());
        assertEquals("2026-08-24", placed.getDate());

        // 不能与任务 6（15:00-15:30）重叠：
        // 2 小时时长的第一个合法槽位是 15:30-17:30
        assertEquals(
                "15:30",
                placed.getStartTime()
        );

        assertEquals(
                "17:30",
                placed.getEndTime()
        );

        assertEquals(1, service.getTotalCalls());
        assertEquals(1, service.getCallsByTask().get(4));
    }

    @Test
    void mockServicePlacesTaskSixAroundOccupied()
            throws Exception {

        DeepSeekModelService service =
                DeepSeekModelService.fromMock();

        Task taskSix =
                new Task(
                        6,
                        "帮同事看一份合同,半个小时就够,他说周一之内给他就行。"
                );

        ScheduleSuggestion taskFour =
                new ScheduleSuggestion();

        taskFour.setTaskId(4);
        taskFour.setDate("2026-08-24");
        taskFour.setStartTime("14:00");
        taskFour.setEndTime("15:00");

        ScheduleSuggestion taskFive =
                new ScheduleSuggestion();

        taskFive.setTaskId(5);
        taskFive.setDate("2026-08-24");
        taskFive.setStartTime("09:00");
        taskFive.setEndTime("12:00");

        List<ScheduleSuggestion> suggestions =
                service.generateOne(
                        taskSix,
                        com.dsh.planner.TestFixtures.buildConstraints(),
                        List.of(taskFour, taskFive)
                );

        assertEquals(
                1,
                suggestions.size(),
                "mock 应为任务 6 在周一找到 30 分钟槽位"
        );

        ScheduleSuggestion placed =
                suggestions.get(0);

        assertEquals("2026-08-24", placed.getDate());
        assertEquals("15:00", placed.getStartTime());
        assertEquals("15:30", placed.getEndTime());
    }

    @Test
    void fromEnvWithoutKeyThrows() {

        String previous = System.getenv("DEEPSEEK_API_KEY");

        if (previous == null) {

            assertThrows(
                    IllegalStateException.class,
                    DeepSeekModelService::fromEnv
            );
        }
    }
}
