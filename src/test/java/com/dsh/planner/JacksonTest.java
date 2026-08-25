package com.dsh.planner;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Jackson 序列化 / 反序列化测试。
 *
 * 由旧版手跑 main 方法改造为 JUnit 5，
 * JSON 全部内联，不再依赖工作目录。
 */
public class JacksonTest {

    // ==========================================================
    // 建议 JSON 反序列化
    // ==========================================================

    @Test
    void suggestionFromJson() throws Exception {

        String json = """
                {
                    "task_id": 1,
                    "date": "2026-08-26",
                    "start_time": "15:00",
                    "end_time": "16:30",
                    "priority": "高",
                    "reason": "周三下午三点开始，符合用户要求"
                }
                """;

        ObjectMapper mapper =
                new ObjectMapper();

        ScheduleSuggestion suggestion =
                mapper.readValue(
                        json,
                        ScheduleSuggestion.class
                );

        assertEquals(
                1,
                suggestion.getTaskId()
        );

        assertEquals(
                "2026-08-26",
                suggestion.getDate()
        );

        assertEquals(
                "15:00",
                suggestion.getStartTime()
        );

        assertEquals(
                "16:30",
                suggestion.getEndTime()
        );

        assertEquals(
                "高",
                suggestion.getPriority()
        );
    }

    // ==========================================================
    // schedule_final.json 元素序列化：
    // 建议六字段 + status + decided_at
    // ==========================================================

    @Test
    void finalRecordToJsonContainsStatusAndDecidedAt()
            throws Exception {

        ScheduleSuggestion suggestion =
                TestFixtures.createSuggestion(
                        1,
                        "2026-08-26",
                        "15:00",
                        "16:30",
                        "高",
                        "周三下午三点开始，符合用户要求"
                );

        ScheduleFinalRecord record =
                ScheduleFinalRecord.of(
                        suggestion,
                        ScheduleFinalRecord.STATUS_CONFIRMED,
                        "2026-08-24T18:00:00+08:00"
                );

        String json =
                new ObjectMapper()
                        .writeValueAsString(
                                record
                        );

        assertTrue(
                json.contains(
                        "\"status\":\"confirmed\""
                ),
                "JSON 应包含 status 字段：" + json
        );

        assertTrue(
                json.contains(
                        "\"decided_at\":\"2026-08-24T18:00:00+08:00\""
                ),
                "JSON 应包含 decided_at 字段：" + json
        );

        assertTrue(
                json.contains(
                        "\"task_id\":1"
                ),
                "JSON 应包含建议原有字段：" + json
        );
    }

    // ==========================================================
    // failures.json 元素序列化 / 反序列化：
    // 五字段完整往返
    // ==========================================================

    @Test
    void failureRecordRoundTrip() throws Exception {

        FailureRecord record =
                new FailureRecord(
                        11,
                        3,
                        "rule_too_strict",
                        "方案周三必须交，但素材周四才能拿到",
                        "任务的最早可执行日期 2026-08-27 晚于最晚可执行日期 2026-08-26"
                );

        ObjectMapper mapper =
                new ObjectMapper();

        String json =
                mapper.writeValueAsString(
                        record
                );

        FailureRecord parsed =
                mapper.readValue(
                        json,
                        FailureRecord.class
                );

        assertEquals(
                record.getTaskId(),
                parsed.getTaskId()
        );

        assertEquals(
                record.getAttempts(),
                parsed.getAttempts()
        );

        assertEquals(
                record.getAttribution(),
                parsed.getAttribution()
        );

        assertEquals(
                record.getEvidence(),
                parsed.getEvidence()
        );

        assertEquals(
                record.getLastError(),
                parsed.getLastError()
        );
    }

    // ==========================================================
    // constraints.json 反序列化（内联 JSON）
    // ==========================================================

    @Test
    void constraintsFromJson() throws Exception {

        String json = """
                {
                  "week": {
                    "start": "2026-08-24",
                    "end": "2026-08-30"
                  },
                  "available_hours": {
                    "monday": [["09:00", "12:00"], ["14:00", "18:00"]],
                    "saturday": [["10:00", "12:00"]],
                    "sunday": [["09:00", "12:00"]]
                  },
                  "daily_work_limit_hours": 6,
                  "priority_levels": ["高", "中", "低"]
                }
                """;

        Constraints constraints =
                new ObjectMapper()
                        .readValue(
                                json,
                                Constraints.class
                        );

        assertEquals(
                "2026-08-24",
                constraints
                        .getWeek()
                        .getStart()
        );

        assertEquals(
                6,
                constraints
                        .getDaily_work_limit_hours()
        );

        assertEquals(
                2,
                constraints
                        .getAvailable_hours()
                        .get("monday")
                        .size()
        );
    }
}
