package com.dsh.planner.service;

import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.validator.ScheduleValidator;

import java.util.List;

/**
 * 失败归因（通用规则，不针对具体 task_id）。
 *
 * 任务书规定 failures.json 的 attribution 只能取三个值：
 *
 * 1. model_error      —— 模型（建议生成器）产出的建议不合规格式，
 *                        例如日期不是 ISO 格式、priority 不在枚举内。
 *
 * 2. input_problem    —— 输入本身矛盾或信息不足。
 *                        这一类在 PlannerEngine 里更早被识别
 *                        （信息不足 / 规则层约束自相矛盾），
 *                        正常不会走到本类。
 *
 * 3. rule_too_strict  —— 建议格式合法，但在可用时段、任务约束、
 *                        同日重叠、每日工时上限的联合作用下
 *                        找不到合法槽位。
 *
 * 判定依据：原始建议（第 1 次尝试的输入）是否通过
 * schema 层基础校验。原始建议格式有问题 → 生成器的错；
 * 格式没问题但排不进去 → 规则过严。
 */
public class FailureAttributor {

    public static final String MODEL_ERROR =
            "model_error";

    public static final String INPUT_PROBLEM =
            "input_problem";

    public static final String RULE_TOO_STRICT =
            "rule_too_strict";

    private final ScheduleValidator validator;


    public FailureAttributor() {

        this.validator =
                new ScheduleValidator();
    }


    /**
     * 对一次失败的任务处理做归因。
     *
     * @param original   第 1 次尝试使用的原始建议
     * @param lastErrors 最后一次尝试产生的错误列表（未使用，
     *                   保留在签名里便于将来接入更细的归因逻辑）
     * @return MODEL_ERROR 或 RULE_TOO_STRICT
     */
    public String attribute(
            ScheduleSuggestion original,
            List<String> lastErrors) {

        if (original == null) {

            return MODEL_ERROR;
        }


        List<String> basicErrors =
                validator.validateBasic(
                        original
                );


        // ==================================================
        // 原始建议连 schema 层基础校验都没过：
        // 建议生成器产出了不合格的结构，归因给生成器。
        // ==================================================

        if (!basicErrors.isEmpty()) {

            return MODEL_ERROR;
        }


        // ==================================================
        // 格式合法但排不进去：
        // 是可用时段 / 任务约束 / 重叠 / 工时上限联合作用的结果。
        // ==================================================

        return RULE_TOO_STRICT;
    }
}
