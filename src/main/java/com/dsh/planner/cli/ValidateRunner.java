package com.dsh.planner.cli;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.dsh.planner.service.FailureAttributor;
import com.dsh.planner.service.PlannerEngine;
import com.dsh.planner.service.ScheduleService;
import com.dsh.planner.validator.InputInspectionValidator;
import com.dsh.planner.validator.ScheduleValidator;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 校验模型给出的建议 JSON（模型流程）。
 *
 * 对应任务书「模型按 schema 出建议」+「校验失败喂回模型」：
 * DSH 中的大模型直接按 schedule_schema.json 产出建议数组，
 * 调用本模式校验；引擎返回逐条错误与归因，模型拿到错误后
 * 修正建议重新生成（模型侧最多重试 3 次，由 agent 循环控制）。
 *
 * 输出（stdout JSON）：
 * {
 *   phase: "validate",
 *   ok: boolean,
 *   errors: [{task_id, attribution, messages: []}],
 *   global_errors: [ ...重叠 / 日工时... ],
 *   stats: {total, invalid}
 * }
 */
public class ValidateRunner implements ModeRunner {

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public void run(CliOptions options) {

        Constraints constraints =
                CliSupport.readConstraints(options);

        List<Task> tasks =
                CliSupport.readTasks(options);

        Map<Integer, String> taskTexts =
                CliSupport.taskTexts(tasks);

        List<ScheduleSuggestion> suggestions;

        if (options.getSuggestionsFile() == null ||
                options.getSuggestionsFile().isBlank()) {

            var error =
                    mapper.createObjectNode();

            error.put(
                    "phase",
                    "validate"
            );

            error.put(
                    "ok",
                    false
            );

            error.put(
                    "message",
                    "缺少 --suggestions-file 参数：请提供模型建议 JSON 文件。"
            );

            error.putArray("errors");

            error.putArray("global_errors");

            CliSupport.printStdoutJson(
                    error,
                    System.out
            );

            return;
        }

        suggestions =
                CliSupport.readSuggestions(
                        options.getSuggestionsFile()
                );

        ScheduleService scheduleService =
                new ScheduleService();

        ScheduleValidator validator =
                new ScheduleValidator();

        PlannerEngine engine =
                new PlannerEngine();

        InputInspectionValidator inputInspection =
                new InputInspectionValidator();

        // ==================================================
        // 逐条校验
        // ==================================================

        List<Map<String, Object>> errors =
                new ArrayList<>();

        int invalidCount = 0;

        for (ScheduleSuggestion suggestion :
                suggestions) {

            if (suggestion == null) {
                continue;
            }

            List<String> messages =
                    new ArrayList<>();

            List<String> basicErrors =
                    validator.validateBasic(
                            suggestion
                    );

            List<String> infoErrors =
                    inputInspection.validate(
                            suggestion
                    );

            String attribution =
                    FailureAttributor.RULE_TOO_STRICT;

            // 信息不足：让模型补充日期/时间
            if (!infoErrors.isEmpty()) {

                messages.addAll(infoErrors);
                attribution =
                        FailureAttributor.INPUT_PROBLEM;

            } else if (!basicErrors.isEmpty()) {

                messages.addAll(basicErrors);
                attribution =
                        FailureAttributor.MODEL_ERROR;

            } else {

                // 格式合法：available_hours + 规则层
                messages.addAll(
                        scheduleService
                                .validateSuggestion(
                                        suggestion,
                                        constraints
                                )
                );

                messages.addAll(
                        engine.validateRuleLayer(
                                suggestion,
                                constraints
                        )
                );

                if (engine.isTaskConstraintImpossible(
                        suggestion,
                        constraints
                )) {

                    attribution =
                            FailureAttributor
                                    .INPUT_PROBLEM;
                }
            }

            if (!messages.isEmpty()) {

                invalidCount++;

                Map<String, Object> entry =
                        new LinkedHashMap<>();

                entry.put(
                        "task_id",
                        suggestion.getTaskId()
                );

                entry.put(
                        "attribution",
                        attribution
                );

                entry.put(
                        "messages",
                        new ArrayList<>(messages)
                );

                entry.put(
                        "evidence",
                        taskTexts.getOrDefault(
                                suggestion.getTaskId(),
                                "无法定位导致失败的原始任务描述。"
                        )
                );

                errors.add(entry);
            }
        }

        // ==================================================
        // 全局检查：重叠 / 每日工时
        // ==================================================

        List<ScheduleSuggestion> complete =
                new ArrayList<>();

        for (ScheduleSuggestion suggestion :
                suggestions) {

            if (suggestion == null) {
                continue;
            }

            if (suggestion.getDate() != null &&
                    !suggestion.getDate().isBlank() &&
                    suggestion.getStartTime() != null &&
                    !suggestion.getStartTime().isBlank() &&
                    suggestion.getEndTime() != null &&
                    !suggestion.getEndTime().isBlank()) {

                complete.add(suggestion);
            }
        }

        List<String> globalErrors =
                new ArrayList<>();

        globalErrors.addAll(
                validator.validateNoOverlap(
                        complete
                )
        );

        globalErrors.addAll(
                validator.validateDailyWorkLimit(
                        complete,
                        constraints
                )
        );

        boolean ok =
                errors.isEmpty()
                        &&
                        globalErrors.isEmpty();

        // ==================================================
        // 输出
        // ==================================================

        var result =
                mapper.createObjectNode();

        result.put(
                "phase",
                "validate"
        );

        result.put(
                "ok",
                ok
        );

        result.set(
                "errors",
                mapper.valueToTree(errors)
        );

        result.set(
                "global_errors",
                mapper.valueToTree(globalErrors)
        );

        var stats =
                mapper.createObjectNode();

        stats.put(
                "total",
                suggestions.size()
        );

        stats.put(
                "invalid",
                invalidCount
        );

        result.set(
                "stats",
                stats
        );

        CliSupport.printStdoutJson(
                result,
                System.out
        );
    }
}
