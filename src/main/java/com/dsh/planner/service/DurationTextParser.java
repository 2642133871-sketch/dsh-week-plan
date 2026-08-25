package com.dsh.planner.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从口语化任务描述中解析任务时长（分钟）。
 *
 * 支持：
 * <ul>
 *   <li>中文数字与阿拉伯数字：一/两/二…九、十、11、2 等；</li>
 *   <li>“个半小时 / 个半 小时”：如“一个半小时”= 90 分钟；</li>
 *   <li>“半小时 / 半个小时”= 30 分钟；</li>
 *   <li>“N 个?小时”：如“两个小时”= 120、“3小时”= 180；</li>
 *   <li>“N 分钟”：如“四十五分钟”= 45。</li>
 * </ul>
 *
 * 解析失败返回 null（调用方按自身默认值处理）。
 */
public final class DurationTextParser {

    private static final String NUM =
            "[0-9一二两三四五六七八九十]+";

    private static final Pattern HALF_HOUR =
            Pattern.compile("(" + NUM + "(?:\\.\\d+)?)\\s*个半\\s*小时");

    private static final Pattern HOURS =
            Pattern.compile("(" + NUM + "(?:\\.\\d+)?)\\s*个?\\s*小时");

    private static final Pattern MINUTES =
            Pattern.compile("(" + NUM + ")\\s*分钟");

    private static final Pattern BARE_HALF_HOUR =
            Pattern.compile("半\\s*个?\\s*小时");

    private DurationTextParser() {
    }

    /**
     * 解析任务描述中的时长。
     *
     * @param content 任务原文
     * @return 时长（分钟）；解析不到返回 null
     */
    public static Integer parseMinutes(String content) {

        if (content == null || content.isBlank()) {
            return null;
        }

        Matcher half = HALF_HOUR.matcher(content);

        if (half.find()) {
            return (int) ((chineseToNumber(half.group(1)) + 0.5) * 60);
        }

        if (BARE_HALF_HOUR.matcher(content).find()) {
            return 30;
        }

        Matcher hours = HOURS.matcher(content);

        if (hours.find()) {
            return (int) (chineseToNumber(hours.group(1)) * 60);
        }

        Matcher minutes = MINUTES.matcher(content);

        if (minutes.find()) {
            return (int) chineseToNumber(minutes.group(1));
        }

        return null;
    }

    /** 中文数字（≤99）或阿拉伯数字 → 数值；例如 两=2、十五=15、四十五=45。 */
    private static double chineseToNumber(String text) {

        if (text.matches("[0-9]+(?:\\.[0-9]+)?")) {
            return Double.parseDouble(text);
        }

        double total = 0;

        double current = 0;

        for (int i = 0; i < text.length(); i++) {

            char ch = text.charAt(i);

            if (ch == '十') {

                total += (current == 0 ? 1 : current) * 10;

                current = 0;

                continue;
            }

            int digit = digitOf(ch);

            if (digit < 0) {
                continue;
            }

            current = digit;
        }

        return total + current;
    }

    private static int digitOf(char ch) {

        switch (ch) {

            case '一':
                return 1;

            case '二':
            case '两':
                return 2;

            case '三':
                return 3;

            case '四':
                return 4;

            case '五':
                return 5;

            case '六':
                return 6;

            case '七':
                return 7;

            case '八':
                return 8;

            case '九':
                return 9;

            default:
                return -1;
        }
    }
}
