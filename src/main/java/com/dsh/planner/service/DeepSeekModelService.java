package com.dsh.planner.service;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * DeepSeek 模型服务：把口语化待办转成符合 schema 的排期建议。
 *
 * <p>调用粒度是<b>单任务</b>：{@link #generateOne} / {@link #fixOne}
 * 每次只为某一个 task_id 组装 prompt 并调用模型。每次<b>真正发生</b>
 * 的模型调用都在统一入口 {@link #callModel} 打点：</p>
 *
 * <pre>[LLM CALL] task_id=4 | phase=suggest | call_no=1</pre>
 *
 * <p>日志来自真实的调用点（{@link ModelCaller#call} 返回之后、解析之前），
 * 不是按任务数量推算的假计数；确认等不调用模型的阶段不会产生
 * [LLM CALL] 行。每条记录包含 task_id / phase / call_no / incremental
 * （是否增量重跑调用）/ timestamp；本次请求调用统计（按 task_id 的次数、
 * 总次数、逐条日志）通过 {@link #getCallsByTask()} / {@link #getTotalCalls()} /
 * {@link #getCallLog()} 对外暴露，JVM 级累计通过
 * {@link #getCumulativeCalls()} 暴露，供验收输出「模型调用统计」块。</p>
 *
 * <p>调用口 {@link ModelCaller} 可注入：生产走 HTTP（{@link #httpCaller}），
 * 测试与离线验收用假实现（{@link #fromMock()} 注入 {@link MockModelCaller}，
 * 不联网、确定性，但仍经过同一个真实调用入口）。</p>
 *
 * <p>环境变量（{@link #fromEnv()}）：</p>
 * <ul>
 *   <li>DEEPSEEK_API_KEY   必填（未设置则 fromEnv 抛异常，由上层回退规则引擎）</li>
 *   <li>DEEPSEEK_BASE_URL  默认 https://api.deepseek.com</li>
 *   <li>DEEPSEEK_MODEL     默认 deepseek-chat</li>
 * </ul>
 */
public class DeepSeekModelService {

    /** 可注入的模型调用口（测试 / mock 用假实现替换 HTTP）。 */
    public interface ModelCaller {
        /**
         * @param systemPrompt 系统提示（角色与输出约束）
         * @param userPrompt   用户提示（任务/约束/已占用时段/上轮建议与错误）
         * @return 模型回复的 message.content 原文
         */
        String call(String systemPrompt, String userPrompt) throws Exception;
    }

    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com";

    public static final String DEFAULT_MODEL = "deepseek-chat";

    private static final String SYSTEM_PROMPT =
            "你是排期助手。把用户给的口语化待办任务与本周时间约束，"
                    + "转换为排期建议 JSON。规则：\n"
                    + "1. 输出必须是 JSON，根为 {\"suggestions\": [...]}，除 JSON 外不输出任何文字；\n"
                    + "2. 数组元素字段：task_id(整数，与输入任务编号一致)、date(yyyy-MM-dd)、"
                    + "start_time(HH:mm)、end_time(HH:mm)、priority(只能是 高/中/低)、"
                    + "reason(不少于 10 个字符的中文说明)；\n"
                    + "3. 只为提示里的那一个任务输出建议（一条）；\n"
                    + "4. 任务必须完整落在当天可用时间段内，不跨时段拆分；"
                    + "不得与「当前已占用时段」里的安排时间重叠，"
                    + "且当天总时长不得超过每日上限；\n"
                    + "5. 优先遵循任务里明确的日期、时段偏好（如“周三下午”“周二中午之前”）；"
                    + "缺少日期或时长信息的任务输出空数组 {\"suggestions\": []}；\n"
                    + "6. 若用户说“最好三点开始”这类偏好，可按偏好对齐。";

    private final ModelCaller caller;

    private final ObjectMapper mapper = new ObjectMapper();

    /** 本次服务实例的模型调用统计（每次 run 新建实例 → 统计天然按次隔离）。 */
    private final CallStats stats = new CallStats();

    /** 当前运行是否为增量重跑（由 ModelScheduleFlow 标记）。 */
    private boolean incrementalRun = false;

    /** 增量重跑的任务编号集合；null 表示本次运行的所有调用都算增量。 */
    private Set<Integer> incrementalTaskIds = null;

    public DeepSeekModelService(ModelCaller caller) {
        if (caller == null) {
            throw new IllegalArgumentException("caller 不能为空");
        }
        this.caller = caller;
    }

    /** 从环境变量构造真实 DeepSeek 服务；缺少 API key 抛异常（由上层回退）。 */
    public static DeepSeekModelService fromEnv() {
        String apiKey = System.getenv("DEEPSEEK_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "DEEPSEEK_API_KEY 未设置，无法启用 DeepSeek 模型模式"
            );
        }
        String baseUrl = firstNonBlank(
                System.getenv("DEEPSEEK_BASE_URL"),
                DEFAULT_BASE_URL
        );
        String model = firstNonBlank(
                System.getenv("DEEPSEEK_MODEL"),
                DEFAULT_MODEL
        );
        return new DeepSeekModelService(
                httpCaller(apiKey, baseUrl, model)
        );
    }

    /**
     * 离线 mock：用确定性的 {@link MockModelCaller} 充当模型调用方。
     *
     * 调用仍然经过 {@link #callModel} 真实入口（[LLM CALL] 日志与
     * 调用统计照常生效），只是不联网——用于验收录制与离线演示。
     */
    public static DeepSeekModelService fromMock() {
        return new DeepSeekModelService(
                new MockModelCaller()
        );
    }

    /**
     * 标记本次运行的增量上下文：之后每次真实调用都会在
     * [LLM CALL] 日志与 run_log 里记录 {@code incremental} 标记。
     *
     * @param incremental 是否为增量重跑运行
     * @param taskIds     增量重跑任务编号；null = 本次运行的所有调用都算增量
     */
    public void markIncrementalRun(
            boolean incremental,
            Set<Integer> taskIds) {

        this.incrementalRun =
                incremental;

        this.incrementalTaskIds =
                taskIds;
    }

    // ==================================================
    // 单任务调用（模型流程的唯一入口）
    // ==================================================

    /**
     * 为单个任务生成排期建议（一次模型调用）。
     *
     * @param task     目标任务
     * @param constraints 时间约束
     * @param occupied 当前已占用时段（锁定/已接受安排），
     *                 模型应避免与其重叠或超日工时；可为空
     * @return 模型输出的建议数组（可能为空数组 = 模型无法排期）
     */
    public List<ScheduleSuggestion> generateOne(
            Task task,
            Constraints constraints,
            List<ScheduleSuggestion> occupied) throws Exception {

        return callModel(
                task.getTaskId(),
                "suggest",
                buildSingleContext(
                        task,
                        constraints,
                        null,
                        null,
                        occupied
                )
        );
    }

    /**
     * 错误回灌修正：把上一轮建议与校验错误喂回模型（一次模型调用）。
     */
    public List<ScheduleSuggestion> fixOne(
            Task task,
            Constraints constraints,
            ScheduleSuggestion previous,
            List<String> errors,
            List<ScheduleSuggestion> occupied) throws Exception {

        return callModel(
                task.getTaskId(),
                "fix",
                buildSingleContext(
                        task,
                        constraints,
                        previous,
                        errors,
                        occupied
                )
        );
    }

    // ==================================================
    // 调用统计
    // ==================================================

    /** 按 task_id 的真实模型调用次数（副本）。 */
    public Map<Integer, Integer> getCallsByTask() {
        return stats.byTaskCopy();
    }

    /** 本次实例的真实模型调用总次数。 */
    public int getTotalCalls() {
        return stats.total;
    }

    /** 逐条 [LLM CALL] 日志（point=llm_call，含 task_id/phase/call_no）。 */
    public List<Map<String, Object>> getCallLog() {
        return stats.logCopy();
    }

    /** 已打点的调用条数（增量拉取用）。 */
    public int getCallLogCount() {
        return stats.log.size();
    }

    /**
     * JVM / session 全局累计的真实模型调用次数（跨请求累计）。
     *
     * <p>与 {@link #getTotalCalls()}（本次请求）的区别：
     * 本次请求的次数按实例隔离、每次 run 重新开始；
     * 全局累计只在真正发生调用时递增，用于区分
     * "本次 1 次" 与 "历史累计 N 次"。</p>
     */
    public static int getCumulativeCalls() {
        return CallStats.cumulativeTotal();
    }

    // ==================================================
    // 内部：真实调用入口（打点在此，不在业务层）
    // ==================================================

    /**
     * 真实模型调用统一入口：
     * 1. 调用 {@link ModelCaller#call}（真实 HTTP / mock）；
     * 2. 调用发生之后立刻打点 [LLM CALL] 并累计统计；
     * 3. 解析返回内容。
     *
     * 任何一次真实调用都会留下一条按 task_id 归属的日志；
     * 解析失败也算一次真实调用（调用已经发生）。
     */
    private List<ScheduleSuggestion> callModel(
            int taskId,
            String phase,
            String userPrompt) throws Exception {

        String content =
                caller.call(SYSTEM_PROMPT, userPrompt);

        stats.record(
                taskId,
                phase,
                isIncrementalCall(taskId)
        );

        return parseSuggestions(content);
    }

    /** 本次调用是否属于增量重跑（按运行标记与任务集合判定）。 */
    private boolean isIncrementalCall(
            int taskId) {

        if (!incrementalRun) {

            return false;
        }

        return incrementalTaskIds == null
                || incrementalTaskIds.contains(
                taskId
        );
    }

    /** 真实 HTTP 调用器（DeepSeek Chat Completions）。 */
    public static ModelCaller httpCaller(
            String apiKey,
            String baseUrl,
            String model) {

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();

        String endpoint = baseUrl.replaceAll("/+$", "") + "/chat/completions";

        return (systemPrompt, userPrompt) -> {

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("temperature", 0.0);
            payload.put("stream", false);
            payload.put("response_format", Map.of("type", "json_object"));

            List<Map<String, String>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content", systemPrompt));
            messages.add(Map.of("role", "user", "content", userPrompt));
            payload.put("messages", messages);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(60))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            new ObjectMapper().writeValueAsString(payload)
                    ))
                    .build();

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() != 200) {
                throw new RuntimeException(
                        "DeepSeek API HTTP " + response.statusCode()
                                + ": " + truncate(response.body(), 300)
                );
            }

            return extractContent(response.body());
        };
    }

    // ==================================================
    // 内部：单任务 prompt 组装 / 解析 / HTTP 工具
    // ==================================================

    /**
     * 组装单任务 prompt。分节标记被 mock 与模型共用：
     * 「## 本周时间约束」下一段是 constraints JSON，
     * 「## 当前已占用时段」下一段是 {"occupied":[...]}。
     */
    private String buildSingleContext(
            Task task,
            Constraints constraints,
            ScheduleSuggestion previous,
            List<String> errors,
            List<ScheduleSuggestion> occupied) {

        StringBuilder sb = new StringBuilder();

        sb.append("## 待办任务（编号. 描述）\n");
        sb.append(task.getTaskId())
                .append(". ")
                .append(task.getContent())
                .append("\n");

        sb.append("\n## 本周时间约束\n");
        try {
            sb.append(new JsonService().toJson(constraints));
        } catch (Exception e) {
            sb.append("constraints 序列化失败：")
                    .append(e.getMessage());
        }

        sb.append("\n\n## 当前已占用时段（不得与这些安排时间重叠，"
                + "同一天总时长不得超每日上限）\n");
        try {
            sb.append(mapper.writeValueAsString(
                    Map.of(
                            "occupied",
                            occupied == null
                                    ? List.of()
                                    : occupied
                    )
            ));
        } catch (Exception e) {
            sb.append("{\"occupied\":[]}");
        }

        if (previous != null) {
            sb.append("\n\n## 上一轮排期建议（需修正）\n");
            try {
                sb.append(mapper.writeValueAsString(
                        Map.of("suggestions", List.of(previous))
                ));
            } catch (Exception e) {
                sb.append("建议序列化失败：")
                        .append(e.getMessage());
            }
        }

        if (errors != null && !errors.isEmpty()) {
            sb.append("\n\n## 上一轮的校验错误（必须全部修正）\n");
            for (String error : errors) {
                sb.append("- ").append(error).append("\n");
            }
            sb.append("请修正有问题的条目，输出仍只覆盖该任务编号。\n");
        }

        return sb.toString();
    }

    /**
     * 解析模型输出的建议数组。
     *
     * 兼容三种形态：根为 {"suggestions":[...]}、
     * 根直接是 [...]、以及被 ```json ... ``` 包裹的文本。
     */
    private List<ScheduleSuggestion> parseSuggestions(
            String content) throws Exception {

        if (content == null || content.isBlank()) {
            throw new RuntimeException("模型返回内容为空");
        }

        String trimmed = content.trim();

        if (trimmed.startsWith("```")) {
            trimmed = trimmed
                    .replaceFirst("^```(?:json)?\\s*", "")
                    .replaceFirst("\\s*```$", "");
        }

        JsonNode root = mapper.readTree(trimmed);

        JsonNode array = root.isArray()
                ? root
                : root.get("suggestions");

        if (array == null || !array.isArray()) {
            throw new RuntimeException(
                    "模型返回的 JSON 缺少 suggestions 数组"
            );
        }

        List<ScheduleSuggestion> suggestions = new ArrayList<>();

        for (JsonNode node : array) {
            ScheduleSuggestion suggestion = mapper.treeToValue(
                    node,
                    ScheduleSuggestion.class
            );
            if (suggestion != null) {
                suggestions.add(suggestion);
            }
        }

        return suggestions;
    }

    private static String extractContent(String body) throws Exception {

        JsonNode root = new ObjectMapper().readTree(body);
        JsonNode choices = root.get("choices");

        if (choices == null || !choices.isArray() || choices.isEmpty()) {
            throw new RuntimeException("DeepSeek 响应缺少 choices");
        }

        JsonNode content = choices.get(0)
                .path("message")
                .path("content");

        if (content.isMissingNode()) {
            throw new RuntimeException("DeepSeek 响应缺少 message.content");
        }

        return content.asText();
    }

    private static String firstNonBlank(String value, String fallback) {

        return value == null || value.isBlank()
                ? fallback
                : value;
    }

    private static String truncate(String text, int max) {

        if (text == null) {
            return "";
        }

        return text.length() <= max
                ? text
                : text.substring(0, max) + "…";
    }

    // ==================================================
    // 调用统计
    // ==================================================

    private static final class CallStats {

        private static final DateTimeFormatter TS_FORMAT =
                DateTimeFormatter.ISO_OFFSET_DATE_TIME;

        /** JVM（session）级累计：所有请求真实发生的模型调用总数。 */
        private static final AtomicInteger CUMULATIVE_TOTAL =
                new AtomicInteger(0);

        private int seq = 0;

        private int total = 0;

        private final Map<Integer, Integer> byTask =
                new LinkedHashMap<>();

        private final List<Map<String, Object>> log =
                new ArrayList<>();

        static int cumulativeTotal() {

            return CUMULATIVE_TOTAL.get();
        }

        void record(
                int taskId,
                String phase,
                boolean incremental) {

            seq++;

            total++;

            CUMULATIVE_TOTAL.incrementAndGet();

            byTask.merge(
                    taskId,
                    1,
                    Integer::sum
            );

            String timestamp =
                    OffsetDateTime.now().format(TS_FORMAT);

            String message =
                    "[LLM CALL] task_id="
                            + taskId
                            + " | phase="
                            + phase
                            + " | call_no="
                            + seq
                            + " | incremental="
                            + (incremental ? "true" : "false")
                            + " | ts="
                            + timestamp;

            EngineLog.raw(message);

            Map<String, Object> entry =
                    new LinkedHashMap<>();

            entry.put("point", "llm_call");
            entry.put("task_id", taskId);
            entry.put("phase", phase);
            entry.put("call_no", seq);
            entry.put("incremental", incremental);
            entry.put("timestamp", timestamp);
            entry.put("message", message);

            log.add(entry);
        }

        Map<Integer, Integer> byTaskCopy() {
            return new LinkedHashMap<>(byTask);
        }

        List<Map<String, Object>> logCopy() {
            return new ArrayList<>(log);
        }
    }
}
