package com.dsh.planner.service;

import java.io.PrintStream;

/**
 * 引擎统一的控制台日志出口。
 *
 * 约定：
 *
 * 1. 日志只写 stderr，stdout 保持纯净（--json-stdout 模式下 stdout
 *    只允许出现一行 JSON，任何 print 进 stdout 都会破坏解析）。
 *
 * 2. 行首固定前缀 [dsh-week-plan]，便于在 DSH 控制台日志里检索：
 *
 *    - retry       「校验失败触发重试」节点
 *    - decision    「用户确认/拒绝」节点（finalize / commit 处理 decisions）
 *    - incremental 「单条增量重跑」节点（propose --incremental）
 *    - summary     每次处理结束的汇总（含总调用次数）
 *
 * 3. 每条日志同时进入引擎 JSON 结果的 run_log 数组——
 *    浏览器周视图（状态提示）与录屏画面以 UTF-8 为准，
 *    控制台在 GBK 代码页下中文可能乱码，数字与 ASCII 前缀不受影响。
 */
public final class EngineLog {

    private static PrintStream sink = System.err;

    private EngineLog() {
    }

    /** 替换日志出口（测试静默用）。 */
    public static void sink(PrintStream out) {
        sink = out == null ? System.err : out;
    }

    public static void log(String message) {
        if (message == null) {
            return;
        }
        sink.println("[dsh-week-plan] " + message);
    }

    /**
     * 不带前缀的原始日志行（仍走 stderr）。
     *
     * 用于验收要求固定格式的埋点行，例如：
     * {@code [LLM CALL] task_id=4 | phase=suggest | call_no=1}、
     * {@code [VALIDATE] task_id=4}、{@code [CONFIRM] task_id=4}
     * 以及 "========== 模型调用统计 ==========" 等统计块。
     */
    public static void raw(String message) {
        if (message == null) {
            return;
        }
        sink.println(message);
    }
}
