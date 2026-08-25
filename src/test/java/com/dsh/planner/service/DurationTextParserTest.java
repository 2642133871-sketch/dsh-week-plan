package com.dsh.planner.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * DurationTextParser 时长解析测试（中文/阿拉伯数字、半小时、个半小时、分钟）。
 */
public class DurationTextParserTest {

    @Test
    void parsesChineseHours() {

        assertEquals(
                60,
                DurationTextParser.parseMinutes("锻炼一个小时")
        );

        assertEquals(
                120,
                DurationTextParser.parseMinutes("这周想去一次健身,两个小时,最好安排在工作日午休之后。")
        );

        assertEquals(
                180,
                DurationTextParser.parseMinutes("三个小时")
        );

        assertEquals(
                120,
                DurationTextParser.parseMinutes("两小时左右")
        );
    }

    @Test
    void parsesHalfHours() {

        assertEquals(
                90,
                DurationTextParser.parseMinutes("一个半小时")
        );

        assertEquals(
                30,
                DurationTextParser.parseMinutes("半个小时就够")
        );

        assertEquals(
                30,
                DurationTextParser.parseMinutes("半小时")
        );
    }

    @Test
    void parsesMinutesAndArabic() {

        assertEquals(
                45,
                DurationTextParser.parseMinutes("四十五分钟")
        );

        assertEquals(
                90,
                DurationTextParser.parseMinutes("1.5小时")
        );

        assertEquals(
                180,
                DurationTextParser.parseMinutes("3小时")
        );
    }

    @Test
    void returnsNullWhenNoDuration() {

        assertNull(
                DurationTextParser.parseMinutes("抽空学下英语。")
        );

        assertNull(
                DurationTextParser.parseMinutes("")
        );
    }
}
