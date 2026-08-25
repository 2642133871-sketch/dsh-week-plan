package com.dsh.planner.cli;

import com.dsh.planner.TestFixtures;
import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.Decision;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.service.DeepSeekModelService;
import com.dsh.planner.service.EngineLog;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 「单条待办修改后增量重跑」最小验收测试。
 *
 * <p>Case A：12 条任务首次完整排期（--model mock，走真实调用入口），
 * 记录基线 schedule_final.json / failures.json / request_calls /
 * calls_by_task；Case B：只把任务 4 从 1 小时改成 2 小时，
 * 增量重跑后断言：</p>
 *
 * <ul>
 *   <li>changed_tasks == [4]</li>
 *   <li>calls_by_task[4] &gt; 0 且其余任务全部为 0</li>
 *   <li>其他任务排期与基线完全一致（schedule_final.json 逐条比对）</li>
 *   <li>[LLM CALL] 日志带 incremental=true / timestamp</li>
 *   <li>增量重跑验收块打印 PASS</li>
 * </ul>
 *
 * <p>验收依据是真实调用入口（{@link DeepSeekModelService#getCumulativeCalls()}
 * 全局累计 + 本次请求统计），而不是任何文字声明。</p>
 */
public class IncrementalRerunAcceptanceTest {

    @TempDir
    Path tempDir;

    /** 与 data/tasks.txt 完全一致的 12 条待办。 */
    private static final String[] TASKS = {
            "1. 周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。",
            "2. 给客户的报价单必须周二中午之前发出去,做完大概要两个小时,我想一口气做完不被打断。",
            "3. 周报每周五下班前要交,写周报大概一个小时,别安排太早,周五下午写才有内容可写。",
            "4. 这周想去一次健身,一个小时,最好安排在工作日午休之后精神好的时候。",
            "5. 要学习一个新框架的文档,得留三个小时,尽量放在上午头脑清醒的时候,周四之前得学完。",
            "6. 帮同事看一份合同,半个小时就够,他说周一之内给他就行。",
            "7. 补交上个季度的报销,财务说周五之前都收,填单子大概四十五分钟。",
            "8. 周六上午想把书房整理一下,两个小时左右。",
            "9. 抽空学下英语。",
            "10. 妈妈生日快到了,记得准备一下。",
            "11. 项目方案周三必须交,但是素材周四才能拿到,拿到素材之后还得花三个小时整理进方案。",
            "12. 周日上午安排三个小时做大扫除,就周日,其他时间没空。"
    };

    /** 任务 4 修改后的原文（1 小时 → 2 小时）。 */
    private static final String TASK_4_MODIFIED =
            "4. 这周想去一次健身,两个小时,最好安排在工作日午休之后精神好的时候。";

    /** 快照中的任务原文不含编号前缀（TaskParser 剥离 "N. "）。 */
    private static final String TASK_4_ORIGINAL_CONTENT =
            "这周想去一次健身,一个小时,最好安排在工作日午休之后精神好的时候。";

    private static final String TASK_4_MODIFIED_CONTENT =
            "这周想去一次健身,两个小时,最好安排在工作日午休之后精神好的时候。";

    private static final int FULL_TASKS = 12;

    private static final int EXPECTED_PENDING = 9;

    @Test
    public void caseA_fullPlan_then_caseB_changeTask4OnlyReruns()
            throws Exception {

        Path input = tempDir.resolve("in");

        Path output = tempDir.resolve("out");

        Files.createDirectories(input);

        Files.createDirectories(output);

        writeTasks(
                input,
                TASKS
        );

        writeConstraints(input);

        // ==================================================
        // Case A：首次完整排期（12 条全量，mock 模型模式）
        // ==================================================

        int cumulativeBeforeCaseA =
                DeepSeekModelService.getCumulativeCalls();

        CliOptions caseAOptions =
                proposeOptions(
                        input,
                        output
                );

        caseAOptions.setModel("mock");

        String caseAStdout =
                CliTestSupport.captureStdout(
                        () -> new ProposeRunner().run(
                                caseAOptions
                        )
                );

        JsonNode caseA =
                CliTestSupport.parseJson(caseAStdout);

        JsonNode caseAStats =
                caseA.get("stats");

        // 12 条任务各 1 次建议调用（任务 9/10 无时长、任务 11 约束矛盾
        // 也各调用 1 次后如实失败）→ request_calls = 12
        assertEquals(
                FULL_TASKS,
                caseAStats.get("llm_total_calls").asInt(),
                "Case A：全量 12 条应各调用模型 1 次"
        );

        assertEquals(
                FULL_TASKS,
                caseAStats.get("request_calls").asInt()
        );

        assertEquals(
                FULL_TASKS,
                DeepSeekModelService.getCumulativeCalls()
                        - cumulativeBeforeCaseA,
                "Case A：全局累计应 +12（真实调用入口打点）"
        );

        for (int taskId = 1; taskId <= FULL_TASKS; taskId++) {

            assertEquals(
                    1,
                    caseAStats.get("llm_calls_by_task")
                            .get(String.valueOf(taskId))
                            .asInt(),
                    "Case A：task_id=" + taskId + " 应调用 1 次"
            );
        }

        assertEquals(
                EXPECTED_PENDING,
                caseAStats.get("pending").asInt()
        );

        assertEquals(
                3,
                caseAStats.get("failed").asInt()
        );

        // 失败任务 = 9 / 10 / 11
        Set<Integer> caseAFailureIds =
                new LinkedHashSet<>();

        for (JsonNode failure : caseA.get("failures")) {

            caseAFailureIds.add(
                    failure.get("task_id").asInt()
            );
        }

        assertEquals(
                Set.of(9, 10, 11),
                caseAFailureIds
        );

        // run_log：12 条 llm_call 记录，全部 incremental=false
        List<JsonNode> caseALlmCalls =
                llmCallLog(
                        caseA.get("run_log")
                );

        assertEquals(
                FULL_TASKS,
                caseALlmCalls.size()
        );

        for (JsonNode call : caseALlmCalls) {

            assertFalse(
                    call.get("incremental").asBoolean(),
                    "Case A 全量运行不应标记 incremental"
            );

            assertTrue(
                    call.hasNonNull("timestamp"),
                    "每次调用必须记录 timestamp"
            );
        }

        // 全部确认 → finalize → 基线终表
        confirmAllPending(
                input,
                output
        );

        CliTestSupport.captureStdout(
                () -> new FinalizeRunner().run(
                        finalizeOptions(
                                input,
                                output
                        )
                )
        );

        Map<Integer, String[]> baselineSchedule =
                readFinalSchedule(output);

        assertEquals(
                EXPECTED_PENDING,
                baselineSchedule.size()
        );

        Map<Integer, String[]> baselineFailures =
                readFailureMap(output);

        assertEquals(
                Set.of(9, 10, 11),
                baselineFailures.keySet()
        );

        // ==================================================
        // Case B：只修改任务 4（1 小时 → 2 小时）
        // ==================================================

        writeTasks(
                input,
                TASKS[0],
                TASKS[1],
                TASKS[2],
                TASK_4_MODIFIED,
                TASKS[4],
                TASKS[5],
                TASKS[6],
                TASKS[7],
                TASKS[8],
                TASKS[9],
                TASKS[10],
                TASKS[11]
        );

        int cumulativeBeforeCaseB =
                DeepSeekModelService.getCumulativeCalls();

        CliOptions caseBOptions =
                proposeOptions(
                        input,
                        output
                );

        caseBOptions.setIncremental(true);

        caseBOptions.setModel("mock");

        // 捕获 stderr（验收块走 EngineLog.raw → stderr）
        ByteArrayOutputStream stderrBuffer =
                new ByteArrayOutputStream();

        PrintStream originalSink =
                swapLogSink(stderrBuffer);

        String caseBStdout;

        try {

            caseBStdout =
                    CliTestSupport.captureStdout(
                            () -> new ProposeRunner().run(
                                    caseBOptions
                            )
                    );

        } finally {

            EngineLog.sink(originalSink);
        }

        String caseBStderr =
                stderrBuffer.toString(
                        StandardCharsets.UTF_8
                );

        JsonNode caseB =
                CliTestSupport.parseJson(caseBStdout);

        JsonNode caseBStats =
                caseB.get("stats");

        // ---- 断言 1：只识别任务 4 为改动 ----

        JsonNode rerun =
                caseBStats.get("rerun_task_ids");

        assertEquals(
                1,
                rerun.size(),
                "changed_tasks == [4]"
        );

        assertEquals(
                4,
                rerun.get(0).asInt()
        );

        // ---- 断言 2：只有任务 4 调用了模型 ----

        assertEquals(
                1,
                caseBStats.get("llm_total_calls").asInt(),
                "request_calls == 1"
        );

        assertEquals(
                1,
                caseBStats.get("request_calls").asInt()
        );

        assertEquals(
                1,
                DeepSeekModelService.getCumulativeCalls()
                        - cumulativeBeforeCaseB,
                "Case B：全局累计只 +1（只新增 1 次真实模型调用）"
        );

        assertEquals(
                1,
                caseBStats.get("llm_calls_by_task")
                        .get("4")
                        .asInt(),
                "calls_by_task[4] == 1"
        );

        int otherTasksCalls = 0;

        for (int taskId = 1; taskId <= FULL_TASKS; taskId++) {

            if (taskId == 4) {

                continue;
            }

            otherTasksCalls += caseBStats
                    .get("llm_calls_by_task")
                    .get(String.valueOf(taskId))
                    .asInt();
        }

        assertEquals(
                0,
                otherTasksCalls,
                "sum(calls_by_task[1..3,5..12]) == 0"
        );

        assertEquals(
                0,
                caseBStats.get("others_calls").asInt()
        );

        assertTrue(
                caseBStats.get("others_schedule_unchanged").asBoolean(),
                "其他任务排期应保持不变"
        );

        // ---- 断言 3：真实调用日志只有一条，且带 incremental / timestamp ----

        List<JsonNode> caseBLlmCalls =
                llmCallLog(
                        caseB.get("run_log")
                );

        assertEquals(
                1,
                caseBLlmCalls.size(),
                "本次请求只有 1 条 [LLM CALL] 记录"
        );

        JsonNode call =
                caseBLlmCalls.get(0);

        assertEquals(
                4,
                call.get("task_id").asInt()
        );

        assertEquals(
                "suggest",
                call.get("phase").asText()
        );

        assertEquals(
                1,
                call.get("call_no").asInt()
        );

        assertTrue(
                call.get("incremental").asBoolean(),
                "[LLM CALL] 必须标记 incremental=true"
        );

        assertTrue(
                call.hasNonNull("timestamp")
        );

        String callMessage =
                call.get("message").asText();

        assertTrue(
                callMessage.contains("task_id=4"),
                callMessage
        );

        assertTrue(
                callMessage.contains("incremental=true"),
                callMessage
        );

        // ---- 断言 4：修改前/后任务内容进入结果 ----

        JsonNode textChanges =
                caseBStats.get("task_text_changes");

        assertEquals(
                1,
                textChanges.size()
        );

        assertEquals(
                4,
                textChanges.get(0).get("task_id").asInt()
        );

        assertEquals(
                TASK_4_ORIGINAL_CONTENT,
                textChanges.get(0).get("before").asText(),
                "修改前内容应与任务 4 原文一致"
        );

        assertEquals(
                TASK_4_MODIFIED_CONTENT,
                textChanges.get(0).get("after").asText(),
                "修改后内容应反映 1 小时→2 小时"
        );

        // ---- 断言 5：任务 4 重排为 2 小时槽位（周二 14:00-16:00）----

        List<ScheduleSuggestion> caseBPending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        ScheduleSuggestion taskFour =
                findSuggestion(
                        caseBPending,
                        4
                );

        assertTrue(
                taskFour != null,
                "任务 4 必须重新进入待确认队列（建议 → 校验 → 确认 全流程）"
        );

        assertEquals(
                "2026-08-25",
                taskFour.getDate()
        );

        assertEquals(
                "14:00",
                taskFour.getStartTime()
        );

        assertEquals(
                "16:00",
                taskFour.getEndTime(),
                "2 小时时长必须生效（重新生成的建议按新时长排槽）"
        );

        // ---- 断言 6：其他任务排期与基线逐条一致 ----

        for (int taskId = 1; taskId <= FULL_TASKS; taskId++) {

            if (taskId == 4) {

                continue;
            }

            ScheduleSuggestion after =
                    findSuggestion(
                            caseBPending,
                            taskId
                    );

            assertEquals(
                    joinKey(baselineSchedule.get(taskId)),
                    suggestionKey(after),
                    "任务 " + taskId + " 排期应保持不变"
            );
        }

        // ---- 断言 7：终表更新（其余不变，任务 4 换成新排期）----

        confirmAllPending(
                input,
                output
        );

        CliTestSupport.captureStdout(
                () -> new FinalizeRunner().run(
                        finalizeOptions(
                                input,
                                output
                        )
                )
        );

        Map<Integer, String[]> finalSchedule =
                readFinalSchedule(output);

        assertEquals(
                EXPECTED_PENDING,
                finalSchedule.size()
        );

        for (int taskId = 1; taskId <= FULL_TASKS; taskId++) {

            if (taskId == 4) {

                continue;
            }

            assertEquals(
                    joinKey(baselineSchedule.get(taskId)),
                    joinKey(finalSchedule.get(taskId)),
                    "终表：任务 " + taskId + " 不得变化"
            );
        }

        assertEquals(
                "2026-08-25|14:00|16:00",
                joinKey(finalSchedule.get(4))
        );

        // ---- 断言 8：stderr 验收块 = PASS，且含真实调用行 ----

        assertTrue(
                caseBStderr.contains(
                        "[LLM CALL] task_id=4 | phase=suggest | call_no=1"
                                + " | incremental=true"
                ),
                "验收必须依赖真实调用入口日志行：\n" + caseBStderr
        );

        assertTrue(
                caseBStderr.contains(
                        "增量验收：PASS"
                ),
                "增量重跑验收块应打印 PASS：\n" + caseBStderr
        );

        assertTrue(
                caseBStderr.contains(
                        "其他任务本次新增模型调用：0 次"
                ),
                caseBStderr
        );

        assertTrue(
                caseBStderr.contains(
                        "其他任务排期是否变化：否"
                ),
                caseBStderr
        );
    }

    // ==================================================
    // 辅助
    // ==================================================

    /**
     * 与 data/constraints.json 等价的约束，但把周日开放为 09:00-12:00：
     * 任务 12 明确要求"周日 09:00-12:00 大扫除，仅周日"，与
     * 验收参考（acceptance-run4：任务 12 = 2026-08-30 09:00-12:00）一致。
     */
    private Constraints constraints() {

        Constraints constraints =
                TestFixtures.buildConstraints();

        Map<String, List<List<String>>> hours =
                new LinkedHashMap<>(
                        constraints.getAvailable_hours()
                );

        hours.put(
                "sunday",
                List.of(
                        List.of("09:00", "12:00")
                )
        );

        constraints.setAvailable_hours(
                hours
        );

        return constraints;
    }

    private void writeTasks(
            Path dir,
            String... lines) throws Exception {

        Files.writeString(
                dir.resolve("tasks.txt"),
                String.join(
                        System.lineSeparator(),
                        lines
                ),
                StandardCharsets.UTF_8
        );
    }

    private void writeConstraints(
            Path dir) throws Exception {

        String json =
                new ObjectMapper()
                        .writeValueAsString(
                                constraints()
                        );

        Files.writeString(
                dir.resolve("constraints.json"),
                json,
                StandardCharsets.UTF_8
        );
    }

    private CliOptions proposeOptions(
            Path input,
            Path output) {

        return CliTestSupport.options(
                input,
                output,
                CliOptions.MODE_PROPOSE
        );
    }

    private CliOptions finalizeOptions(
            Path input,
            Path output) {

        return CliTestSupport.options(
                input,
                output,
                CliOptions.MODE_FINALIZE
        );
    }

    private void confirmAllPending(
            Path input,
            Path output) throws Exception {

        List<ScheduleSuggestion> pending =
                CliSupport.readSuggestions(
                        output.resolve("pending.json")
                                .toString()
                );

        List<Decision> decisions =
                new ArrayList<>();

        for (ScheduleSuggestion suggestion : pending) {

            if (suggestion != null) {

                decisions.add(
                        new Decision(
                                suggestion.getTaskId(),
                                "confirmed",
                                "2026-08-25T08:00:00+08:00"
                        )
                );
            }
        }

        CliSupport.writeJsonFile(
                output.toString(),
                CliSupport.DECISIONS_FILE,
                decisions
        );
    }

    /** 读 schedule_final.json → taskId → [date, start, end]（按 task_id 索引）。 */
    private Map<Integer, String[]> readFinalSchedule(
            Path output) throws Exception {

        Path file =
                output.resolve(
                        CliSupport.SCHEDULE_FINAL_FILE
                );

        Map<Integer, String[]> map =
                new LinkedHashMap<>();

        if (!Files.exists(file)) {

            return map;
        }

        JsonNode root =
                new ObjectMapper().readTree(
                        Files.readString(
                                file,
                                StandardCharsets.UTF_8
                        )
                );

        for (JsonNode entry : root) {

            map.put(
                    entry.get("task_id").asInt(),
                    new String[]{
                            entry.get("date").asText(),
                            entry.get("start_time").asText(),
                            entry.get("end_time").asText()
                    }
            );
        }

        return map;
    }

    /** 读 failures.json → taskId → [attribution, evidence]。 */
    private Map<Integer, String[]> readFailureMap(
            Path output) throws Exception {

        Path file =
                output.resolve(
                        CliSupport.FAILURES_FILE
                );

        Map<Integer, String[]> map =
                new LinkedHashMap<>();

        if (!Files.exists(file)) {

            return map;
        }

        JsonNode root =
                new ObjectMapper().readTree(
                        Files.readString(
                                file,
                                StandardCharsets.UTF_8
                        )
                );

        for (JsonNode entry : root) {

            map.put(
                    entry.get("task_id").asInt(),
                    new String[]{
                            entry.get("attribution").asText(),
                            entry.get("evidence").asText()
                    }
            );
        }

        return map;
    }

    private List<JsonNode> llmCallLog(
            JsonNode runLog) {

        List<JsonNode> calls =
                new ArrayList<>();

        if (runLog == null || !runLog.isArray()) {

            return calls;
        }

        for (JsonNode entry : runLog) {

            if ("llm_call".equals(
                    entry.get("point").asText()
            )) {

                calls.add(entry);
            }
        }

        return calls;
    }

    private ScheduleSuggestion findSuggestion(
            List<ScheduleSuggestion> list,
            int taskId) {

        if (list == null) {

            return null;
        }

        for (ScheduleSuggestion suggestion : list) {

            if (suggestion != null &&
                    suggestion.getTaskId() == taskId) {

                return suggestion;
            }
        }

        return null;
    }

    private String suggestionKey(
            ScheduleSuggestion suggestion) {

        if (suggestion == null) {

            return "null";
        }

        return suggestion.getDate()
                + "|"
                + suggestion.getStartTime()
                + "|"
                + suggestion.getEndTime();
    }

    private String joinKey(
            String[] key) {

        if (key == null) {

            return "null";
        }

        return String.join(
                "|",
                key
        );
    }

    private PrintStream swapLogSink(
            ByteArrayOutputStream buffer) {

        PrintStream old =
                new PrintStream(
                        System.err,
                        true,
                        StandardCharsets.UTF_8
                );

        EngineLog.sink(
                new PrintStream(
                        buffer,
                        true,
                        StandardCharsets.UTF_8
                )
        );

        return old;
    }
}
