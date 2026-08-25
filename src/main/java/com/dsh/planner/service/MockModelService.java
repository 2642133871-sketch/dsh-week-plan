package com.dsh.planner.service;

import com.dsh.planner.model.ScheduleSuggestion;

import java.util.ArrayList;
import java.util.List;

/**
 * 模拟层：硬编码的模型建议样本。
 *
 * 当前主流程不使用本类——正式建议由
 * {@link ScheduleSuggestionGenerator} 基于规则生成。
 * 保留它是为了后续接入真实模型 API 时
 * 有一个可以直接替换的挂点：
 * 把 Main 里的生成器换成模型客户端即可，
 * 其余校验 / 重试 / 确认流程不变。
 */
public class MockModelService {

    /**
     * 模拟 AI 模型生成排期建议
     *
     * 注意：
     * 现在不真正调用 DeepSeek。
     * 我们先把整个排期流程跑通。
     */
    public List<ScheduleSuggestion> generateSuggestions() {

        List<ScheduleSuggestion> suggestions = new ArrayList<>();

        // 任务1：周三下午3点，约1.5小时
        suggestions.add(new ScheduleSuggestion(
                1,
                "2026-08-26",
                "15:00",
                "16:30",
                "高",
                "周三下午三点开始，符合用户明确要求"
        ));

        // 任务2：给客户报价，2小时
        suggestions.add(new ScheduleSuggestion(
                2,
                "2026-08-24",
                "09:00",
                "11:00",
                "高",
                "报价需要周一中午前发出，因此安排在周一上午"
        ));

        // 任务3：周报，1小时
        suggestions.add(new ScheduleSuggestion(
                3,
                "2026-08-28",
                "09:00",
                "10:00",
                "高",
                "周五下班前需要提交，因此安排在周五上午"
        ));

        // 任务4：健身，1小时
        suggestions.add(new ScheduleSuggestion(
                4,
                "2026-08-24",
                "14:00",
                "15:00",
                "低",
                "安排在工作日午休后，时间完整且不影响上午工作"
        ));

        // 任务5：学习新框架，3小时
        suggestions.add(new ScheduleSuggestion(
                5,
                "2026-08-25",
                "09:00",
                "12:00",
                "中",
                "需要连续三个小时，因此安排在周二上午"
        ));

        // 任务6：帮同事看合同，30分钟
        suggestions.add(new ScheduleSuggestion(
                6,
                "2026-08-25",
                "14:00",
                "14:30",
                "中",
                "半小时即可完成，安排在周二下午"
        ));

        // 任务7：季度报销，45分钟
        suggestions.add(new ScheduleSuggestion(
                7,
                "2026-08-27",
                "09:00",
                "09:45",
                "高",
                "财务说明周五之前收，因此提前处理"
        ));

        // 任务8：整理书房，2小时
        suggestions.add(new ScheduleSuggestion(
                8,
                "2026-08-29",
                "10:00",
                "12:00",
                "低",
                "用户明确要求周六上午安排"
        ));

        // 任务9：学英语，1小时
        suggestions.add(new ScheduleSuggestion(
                9,
                "2026-08-27",
                "14:00",
                "15:00",
                "低",
                "没有明确截止时间，因此安排到普通空闲时间"
        ));

        // 任务10：准备妈妈生日，暂定30分钟
        suggestions.add(new ScheduleSuggestion(
                10,
                "2026-08-28",
                "10:00",
                "10:30",
                "中",
                "生日临近，提前准备"
        ));

        /*
         * 任务11故意安排一个有问题的建议。
         *
         * 原任务：
         * 周三必须交方案，但是素材周四才能拿到。
         *
         * 因此这个任务实际上无法满足截止条件。
         * 后面的 Validator / Engine 应该识别这个问题。
         */
        suggestions.add(new ScheduleSuggestion(
                11,
                "2026-08-30",
                "14:00",
                "17:00",
                "高",
                "等待周四素材后整理方案"
        ));

        /*
         * 任务12故意安排在周日。
         *
         * 但是 constraints.json：
         *
         * Sunday = []
         *
         * 所以后面的 Validator 应该拒绝它。
         */
        suggestions.add(new ScheduleSuggestion(
                12,
                "2026-08-30",
                "09:00",
                "12:00",
                "中",
                "用户明确要求周日上午完成大扫除"
        ));

        return suggestions;
    }
}