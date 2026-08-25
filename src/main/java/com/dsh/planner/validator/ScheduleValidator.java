package com.dsh.planner.validator;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ScheduleValidator {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");


    /**
     * 基础格式校验。
     */
    public List<String> validateBasic(
            ScheduleSuggestion suggestion) {

        List<String> errors =
                new ArrayList<>();

        if (suggestion == null) {

            errors.add(
                    "任务安排对象不能为空"
            );

            return errors;
        }


        // ==================================================
        // task_id
        //
        // 只要求正整数。schedule_schema.json 里
        // 额外限定 maximum=12 是针对当前这批
        // 12 条待办的数据集约束，引擎本身
        // 不应该写死任务数量上限。
        // ==================================================

        if (suggestion.getTaskId() < 1) {

            errors.add(
                    "task_id 必须是正整数"
            );
        }


        // ==================================================
        // date
        // ==================================================

        if (suggestion.getDate() == null ||
                suggestion.getDate().isBlank()) {

            errors.add(
                    "date 不能为空"
            );

        } else {

            try {

                LocalDate.parse(
                        suggestion.getDate()
                );

            } catch (DateTimeParseException e) {

                errors.add(
                        "date 必须是合法的 ISO 日期，例如 2026-08-26"
                );
            }
        }


        // ==================================================
        // start_time
        // ==================================================

        LocalTime startTime = null;

        if (suggestion.getStartTime() == null ||
                suggestion.getStartTime().isBlank()) {

            errors.add(
                    "start_time 不能为空"
            );

        } else {

            try {

                startTime =
                        LocalTime.parse(
                                suggestion.getStartTime(),
                                TIME_FORMAT
                        );

            } catch (DateTimeParseException e) {

                errors.add(
                        "start_time 必须是 HH:mm 格式"
                );
            }
        }


        // ==================================================
        // end_time
        // ==================================================

        LocalTime endTime = null;

        if (suggestion.getEndTime() == null ||
                suggestion.getEndTime().isBlank()) {

            errors.add(
                    "end_time 不能为空"
            );

        } else {

            try {

                endTime =
                        LocalTime.parse(
                                suggestion.getEndTime(),
                                TIME_FORMAT
                        );

            } catch (DateTimeParseException e) {

                errors.add(
                        "end_time 必须是 HH:mm 格式"
                );
            }
        }


        // ==================================================
        // 时间先后关系
        // ==================================================

        if (startTime != null &&
                endTime != null) {

            if (!endTime.isAfter(
                    startTime
            )) {

                errors.add(
                        "end_time 必须晚于 start_time"
                );
            }
        }


        // ==================================================
        // priority
        // ==================================================

        if (suggestion.getPriority() == null ||
                suggestion.getPriority().isBlank()) {

            errors.add(
                    "priority 不能为空"
            );

        } else if (
                !suggestion.getPriority().equals("高")
                        &&
                        !suggestion.getPriority().equals("中")
                        &&
                        !suggestion.getPriority().equals("低")
        ) {

            errors.add(
                    "priority 必须是：高、中、低"
            );
        }


        // ==================================================
        // reason
        // ==================================================

        if (suggestion.getReason() == null ||
                suggestion.getReason().length() < 10) {

            errors.add(
                    "reason 长度不能少于 10 个字符"
            );
        }

        return errors;
    }


    /**
     * 检查任务是否完整落在 available_hours 某个时间段内。
     */
    public List<String> validateAvailableTime(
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
        // 日期
        // ==================================================

        LocalDate date;

        try {

            date =
                    LocalDate.parse(
                            suggestion.getDate()
                    );

        } catch (Exception e) {

            errors.add(
                    "日期无法解析：" +
                            suggestion.getDate()
            );

            return errors;
        }


        DayOfWeek dayOfWeek =
                date.getDayOfWeek();

        String dayName =
                getEnglishDayName(
                        dayOfWeek
                );


        // ==================================================
        // available_hours
        // ==================================================

        Map<String, List<List<String>>>
                availableHours =
                constraints.getAvailable_hours();

        if (availableHours == null) {

            errors.add(
                    "没有配置 available_hours"
            );

            return errors;
        }

        List<List<String>> timeRanges =
                availableHours.get(
                        dayName
                );


        if (timeRanges == null) {

            errors.add(
                    "没有找到 "
                            + dayName
                            + " 的可用时间配置"
            );

            return errors;
        }


        if (timeRanges.isEmpty()) {

            errors.add(
                    "当天没有可用时间："
                            + dayName
            );

            return errors;
        }


        // ==================================================
        // 任务时间
        // ==================================================

        LocalTime startTime;
        LocalTime endTime;

        try {

            startTime =
                    LocalTime.parse(
                            suggestion.getStartTime(),
                            TIME_FORMAT
                    );

            endTime =
                    LocalTime.parse(
                            suggestion.getEndTime(),
                            TIME_FORMAT
                    );

        } catch (Exception e) {

            errors.add(
                    "任务时间格式错误"
            );

            return errors;
        }


        // ==================================================
        // 是否完整落入某个 available slot
        // ==================================================

        boolean valid = false;

        for (List<String> range :
                timeRanges) {

            if (range == null ||
                    range.size() != 2) {

                continue;
            }

            try {

                LocalTime availableStart =
                        LocalTime.parse(
                                range.get(0),
                                TIME_FORMAT
                        );

                LocalTime availableEnd =
                        LocalTime.parse(
                                range.get(1),
                                TIME_FORMAT
                        );

                if (!startTime.isBefore(
                        availableStart
                )
                        &&
                        !endTime.isAfter(
                                availableEnd
                        )) {

                    valid = true;

                    break;
                }

            } catch (Exception ignored) {
            }
        }


        if (!valid) {

            errors.add(
                    "任务时间 "
                            + suggestion.getStartTime()
                            + "-"
                            + suggestion.getEndTime()
                            + " 不完整落在 "
                            + dayName
                            + " 的可用时间段内"
            );
        }

        return errors;
    }


    /**
     * 检查每日总工作时间。
     */
    public List<String> validateDailyWorkLimit(
            List<ScheduleSuggestion> suggestions,
            Constraints constraints) {

        List<String> errors =
                new ArrayList<>();

        if (suggestions == null ||
                constraints == null) {

            return errors;
        }

        Map<LocalDate, Double> dailyHours =
                new HashMap<>();


        for (ScheduleSuggestion suggestion :
                suggestions) {

            if (suggestion == null) {
                continue;
            }

            try {

                LocalDate date =
                        LocalDate.parse(
                                suggestion.getDate()
                        );

                LocalTime startTime =
                        LocalTime.parse(
                                suggestion.getStartTime(),
                                TIME_FORMAT
                        );

                LocalTime endTime =
                        LocalTime.parse(
                                suggestion.getEndTime(),
                                TIME_FORMAT
                        );

                long minutes =
                        Duration.between(
                                startTime,
                                endTime
                        ).toMinutes();

                if (minutes <= 0) {
                    continue;
                }

                double hours =
                        minutes / 60.0;

                dailyHours.merge(
                        date,
                        hours,
                        Double::sum
                );

            } catch (Exception ignored) {
            }
        }


        double limit =
                constraints
                        .getDaily_work_limit_hours();

        for (Map.Entry<LocalDate, Double> entry :
                dailyHours.entrySet()) {

            LocalDate date =
                    entry.getKey();

            double totalHours =
                    entry.getValue();

            if (totalHours > limit) {

                errors.add(
                        date
                                + " 当天安排总时长为 "
                                + formatHours(totalHours)
                                + " 小时，超过每日上限 "
                                + formatHours(limit)
                                + " 小时"
                );
            }
        }

        return errors;
    }


    /**
     * 检查任务之间是否重叠。
     */
    public List<String> validateNoOverlap(
            List<ScheduleSuggestion> suggestions) {

        List<String> errors =
                new ArrayList<>();

        if (suggestions == null) {
            return errors;
        }


        for (int i = 0;
             i < suggestions.size();
             i++) {

            ScheduleSuggestion first =
                    suggestions.get(i);

            if (first == null) {
                continue;
            }

            LocalDate firstDate;
            LocalTime firstStart;
            LocalTime firstEnd;

            try {

                firstDate =
                        LocalDate.parse(
                                first.getDate()
                        );

                firstStart =
                        LocalTime.parse(
                                first.getStartTime(),
                                TIME_FORMAT
                        );

                firstEnd =
                        LocalTime.parse(
                                first.getEndTime(),
                                TIME_FORMAT
                        );

            } catch (Exception e) {

                continue;
            }


            for (int j = i + 1;
                 j < suggestions.size();
                 j++) {

                ScheduleSuggestion second =
                        suggestions.get(j);

                if (second == null) {
                    continue;
                }

                LocalDate secondDate;
                LocalTime secondStart;
                LocalTime secondEnd;

                try {

                    secondDate =
                            LocalDate.parse(
                                    second.getDate()
                            );

                    secondStart =
                            LocalTime.parse(
                                    second.getStartTime(),
                                    TIME_FORMAT
                            );

                    secondEnd =
                            LocalTime.parse(
                                    second.getEndTime(),
                                    TIME_FORMAT
                            );

                } catch (Exception e) {

                    continue;
                }


                if (!firstDate.equals(
                        secondDate
                )) {

                    continue;
                }


                boolean overlap =
                        firstStart.isBefore(
                                secondEnd
                        )
                                &&
                                secondStart.isBefore(
                                        firstEnd
                                );


                if (overlap) {

                    errors.add(
                            "任务 "
                                    + first.getTaskId()
                                    + " 与任务 "
                                    + second.getTaskId()
                                    + " 在 "
                                    + firstDate
                                    + " 存在时间重叠："
                                    + first.getStartTime()
                                    + "-"
                                    + first.getEndTime()
                                    + " 与 "
                                    + second.getStartTime()
                                    + "-"
                                    + second.getEndTime()
                    );
                }
            }
        }

        return errors;
    }


    private String getEnglishDayName(
            DayOfWeek dayOfWeek) {

        switch (dayOfWeek) {

            case MONDAY:
                return "monday";

            case TUESDAY:
                return "tuesday";

            case WEDNESDAY:
                return "wednesday";

            case THURSDAY:
                return "thursday";

            case FRIDAY:
                return "friday";

            case SATURDAY:
                return "saturday";

            case SUNDAY:
                return "sunday";

            default:
                throw new IllegalArgumentException(
                        "未知星期：" + dayOfWeek
                );
        }
    }


    private String formatHours(
            double hours) {

        if (hours == (long) hours) {

            return String.format(
                    "%.0f",
                    hours
            );
        }

        return String.format(
                "%.2f",
                hours
        );
    }
}