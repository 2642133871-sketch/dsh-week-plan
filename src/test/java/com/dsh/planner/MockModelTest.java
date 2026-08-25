package com.dsh.planner;

import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.service.MockModelService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * MockModelService 单元测试。
 *
 * 模拟层当前不在主流程中使用（正式建议由
 * ScheduleSuggestionGenerator 生成），
 * 这里只验证模拟样本本身结构完整，
 * 供将来接入真实模型 API 时对照。
 */
public class MockModelTest {

    @Test
    void generatesTwelveSuggestions() {

        MockModelService modelService =
                new MockModelService();

        List<ScheduleSuggestion> suggestions =
                modelService.generateSuggestions();

        assertNotNull(
                suggestions
        );

        assertEquals(
                12,
                suggestions.size(),
                "模拟样本应包含 12 条建议"
        );
    }

    @Test
    void allSuggestionsHaveTaskId() {

        MockModelService modelService =
                new MockModelService();

        List<ScheduleSuggestion> suggestions =
                modelService.generateSuggestions();

        for (int i = 0;
             i < suggestions.size();
             i++) {

            ScheduleSuggestion suggestion =
                    suggestions.get(i);

            assertNotNull(
                    suggestion,
                    "第 " + i + " 条建议不能为空"
            );

            assertEquals(
                    i + 1,
                    suggestion.getTaskId(),
                    "第 " + i + " 条建议的 task_id 应为 "
                            + (i + 1)
            );
        }
    }
}
