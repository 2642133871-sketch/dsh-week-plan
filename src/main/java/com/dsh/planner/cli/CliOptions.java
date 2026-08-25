package com.dsh.planner.cli;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 命令行参数。
 *
 * 运行模式（--mode）：
 *
 * - interactive  默认。原控制台交互流程（生成 → 校验 → 重试 → 逐条 y/n → 写文件）
 * - propose      两阶段之一：生成待确认队列 pending.json + failures.json，不写终表
 * - finalize     两阶段之二：按 decisions.json 把 confirmed 写入 schedule_final.json
 * - validate     校验模型给出的建议 JSON，输出逐条错误与归因（错误回灌模型）
 * - commit       模型流程收尾：再校验建议，按 decisions 写入终表，失败归因守恒
 */
public class CliOptions {

    public static final String MODE_INTERACTIVE =
            "interactive";

    public static final String MODE_PROPOSE =
            "propose";

    public static final String MODE_FINALIZE =
            "finalize";

    public static final String MODE_VALIDATE =
            "validate";

    public static final String MODE_COMMIT =
            "commit";

    private String mode = MODE_INTERACTIVE;

    private String inputDir = "data";

    private String outputDir = ".";

    private boolean autoConfirm = false;

    private boolean jsonStdout = false;

    private boolean quiet = false;

    /**
     * propose 模式：对比 tasks_snapshot.json 自动找出改动的任务。
     */
    private boolean incremental = false;

    /**
     * 建议生成来源：null = 规则生成器（默认）；
     * "deepseek" = DeepSeek 模型（生成 + 校验错误回灌，最多 3 轮），
     * 需要 DEEPSEEK_API_KEY，失败自动回退规则生成器。
     */
    private String model = null;

    /**
     * propose 模式：显式指定只重跑的任务编号。
     */
    private final Set<Integer> onlyTaskIds =
            new LinkedHashSet<>();

    /**
     * validate / commit 模式：模型建议 JSON 文件。
     */
    private String suggestionsFile = null;

    /**
     * finalize / commit 模式：用户决定 JSON 文件。
     */
    private String decisionsFile = null;

    /**
     * propose / finalize 模式：待确认队列文件。
     */
    private String pendingFile = null;

    public static CliOptions parse(String[] args) {

        CliOptions options = new CliOptions();

        if (args == null) {
            return options;
        }

        for (int i = 0; i < args.length; i++) {

            switch (args[i]) {

                case "--mode" -> {
                    if (i + 1 < args.length) {
                        options.mode = args[++i];
                    }
                }

                case "--input-dir" -> {
                    if (i + 1 < args.length) {
                        options.inputDir = args[++i];
                    }
                }

                case "--output-dir" -> {
                    if (i + 1 < args.length) {
                        options.outputDir = args[++i];
                    }
                }

                case "--suggestions-file" -> {
                    if (i + 1 < args.length) {
                        options.suggestionsFile = args[++i];
                    }
                }

                case "--decisions-file" -> {
                    if (i + 1 < args.length) {
                        options.decisionsFile = args[++i];
                    }
                }

                case "--pending-file" -> {
                    if (i + 1 < args.length) {
                        options.pendingFile = args[++i];
                    }
                }

                case "--only-task-ids" -> {
                    if (i + 1 < args.length) {

                        String csv = args[++i];

                        for (String part :
                                csv.split(",")) {

                            part = part.trim();

                            if (part.isEmpty()) {
                                continue;
                            }

                            try {

                                options.onlyTaskIds.add(
                                        Integer.parseInt(
                                                part
                                        )
                                );

                            } catch (
                                    NumberFormatException ignored) {
                                // 非法编号跳过
                            }
                        }
                    }
                }

                case "--auto-confirm" ->
                        options.autoConfirm = true;

                case "--incremental" ->
                        options.incremental = true;

                case "--model" -> {
                    if (i + 1 < args.length) {
                        options.model = args[++i];
                    }
                }

                case "--json-stdout" ->
                        options.jsonStdout = true;

                case "--quiet" ->
                        options.quiet = true;

                default -> {
                    /* 忽略未知参数 */
                }
            }
        }

        return options;
    }

    public String getMode() {
        return mode;
    }

    public String getInputDir() {
        return inputDir;
    }

    public String getOutputDir() {
        return outputDir;
    }

    public boolean isAutoConfirm() {
        return autoConfirm;
    }

    public boolean isJsonStdout() {
        return jsonStdout;
    }

    public boolean isQuiet() {
        return quiet;
    }

    public boolean isIncremental() {
        return incremental;
    }

    public String getModel() {
        return model;
    }

    /** 是否启用 DeepSeek 模型模式（仅认 deepseek，其他取值忽略）。 */
    public boolean isModelMode() {
        return "deepseek".equalsIgnoreCase(model);
    }

    /**
     * 是否启用离线 mock 模型模式：确定性假模型，仍走真实调用入口
     * （[LLM CALL] 日志与调用统计同源），用于验收录制与离线演示。
     */
    public boolean isMockModelMode() {
        return "mock".equalsIgnoreCase(model);
    }

    public Set<Integer> getOnlyTaskIds() {
        return onlyTaskIds;
    }

    public String getSuggestionsFile() {
        return suggestionsFile;
    }

    public String getDecisionsFile() {
        return decisionsFile;
    }

    public String getPendingFile() {
        return pendingFile;
    }

    // ==================================================
    // 测试 / 编程式构造用 setter
    // ==================================================

    public void setMode(String mode) {
        this.mode = mode;
    }

    public void setInputDir(String inputDir) {
        this.inputDir = inputDir;
    }

    public void setOutputDir(String outputDir) {
        this.outputDir = outputDir;
    }

    public void setAutoConfirm(boolean autoConfirm) {
        this.autoConfirm = autoConfirm;
    }

    public void setJsonStdout(boolean jsonStdout) {
        this.jsonStdout = jsonStdout;
    }

    public void setQuiet(boolean quiet) {
        this.quiet = quiet;
    }

    public void setIncremental(boolean incremental) {
        this.incremental = incremental;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public void setSuggestionsFile(String suggestionsFile) {
        this.suggestionsFile = suggestionsFile;
    }

    public void setDecisionsFile(String decisionsFile) {
        this.decisionsFile = decisionsFile;
    }

    public void setPendingFile(String pendingFile) {
        this.pendingFile = pendingFile;
    }
}
