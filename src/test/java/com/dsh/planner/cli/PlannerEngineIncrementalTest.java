package com.dsh.planner.cli;

import com.dsh.planner.TestFixtures;
import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.service.PlannerEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 增量重排（改一条只重跑该条）引擎层测试。
 */
public class PlannerEngineIncrementalTest {

    private final Constraints constraints =
            TestFixtures.buildConstraints();

    private final Map<Integer, String> taskTexts =
            Map.of(
                    1, "周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
                    2, "给客户的报价单必须周二中午之前发出去,做完大概要两个小时,我想一口气做完不被打断。",
                    3, "周报每周五下班前要交,写周报大概一个小时,别安排太早,周五下午写才有内容可写。",
                    5, "要学习一个新框架的文档,得留三个小时,尽量放在上午头脑清醒的时候,周四之前得学完。"
            );

    @Test
    public void lockedScheduleOccupiesTime() {

        // 任务 5：周一上午 3 小时（morningOnly，最晚周三）
        ScheduleSuggestion task5 =
                TestFixtures.createSuggestion(
                        5,
                        "2026-08-24",
                        "09:00",
                        "12:00",
                        "高",
                        "根据任务描述生成初始排期：要学习一个新框架的文档。"
                );

        // 锁定周一 09:00-12:00 给别的任务
        ScheduleSuggestion locked =
                TestFixtures.createSuggestion(
                        2,
                        "2026-08-24",
                        "09:00",
                        "12:00",
                        "高",
                        "已确认安排：周二之前发报价单。"
                );

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> result =
                engine.buildValidScheduleIncremental(
                        List.of(task5),
                        constraints,
                        taskTexts,
                        List.of(locked),
                        Set.of(5)
                );

        // 锁定条目原样保留
        assertTrue(
                result.stream().anyMatch(
                        suggestion ->
                                suggestion.getTaskId() == 2
                                        &&
                                        "2026-08-24".equals(
                                                suggestion.getDate()
                                        )
                                        &&
                                        "09:00".equals(
                                                suggestion
                                                        .getStartTime()
                                        )
                )
        );

        // 任务 5 被重新安排到不冲突的时段（周一上午已被占）
        ScheduleSuggestion rerun =
                result.stream()
                        .filter(
                                suggestion ->
                                        suggestion.getTaskId()
                                                == 5
                        )
                        .findFirst()
                        .orElseThrow();

        boolean avoidsLocked =
                !"2026-08-24".equals(
                        rerun.getDate()
                )
                        ||
                        !"09:00".equals(
                                rerun.getStartTime()
                        );

        assertTrue(
                avoidsLocked,
                "重跑任务不应与锁定安排重叠"
        );

        // 引擎内没有失败
        assertTrue(
                engine.getFailures().isEmpty()
        );
    }

    @Test
    public void onlyRerunTasksAreProcessed() {

        // 任务 2：周二上午 2 小时（合法）
        ScheduleSuggestion task2 =
                TestFixtures.createSuggestion(
                        2,
                        "2026-08-25",
                        "09:00",
                        "11:00",
                        "高",
                        "根据任务描述生成初始排期：报价单。"
                );

        // 任务 3 只在锁定集里出现（不重跑）
        ScheduleSuggestion lockedTask3 =
                TestFixtures.createSuggestion(
                        3,
                        "2026-08-28",
                        "15:00",
                        "16:00",
                        "高",
                        "已确认安排：周五下午写周报。"
                );

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> result =
                engine.buildValidScheduleIncremental(
                        List.of(task2),
                        constraints,
                        taskTexts,
                        List.of(lockedTask3),
                        Set.of(2)
                );

        assertEquals(
                2,
                result.size(),
                "结果 = 锁定条目 + 重跑任务"
        );

        assertTrue(
                result.stream().anyMatch(
                        suggestion ->
                                suggestion.getTaskId() == 3
                                        &&
                                        "2026-08-28".equals(
                                                suggestion.getDate()
                                        )
                )
        );

        assertTrue(
                result.stream().anyMatch(
                        suggestion ->
                                suggestion.getTaskId() == 2
                )
        );

        assertTrue(
                engine.getFailures().isEmpty()
        );
    }

    @Test
    public void failuresOnlyRecordedForRerunTasks() {

        // 任务 1：周三下午 1.5 小时（合法）
        ScheduleSuggestion task1 =
                TestFixtures.createSuggestion(
                        1,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "根据任务描述生成初始排期：电话会。"
                );

        // 锁定任务 1 之外的一条安排
        ScheduleSuggestion locked =
                TestFixtures.createSuggestion(
                        3,
                        "2026-08-28",
                        "15:00",
                        "16:00",
                        "高",
                        "已确认安排：周五下午写周报。"
                );

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> result =
                engine.buildValidScheduleIncremental(
                        List.of(task1),
                        constraints,
                        taskTexts,
                        List.of(locked),
                        Set.of(1)
                );

        assertTrue(
                engine.getFailures().isEmpty(),
                "合法的重跑任务不应产生失败"
        );

        assertEquals(
                2,
                result.size()
        );
    }

    @Test
    public void rerunFailingTaskRecordsFailure() {

        // 无时间信息的建议（任务 9 类）：重跑应失败并记录
        ScheduleSuggestion incomplete =
                new ScheduleSuggestion();

        incomplete.setTaskId(9);

        incomplete.setPriority("中");

        incomplete.setReason(
                "无法从任务描述中识别出可靠的排期信息。"
        );

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> result =
                engine.buildValidScheduleIncremental(
                        List.of(incomplete),
                        constraints,
                        Map.of(9, "抽空学下英语。"),
                        List.of(),
                        Set.of(9)
                );

        assertTrue(
                result.isEmpty(),
                "信息不足的任务不应进入排期"
        );

        List<FailureRecord> failures =
                engine.getFailures();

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
                0,
                failure.getAttempts()
        );

        assertEquals(
                "input_problem",
                failure.getAttribution()
        );

        assertEquals(
                "抽空学下英语。",
                failure.getEvidence()
        );

        assertFalse(
                failure.getLastError().isBlank()
        );
    }
}
