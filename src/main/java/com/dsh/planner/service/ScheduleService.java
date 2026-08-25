package com.dsh.planner.service;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.validator.ScheduleValidator;

import java.util.ArrayList;
import java.util.List;

public class ScheduleService {

    private final ScheduleValidator validator;


    public ScheduleService() {

        this.validator =
                new ScheduleValidator();
    }


    /**
     * 验证一条任务安排。
     */
    public List<String> validateSuggestion(
            ScheduleSuggestion suggestion,
            Constraints constraints) {

        List<String> errors =
                new ArrayList<>();

        if (suggestion == null) {

            errors.add(
                    "任务安排对象不能为空"
            );

            return errors;
        }

        if (constraints == null) {

            errors.add(
                    "constraints 不能为空"
            );

            return errors;
        }


        // ==================================================
        // 第一层：基础格式
        // ==================================================

        errors.addAll(
                validator.validateBasic(
                        suggestion
                )
        );


        /*
         * 基础格式有错误时，
         * 不继续检查 available_hours。
         */
        if (!errors.isEmpty()) {

            return errors;
        }


        // ==================================================
        // 第二层：available_hours
        // ==================================================

        errors.addAll(
                validator.validateAvailableTime(
                        suggestion,
                        constraints
                )
        );

        return errors;
    }


    /**
     * 判断单条任务是否有效。
     */
    public boolean isValid(
            ScheduleSuggestion suggestion,
            Constraints constraints) {

        return validateSuggestion(
                suggestion,
                constraints
        ).isEmpty();
    }


    /**
     * 验证整个任务列表。
     *
     * 检查：
     *
     * 1. 单任务格式
     * 2. available_hours
     * 3. 每日工作时长
     * 4. 任务时间重叠
     */
    public List<String> validateSuggestions(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints) {

        List<String> errors =
                new ArrayList<>();

        if (suggestions == null) {

            errors.add(
                    "任务安排列表不能为空"
            );

            return errors;
        }

        if (constraints == null) {

            errors.add(
                    "constraints 不能为空"
            );

            return errors;
        }


        // ==================================================
        // 单任务验证
        // ==================================================

        for (ScheduleSuggestion suggestion :
                suggestions) {

            if (suggestion == null) {

                errors.add(
                        "任务安排中存在空任务"
                );

                continue;
            }

            List<String> suggestionErrors =
                    validateSuggestion(
                            suggestion,
                            constraints
                    );

            for (String error :
                    suggestionErrors) {

                errors.add(
                        "任务 "
                                + suggestion.getTaskId()
                                + "："
                                + error
                );
            }
        }


        // ==================================================
        // 每日总时长
        // ==================================================

        errors.addAll(
                validator.validateDailyWorkLimit(
                        suggestions,
                        constraints
                )
        );


        // ==================================================
        // 任务重叠
        // ==================================================

        errors.addAll(
                validator.validateNoOverlap(
                        suggestions
                )
        );

        return errors;
    }


    /**
     * 判断整个排期是否有效。
     */
    public boolean areAllValid(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints) {

        return validateSuggestions(
                suggestions,
                constraints
        ).isEmpty();
    }
}