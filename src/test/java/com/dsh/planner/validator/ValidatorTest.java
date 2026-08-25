package com.dsh.planner.validator;

import com.dsh.planner.TestFixtures;
import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ScheduleValidator 单元测试。
 *
 * 由旧版手跑 main 方法改造为 JUnit 5，
 * 约束使用内存夹具，不再依赖工作目录。
 */
public class ValidatorTest {

    private final ScheduleValidator validator =
            new ScheduleValidator();

    // ==========================================================
    // 测试1：正常任务（周三 15:00-16:30）应该通过
    // ==========================================================

    @Test
    void validTaskPasses() {

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion task =
                TestFixtures.createSuggestion(
                        1,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "周三下午三点开始，符合用户明确要求"
                );

        List<String> errors =
                validator.validateBasic(task);

        errors.addAll(
                validator.validateAvailableTime(
                        task,
                        constraints
                )
        );

        assertTrue(
                errors.isEmpty(),
                "正常任务应该通过校验：" + errors
        );
    }

    // ==========================================================
    // 测试2：时间不完整落在可用时间段
    //（周三 12:30-13:30 横跨午休空档）应该失败
    // ==========================================================

    @Test
    void timeNotFullyInsideSlotFails() {

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion task =
                TestFixtures.createSuggestion(
                        2,
                        "2026-08-26",
                        "12:30",
                        "13:30",
                        "中",
                        "测试时间没有完整落在可用时间段"
                );

        List<String> errors =
                validator.validateBasic(task);

        errors.addAll(
                validator.validateAvailableTime(
                        task,
                        constraints
                )
        );

        assertFalse(
                errors.isEmpty(),
                "横跨空档的时间应该被检测出来"
        );
    }

    // ==========================================================
    // 测试3：当天没有可用时间应该失败
    //
    // 旧版注释里写"周日无可用时间"，但
    // data/constraints.json 的 sunday 实际是
    // 09:00-12:00，前提已过时。
    // 这里改为显式构造一个 sunday 为空的约束。
    // ==========================================================

    @Test
    void dayWithoutAvailableTimeFails() {

        Constraints constraints =
                TestFixtures.buildConstraints();

        Map<String, List<List<String>>> hours =
                new HashMap<>(
                        constraints.getAvailable_hours()
                );

        hours.put(
                "sunday",
                List.of()
        );

        constraints.setAvailable_hours(
                hours
        );

        ScheduleSuggestion task =
                TestFixtures.createSuggestion(
                        3,
                        "2026-08-30",
                        "09:00",
                        "10:00",
                        "低",
                        "测试当天没有任何可用时间"
                );

        List<String> errors =
                validator.validateAvailableTime(
                        task,
                        constraints
                );

        assertFalse(
                errors.isEmpty(),
                "当天无可用时间应该被检测出来"
        );
    }

    // ==========================================================
    // 测试4：同一天总工时超过 6 小时应该失败
    //（09:00-12:00 = 3h + 14:00-17:30 = 3.5h）
    // ==========================================================

    @Test
    void dailyWorkLimitExceededFails() {

        Constraints constraints =
                TestFixtures.buildConstraints();

        ScheduleSuggestion morning =
                TestFixtures.createSuggestion(
                        4,
                        "2026-08-25",
                        "09:00",
                        "12:00",
                        "高",
                        "测试每日工作总时长限制"
                );

        ScheduleSuggestion afternoon =
                TestFixtures.createSuggestion(
                        5,
                        "2026-08-25",
                        "14:00",
                        "17:30",
                        "中",
                        "测试每日工作总时长超过六小时"
                );

        List<String> errors =
                validator.validateDailyWorkLimit(
                        List.of(morning, afternoon),
                        constraints
                );

        assertFalse(
                errors.isEmpty(),
                "超过每日 6 小时上限应该被检测出来"
        );
    }

    // ==========================================================
    // 测试5：同一天两个任务时间重叠应该失败
    //（09:00-10:30 与 10:00-11:00）
    // ==========================================================

    @Test
    void overlapDetected() {

        ScheduleSuggestion first =
                TestFixtures.createSuggestion(
                        6,
                        "2026-08-27",
                        "09:00",
                        "10:30",
                        "高",
                        "测试两个任务发生时间重叠"
                );

        ScheduleSuggestion second =
                TestFixtures.createSuggestion(
                        7,
                        "2026-08-27",
                        "10:00",
                        "11:00",
                        "中",
                        "测试两个任务发生时间重叠"
                );

        List<String> errors =
                validator.validateNoOverlap(
                        List.of(first, second)
                );

        assertFalse(
                errors.isEmpty(),
                "时间重叠应该被检测出来"
        );
    }

    // ==========================================================
    // 测试6：task_id > 12 现在也合法
    //
    // 引擎已通用化，schema 文件里的 maximum=12
    // 只是当前数据集的约束，不应写死在引擎里。
    // ==========================================================

    @Test
    void taskIdAboveTwelveIsNowValid() {

        ScheduleSuggestion task =
                TestFixtures.createSuggestion(
                        13,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "测试任务编号超过十二的基础校验"
                );

        List<String> errors =
                validator.validateBasic(task);

        assertTrue(
                errors.isEmpty(),
                "task_id=13 不应该被引擎的 schema 校验拒绝："
                        + errors
        );
    }

    // ==========================================================
    // 测试7：负数 task_id 应该失败
    // ==========================================================

    @Test
    void negativeTaskIdFails() {

        ScheduleSuggestion task =
                TestFixtures.createSuggestion(
                        -1,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "测试负数任务编号的基础校验"
                );

        List<String> errors =
                validator.validateBasic(task);

        assertFalse(
                errors.isEmpty(),
                "负数 task_id 应该被拒绝"
        );
    }
}
