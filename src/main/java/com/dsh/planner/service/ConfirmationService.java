package com.dsh.planner.service;

import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 控制台确认流程。
 *
 * 任务书要求：通过校验的建议只是"待确认"，
 * 用户逐条拍板之后的才写入最终结果。
 *
 * 每条建议打印内容与理由，用户输入 y 确认 / n 拒绝，
 * 其他输入会重新提示。确认或拒绝都会生成
 * ScheduleFinalRecord（含 status 与 decided_at），
 * 拒绝的条目以 status=rejected 留在 schedule_final.json。
 *
 * Reader 通过构造器注入，便于单元测试用 StringReader 模拟输入。
 */
public class ConfirmationService {

    /**
     * decided_at 的格式：ISO 8601 带时区偏移。
     */
    private static final DateTimeFormatter DECIDED_AT_FORMAT =
            DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final BufferedReader reader;

    private final PrintWriter out;


    public ConfirmationService(
            BufferedReader reader) {

        this(
                reader,
                new PrintWriter(
                        System.out,
                        true
                )
        );
    }


    public ConfirmationService(
            BufferedReader reader,
            PrintWriter out) {

        this.reader =
                reader;

        this.out =
                out;
    }


    /**
     * 逐条确认一条建议。
     *
     * @return 含 status（confirmed / rejected）
     *         与 decided_at 的最终记录
     */
    public ScheduleFinalRecord confirm(
            ScheduleSuggestion suggestion) {

        if (suggestion == null) {

            throw new IllegalArgumentException(
                    "待确认的排期建议不能为空"
            );
        }


        printSuggestion(
                suggestion
        );


        String status =
                askStatus(
                        suggestion
                );

        String decidedAt =
                OffsetDateTime
                        .now()
                        .format(
                                DECIDED_AT_FORMAT
                        );

        // 用户确认/拒绝节点：与 finalize / commit 同款埋点，
        // 保证交互模式下录屏也能看到 decision 日志。
        EngineLog.log(
                "decision: task="
                        + suggestion.getTaskId()
                        + " action="
                        + status
                        + " decided_at="
                        + decidedAt
        );

        EngineLog.raw(
                "[CONFIRM] task_id="
                        + suggestion.getTaskId()
        );

        return ScheduleFinalRecord.of(
                suggestion,
                status,
                decidedAt
        );
    }


    // ==========================================================
    // 打印建议内容
    // ==========================================================

    private void printSuggestion(
            ScheduleSuggestion suggestion) {

        out.println();

        out.println(
                "-----------------------------------"
        );

        out.println(
                "任务 "
                        + suggestion.getTaskId()
                        + " | "
                        + suggestion.getDate()
                        + " | "
                        + suggestion.getStartTime()
                        + "-"
                        + suggestion.getEndTime()
                        + " | 优先级："
                        + suggestion.getPriority()
        );

        out.println(
                "  安排理由："
                        + suggestion.getReason()
        );

        out.println(
                "-----------------------------------"
        );

        out.print(
                "确认该安排？(y=确认 / n=拒绝)："
        );

        out.flush();
    }


    // ==========================================================
    // 读取用户输入，直到得到有效的 y / n
    // ==========================================================

    private String askStatus(
            ScheduleSuggestion suggestion) {

        while (true) {

            String line;

            try {

                line =
                        reader.readLine();

            } catch (IOException e) {

                out.println();

                out.println(
                        "读取输入失败，按拒绝处理："
                                + e.getMessage()
                );

                return ScheduleFinalRecord.STATUS_REJECTED;
            }


            // ==================================================
            // 输入流结束（EOF）：避免死循环，按拒绝处理。
            // ==================================================

            if (line == null) {

                out.println();

                out.println(
                        "输入已结束，未确认的条目按拒绝处理。"
                );

                return ScheduleFinalRecord.STATUS_REJECTED;
            }

            String answer =
                    line.trim().toLowerCase();


            if ("y".equals(answer)
                    || "yes".equals(answer)
                    || "是".equals(answer)) {

                return ScheduleFinalRecord.STATUS_CONFIRMED;
            }


            if ("n".equals(answer)
                    || "no".equals(answer)
                    || "否".equals(answer)) {

                return ScheduleFinalRecord.STATUS_REJECTED;
            }


            out.println();

            out.println(
                    "无法识别的输入："
                            + line
            );

            out.print(
                    "请输入 y（确认）或 n（拒绝）："
            );

            out.flush();
        }
    }
}
