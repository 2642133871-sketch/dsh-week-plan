package com.dsh.planner.validator;

import com.dsh.planner.model.ScheduleSuggestion;

import java.util.ArrayList;
import java.util.List;

/**
 * 输入信息充分性校验（通用规则，不针对具体 task_id）。
 *
 * 职责：
 *
 * 1. 检查一条排期建议是否携带足够的日期 / 时间信息
 * 2. 信息不足的建议不属于"校验失败重试"的范畴——
 *    无论重试多少次，生成器都无法从缺少日期和时长的任务描述里
 *    凭空生成可靠排期，因此这类任务直接判 input_problem
 */
public class InputInspectionValidator {

    /**
     * 校验一条建议是否具备完整的时间信息。
     *
     * 返回空列表表示信息充分；
     * 返回非空列表表示信息不足，每条是一个失败原因。
     */
    public List<String> validate(
            ScheduleSuggestion suggestion) {

        List<String> errors =
                new ArrayList<>();

        if (suggestion == null) {

            errors.add(
                    "排期建议对象不能为空。"
            );

            return errors;
        }


        boolean hasDate =
                suggestion.getDate() != null
                        &&
                        !suggestion.getDate().isBlank();

        boolean hasStart =
                suggestion.getStartTime() != null
                        &&
                        !suggestion.getStartTime().isBlank();

        boolean hasEnd =
                suggestion.getEndTime() != null
                        &&
                        !suggestion.getEndTime().isBlank();


        // ==================================================
        // 三个字段全部缺失：任务描述里既没有日期也没有时长
        // ==================================================

        if (!hasDate && !hasStart && !hasEnd) {

            errors.add(
                    "任务描述缺少明确的日期、时间或时长信息，"
                            + "无法生成可靠的具体排期。"
            );

            return errors;
        }


        // ==================================================
        // 部分缺失：信息不完整，同样无法构成一个排期
        // ==================================================

        if (!hasDate) {

            errors.add(
                    "排期建议缺少日期信息。"
            );
        }

        if (!hasStart || !hasEnd) {

            errors.add(
                    "排期建议缺少开始或结束时间信息。"
            );
        }

        return errors;
    }
}
