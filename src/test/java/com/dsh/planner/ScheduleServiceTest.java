package com.dsh.planner;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.service.ScheduleService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ScheduleService 单元测试。
 *
 * 由旧版手跑 main 方法改造为 JUnit 5，
 * 约束使用内存夹具，不再依赖工作目录。
 */
public class ScheduleServiceTest {

    private final ScheduleService service =
            new ScheduleService();

    // ==========================================================
    // 合法建议（周三 15:00-16:30）应该通过
    // ==========================================================

    @Test
    void validSuggestionPasses() {

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        1,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "周三下午三点开始，符合用户明确要求"
                );

        List<String> errors =
                service.validateSuggestion(
                        suggestion,
                        constraints
                );

        assertTrue(
                errors.isEmpty(),
                "合法建议应该通过：" + errors
        );
    }

    // ==========================================================
    // 横跨午休空档的建议（12:30-13:30）应该失败
    // ==========================================================

    @Test
    void suggestionCrossingLunchGapFails() {

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        2,
                        "2026-08-26",
                        "12:30",
                        "13:30",
                        "中",
                        "测试时间没有完整落在可用时间段"
                );

        List<String> errors =
                service.validateSuggestion(
                        suggestion,
                        constraints
                );

        assertFalse(
                errors.isEmpty(),
                "横跨空档的建议应该被拒绝"
        );
    }
}
