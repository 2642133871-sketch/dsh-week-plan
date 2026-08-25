package com.dsh.planner.service;

import com.dsh.planner.TestFixtures;
import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PlannerEngineTest {

    // ==========================================================
    // 基础测试
    // ==========================================================

    @Test
    void testPlannerEngineCanBeCreated() {

        PlannerEngine engine =
                new PlannerEngine();

        assertNotNull(engine);
    }

    // ==========================================================
    // validateAll：null 参数
    // ==========================================================

    @Test
    void testValidateAllWithNullSuggestions() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                new Constraints();

        Map<Integer, List<String>> result =
                engine.validateAll(
                        null,
                        constraints
                );

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void testValidateAllWithNullConstraints() {

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        Map<Integer, List<String>> result =
                engine.validateAll(
                        suggestions,
                        null
                );

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    // ==========================================================
    // buildValidSchedule：null 参数
    // ==========================================================

    @Test
    void testBuildValidScheduleWithNullSuggestions() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                new Constraints();

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        null,
                        constraints
                );

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void testBuildValidScheduleWithNullConstraints() {

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        suggestions,
                        null
                );

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    // ==========================================================
    // areAllValid：null 参数
    // ==========================================================

    @Test
    void testAreAllValidWithNullSuggestions() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                new Constraints();

        boolean result =
                engine.areAllValid(
                        null,
                        constraints
                );

        assertFalse(result);
    }

    @Test
    void testAreAllValidWithNullConstraints() {

        PlannerEngine engine =
                new PlannerEngine();

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        boolean result =
                engine.areAllValid(
                        suggestions,
                        null
                );

        assertFalse(result);
    }

    // ==========================================================
    // 空任务列表
    // ==========================================================

    @Test
    void testValidateAllWithEmptyList() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                new Constraints();

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        Map<Integer, List<String>> result =
                engine.validateAll(
                        suggestions,
                        constraints
                );

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void testBuildValidScheduleWithEmptyList() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                new Constraints();

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        suggestions,
                        constraints
                );

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    // ==========================================================
    // 基础返回值测试
    // ==========================================================

    @Test
    void testBuildValidScheduleDoesNotReturnNull() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                new Constraints();

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        suggestions,
                        constraints
                );

        assertNotNull(result);
    }

    @Test
    void testValidateAllDoesNotReturnNull() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                new Constraints();

        List<ScheduleSuggestion> suggestions =
                new ArrayList<>();

        Map<Integer, List<String>> result =
                engine.validateAll(
                        suggestions,
                        constraints
                );

        assertNotNull(result);
    }

    // ==========================================================
    // 以下为重试 / 归因 / 通用化改造后的新增用例
    // ==========================================================

    // ==========================================================
    // 成功路径：合法建议第 1 次尝试即排入
    // ==========================================================

    @Test
    void validSuggestionScheduledOnFirstAttempt() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        // 任务 99 未在 TaskConstraintService 登记，
        // 得到空约束，任何合法时段都允许
        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        99,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "未登记任务直接按建议时间安排"
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        List.of(suggestion),
                        constraints
                );

        assertEquals(
                1,
                result.size()
        );

        assertEquals(
                "15:00",
                result.get(0).getStartTime()
        );

        assertTrue(
                engine.getFailures().isEmpty()
        );
    }

    // ==========================================================
    // rule_too_strict：格式合法但排不进去
    //
    // 时长 13 小时：既放不进任何可用时段，
    // 也超过每日 6 小时上限，
    // 3 次尝试全部失败。
    // ==========================================================

    @Test
    void unschedulableTaskRetriesThreeTimesThenFails() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        99,
                        "2026-08-26",
                        "09:00",
                        "22:00",
                        "高",
                        "时长十三小时的任务在任何一天都放不下"
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        List.of(suggestion),
                        constraints
                );

        assertTrue(
                result.isEmpty()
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
                3,
                failure.getAttempts(),
                "格式合法但排不进的任务应重试满 3 次"
        );

        assertEquals(
                FailureAttributor.RULE_TOO_STRICT,
                failure.getAttribution()
        );
    }

    // ==========================================================
    // input_problem（信息不足）：attempts=0，不重试
    //
    // 任务 9 原文没有日期和时长，
    // 生成器只能产出空建议。
    // ==========================================================

    @Test
    void insufficientInfoFailsImmediatelyWithoutRetry() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        // 模拟 createUnscheduledSuggestion 的产物：
        // date / start_time / end_time 全空
        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        9,
                        null,
                        null,
                        null,
                        "低",
                        "任务描述缺少明确的日期、时间或时长信息"
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        List.of(suggestion),
                        constraints
                );

        assertTrue(
                result.isEmpty()
        );

        FailureRecord failure =
                engine.getFailures().get(0);

        assertEquals(
                0,
                failure.getAttempts(),
                "信息不足的任务不应重试"
        );

        assertEquals(
                FailureAttributor.INPUT_PROBLEM,
                failure.getAttribution()
        );
    }

    // ==========================================================
    // input_problem（约束矛盾）：attempts=0
    //
    // 任务 11：素材周四才拿到（earliestDate）
    // 但方案周三必须交（latestDate），
    // earliestDate > latestDate 必然不可行。
    // ==========================================================

    @Test
    void contradictoryConstraintFailsImmediately() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        11,
                        "2026-08-26",
                        "14:00",
                        "17:00",
                        "高",
                        "等待周四素材后整理方案"
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        List.of(suggestion),
                        constraints
                );

        assertTrue(
                result.isEmpty()
        );

        FailureRecord failure =
                engine.getFailures().get(0);

        assertEquals(
                0,
                failure.getAttempts(),
                "约束自相矛盾的任务不应重试"
        );

        assertEquals(
                FailureAttributor.INPUT_PROBLEM,
                failure.getAttribution()
        );

        assertTrue(
                failure.getLastError()
                        .contains(
                                "互相矛盾"
                        ),
                "错误信息应说明约束矛盾："
                        + failure.getLastError()
        );
    }

    // ==========================================================
    // model_error：原始建议格式不合格
    //
    // priority 不在 高/中/低 枚举内，
    // 3 次尝试（原始 + 2 次重排副本）都带着
    // 同样的非法 priority，最终归因给生成器。
    // ==========================================================

    @Test
    void malformedSuggestionAttributesToModelError() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        99,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "紧急",
                        "priority 不在枚举内的非法建议"
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        List.of(suggestion),
                        constraints
                );

        assertTrue(
                result.isEmpty()
        );

        FailureRecord failure =
                engine.getFailures().get(0);

        assertEquals(
                FailureAttributor.MODEL_ERROR,
                failure.getAttribution()
        );
    }

    // ==========================================================
    // 校验驱动重排：原时间冲突时自动挪到下一个槽位
    //
    // 两条建议都要周一 09:00-10:00，
    // 后处理的那条在第 2 次尝试被挪到 10:00。
    // ==========================================================

    @Test
    void conflictingSuggestionIsRearranged() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion first =
                TestFixtures.createSuggestion(
                        20,
                        "2026-08-24",
                        "09:00",
                        "10:00",
                        "高",
                        "第一条占用周一上午九点"
                );

        ScheduleSuggestion second =
                TestFixtures.createSuggestion(
                        21,
                        "2026-08-24",
                        "09:00",
                        "10:00",
                        "高",
                        "第二条也想要周一上午九点"
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        List.of(first, second),
                        constraints
                );

        assertEquals(
                2,
                result.size(),
                "两条任务都应该通过重排进入最终排期"
        );

        assertTrue(
                engine.getFailures().isEmpty()
        );

        // 后处理的一条应被挪到 10:00-11:00
        boolean hasTenOclock =
                result.stream()
                        .anyMatch(s ->
                                "10:00"
                                        .equals(
                                                s.getStartTime()
                                        )
                        );

        assertTrue(
                hasTenOclock,
                "冲突的任务应被挪到 10:00 而不是失败"
        );
    }

    // ==========================================================
    // 通用化：task_id > 12 的任务正常处理
    // ==========================================================

    @Test
    void taskIdAboveTwelveIsProcessedNormally() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        13,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "任务编号超过十二也应该正常排期"
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        List.of(suggestion),
                        constraints
                );

        assertEquals(
                1,
                result.size()
        );

        assertEquals(
                13,
                result.get(0).getTaskId()
        );
    }

    // ==========================================================
    // evidence 数据流：优先取任务原文
    // ==========================================================

    @Test
    void failureEvidenceUsesTaskText() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        9,
                        null,
                        null,
                        null,
                        "低",
                        "生成器给出的兜底理由"
                );

        engine.buildValidSchedule(
                List.of(suggestion),
                constraints,
                Map.of(
                        9,
                        "学英语，没有说什么时候学"
                )
        );

        FailureRecord failure =
                engine.getFailures().get(0);

        assertEquals(
                "学英语，没有说什么时候学",
                failure.getEvidence(),
                "evidence 应优先取任务原文"
        );
    }

    // ==========================================================
    // 守恒：成功 + 失败 = 输入总数，不重不漏
    // ==========================================================

    @Test
    void scheduledPlusFailuresCoversAllInputs() {

        PlannerEngine engine =
                new PlannerEngine();

        Constraints constraints =
                TestFixtures.buildConstraints();

        List<ScheduleSuggestion> mixed =
                List.of(
                        // 可排：任务 20
                        TestFixtures.createSuggestion(
                                20,
                                "2026-08-24",
                                "09:00",
                                "10:00",
                                "高",
                                "可以正常排入的任务"
                        ),

                        // 信息不足：任务 9
                        TestFixtures.createSuggestion(
                                9,
                                null,
                                null,
                                null,
                                "低",
                                "任务描述缺少明确的日期、时间或时长信息"
                        ),

                        // 约束矛盾：任务 11
                        TestFixtures.createSuggestion(
                                11,
                                "2026-08-26",
                                "14:00",
                                "17:00",
                                "高",
                                "等待周四素材后整理方案"
                        )
                );

        List<ScheduleSuggestion> result =
                engine.buildValidSchedule(
                        mixed,
                        constraints
                );

        List<FailureRecord> failures =
                engine.getFailures();

        assertEquals(
                1,
                result.size()
        );

        assertEquals(
                2,
                failures.size()
        );

        assertFalse(
                failures.stream()
                        .anyMatch(f ->
                                f.getTaskId()
                                        == result
                                        .get(0)
                                        .getTaskId()
                        ),
                "成功任务不应同时出现在失败记录里"
        );
    }
}