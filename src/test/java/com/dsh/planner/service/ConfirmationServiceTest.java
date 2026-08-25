package com.dsh.planner.service;

import com.dsh.planner.TestFixtures;
import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ConfirmationService 单元测试。
 *
 * 通过 StringReader 模拟控制台输入，
 * 不需要真实交互。
 */
public class ConfirmationServiceTest {

    // ==========================================================
    // y → confirmed
    // ==========================================================

    @Test
    void yesAnswerGivesConfirmed() {

        ScheduleFinalRecord record =
                confirmWithInput(
                        "y\n"
                );

        assertEquals(
                ScheduleFinalRecord.STATUS_CONFIRMED,
                record.getStatus()
        );
    }

    // ==========================================================
    // 多种"确认"写法
    // ==========================================================

    @Test
    void variousYesSpellingsGiveConfirmed() {

        for (String answer :
                new String[]{"yes\n", "是\n", " Y \n"}) {

            ScheduleFinalRecord record =
                    confirmWithInput(
                            answer
                    );

            assertEquals(
                    ScheduleFinalRecord.STATUS_CONFIRMED,
                    record.getStatus(),
                    "输入 [" + answer + "] 应视为确认"
            );
        }
    }

    // ==========================================================
    // n / no / 否 → rejected
    // ==========================================================

    @Test
    void noAnswerGivesRejected() {

        for (String answer :
                new String[]{"n\n", "no\n", "否\n"}) {

            ScheduleFinalRecord record =
                    confirmWithInput(
                            answer
                    );

            assertEquals(
                    ScheduleFinalRecord.STATUS_REJECTED,
                    record.getStatus(),
                    "输入 [" + answer + "] 应视为拒绝"
            );
        }
    }

    // ==========================================================
    // 无效输入 → 重新提示，直到出现有效输入
    // ==========================================================

    @Test
    void invalidInputIsAskedAgain() {

        StringWriter out =
                new StringWriter();

        ConfirmationService service =
                new ConfirmationService(
                        new BufferedReader(
                                new StringReader(
                                        "也许\n随便\ny\n"
                                )
                        ),
                        new PrintWriter(
                                out,
                                true
                        )
                );

        ScheduleFinalRecord record =
                service.confirm(
                        buildSuggestion()
                );

        assertEquals(
                ScheduleFinalRecord.STATUS_CONFIRMED,
                record.getStatus()
        );

        String output =
                out.toString();

        assertTrue(
                output.contains(
                        "无法识别的输入"
                ),
                "无效输入应触发重新提示"
        );

        assertTrue(
                output.contains(
                        "请输入 y（确认）或 n（拒绝）"
                ),
                "重新提示应说明可选输入"
        );
    }

    // ==========================================================
    // EOF（输入流结束）→ 按拒绝处理，避免死循环
    // ==========================================================

    @Test
    void eofGivesRejected() {

        ScheduleFinalRecord record =
                confirmWithInput(
                        ""
                );

        assertEquals(
                ScheduleFinalRecord.STATUS_REJECTED,
                record.getStatus()
        );
    }

    // ==========================================================
    // decided_at 是可解析的 ISO 带时区时间戳
    // ==========================================================

    @Test
    void decidedAtIsIsoTimestamp() {

        ScheduleFinalRecord record =
                confirmWithInput(
                        "y\n"
                );

        String decidedAt =
                record.getDecidedAt();

        assertNotNull(
                decidedAt
        );

        // 能被 OffsetDateTime 解析说明格式正确
        OffsetDateTime parsed =
                OffsetDateTime.parse(
                        decidedAt
                );

        assertNotNull(
                parsed
        );
    }

    // ==========================================================
    // 记录完整携带建议六字段
    // ==========================================================

    @Test
    void recordCarriesSuggestionFields() {

        ScheduleFinalRecord record =
                confirmWithInput(
                        "y\n"
                );

        assertEquals(
                1,
                record.getTaskId()
        );

        assertEquals(
                "2026-08-26",
                record.getDate()
        );

        assertEquals(
                "15:00",
                record.getStartTime()
        );

        assertEquals(
                "16:30",
                record.getEndTime()
        );

        assertEquals(
                "高",
                record.getPriority()
        );

        assertEquals(
                "周三下午三点开始，符合用户明确要求",
                record.getReason()
        );
    }

    // ==========================================================
    // 验收埋点：每次拍板必须打 decision 日志（stderr 通道）
    // ==========================================================

    @Test
    void decisionIsLoggedThroughEngineLog() {

        ByteArrayOutputStream buffer =
                new ByteArrayOutputStream();

        PrintStream capture =
                new PrintStream(
                        buffer,
                        true,
                        StandardCharsets.UTF_8
                );

        EngineLog.sink(capture);

        try {

            ScheduleFinalRecord record =
                    confirmWithInput(
                            "n\n"
                    );

            assertEquals(
                    ScheduleFinalRecord.STATUS_REJECTED,
                    record.getStatus()
            );

            String log =
                    buffer.toString(
                            StandardCharsets.UTF_8
                    );

            assertTrue(
                    log.contains(
                            "[dsh-week-plan] decision: task=1 action=rejected"
                    ),
                    "实际日志：" + log
            );

        } finally {

            EngineLog.sink(null);
        }
    }


    // ==========================================================
    // 辅助方法
    // ==========================================================

    private ScheduleFinalRecord confirmWithInput(
            String input) {

        ConfirmationService service =
                new ConfirmationService(
                        new BufferedReader(
                                new StringReader(
                                        input
                                )
                        ),
                        new PrintWriter(
                                new StringWriter(),
                                true
                        )
                );

        return service.confirm(
                buildSuggestion()
        );
    }

    private ScheduleSuggestion buildSuggestion() {

        return TestFixtures.createSuggestion(
                1,
                "2026-08-26",
                "15:00",
                "16:30",
                "高",
                "周三下午三点开始，符合用户明确要求"
        );
    }
}
