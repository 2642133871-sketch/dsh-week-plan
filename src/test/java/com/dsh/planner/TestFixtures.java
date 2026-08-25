package com.dsh.planner;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;

import java.util.List;
import java.util.Map;

/**
 * 测试夹具：内存构建 Constraints，
 * 不依赖工作目录下的 data/constraints.json，
 * 保证测试在任何目录执行结果都确定。
 *
 * 时间基准与 data/constraints.json 保持一致：
 * 2026-08-24（周一）~ 2026-08-30（周日）。
 */
public final class TestFixtures {

    private TestFixtures() {
    }

    /**
     * 与 data/constraints.json 等价的约束。
     */
    public static Constraints buildConstraints() {

        Constraints constraints =
                new Constraints();

        Constraints.Week week =
                new Constraints.Week();

        week.setStart(
                "2026-08-24"
        );

        week.setEnd(
                "2026-08-30"
        );

        constraints.setWeek(
                week
        );

        constraints.setAvailable_hours(
                Map.of(
                        "monday",
                        List.of(
                                List.of("09:00", "12:00"),
                                List.of("14:00", "18:00")
                        ),

                        "tuesday",
                        List.of(
                                List.of("09:00", "12:00"),
                                List.of("14:00", "18:00")
                        ),

                        "wednesday",
                        List.of(
                                List.of("09:00", "12:00"),
                                List.of("14:00", "18:00")
                        ),

                        "thursday",
                        List.of(
                                List.of("09:00", "12:00"),
                                List.of("14:00", "18:00")
                        ),

                        "friday",
                        List.of(
                                List.of("09:00", "12:00"),
                                List.of("14:00", "18:00")
                        ),

                        "saturday",
                        List.of(
                                List.of("10:00", "12:00")
                        ),

                        "sunday",
                        List.of()
                )
        );

        constraints.setDaily_work_limit_hours(
                6
        );

        constraints.setPriority_levels(
                List.of("高", "中", "低")
        );

        return constraints;
    }

    /**
     * 快速创建一条排期建议。
     */
    public static ScheduleSuggestion createSuggestion(
            int taskId,
            String date,
            String startTime,
            String endTime,
            String priority,
            String reason) {

        ScheduleSuggestion suggestion =
                new ScheduleSuggestion();

        suggestion.setTaskId(taskId);

        suggestion.setDate(date);

        suggestion.setStartTime(startTime);

        suggestion.setEndTime(endTime);

        suggestion.setPriority(priority);

        suggestion.setReason(reason);

        return suggestion;
    }
}
