package com.dsh.planner.service;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.TaskConstraint;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 离线 mock 模型调用方：不联网、确定性，专供验收录制与离线演示。
 *
 * <p>本类实现 {@link DeepSeekModelService.ModelCaller}——它通过
 * {@link DeepSeekModelService#callModel} 真实调用入口被调用，
 * 因此 [LLM CALL] 日志与调用统计和真实 DeepSeek 完全同源。</p>
 *
 * <p>行为：从单任务 prompt 里解析出任务（编号+原文）、时间约束与
 * 「当前已占用时段」，然后按规则层约束（{@link TaskConstraintService}）
 * 在可用时段里为<b>这一条</b>任务找第一个合法槽位（避开已占用安排、
 * 不超每日上限），找不到就返回空建议数组——与"真实模型只处理
 * 被询问的那一个 task_id"的增量语义一致。</p>
 */
public class MockModelCaller implements DeepSeekModelService.ModelCaller {

    private static final Pattern TASK_LINE =
            Pattern.compile("^(\\d+)\\.\\s*(.+)$");

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    private static final int STEP_MINUTES = 15;

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public String call(
            String systemPrompt,
            String userPrompt) throws Exception {

        TaskLike task = parseTask(userPrompt);

        if (task == null) {
            return "{\"suggestions\":[]}";
        }

        Constraints constraints =
                parseSectionJson(
                        userPrompt,
                        "## 本周时间约束",
                        Constraints.class
                );

        if (constraints == null) {
            return "{\"suggestions\":[]}";
        }

        List<ScheduleSuggestion> occupied =
                parseOccupied(userPrompt);

        Integer durationMinutes =
                extractDurationMinutes(task.content);

        if (durationMinutes == null) {
            // 原文没有时长信息：模型无法排期，如实返回空数组
            return "{\"suggestions\":[]}";
        }

        ScheduleSuggestion placed =
                place(
                        task.taskId,
                        task.content,
                        durationMinutes,
                        constraints,
                        occupied
                );

        if (placed == null) {
            return "{\"suggestions\":[]}";
        }

        return mapper.writeValueAsString(
                Map.of(
                        "suggestions",
                        List.of(placed)
                )
        );
    }

    // ==================================================
    // 解析 prompt
    // ==================================================

    private TaskLike parseTask(String prompt) {

        for (String line : prompt.split("\\R")) {

            Matcher matcher = TASK_LINE.matcher(line.trim());

            if (matcher.matches()) {

                return new TaskLike(
                        Integer.parseInt(matcher.group(1)),
                        matcher.group(2)
                );
            }
        }

        return null;
    }

    private <T> T parseSectionJson(
            String prompt,
            String sectionMarker,
            Class<T> type) {

        String json = sectionText(
                prompt,
                sectionMarker
        );

        if (json == null) {
            return null;
        }

        try {
            return new JsonService().fromJson(
                    json,
                    type
            );
        } catch (Exception e) {
            return null;
        }
    }

    private List<ScheduleSuggestion> parseOccupied(
            String prompt) {

        String json = sectionText(
                prompt,
                "## 当前已占用时段"
        );

        if (json == null) {
            return List.of();
        }

        try {
            JsonWrapper wrapper =
                    mapper.readValue(
                            json,
                            JsonWrapper.class
            );

            return wrapper.occupied == null
                    ? List.of()
                    : wrapper.occupied;
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * 取某分节标记之后的内容：优先从标记后第一个「{」开始
     * 提取配对 JSON；没有 JSON 时取到下一个「## 」分节之前。
     */
    private String sectionText(
            String prompt,
            String marker) {

        int index = prompt.indexOf(marker);

        if (index < 0) {
            return null;
        }

        String rest = prompt.substring(
                index + marker.length()
        );

        int brace = rest.indexOf('{');

        if (brace >= 0) {
            return extractBalancedJson(
                    rest.substring(brace)
            );
        }

        int next = rest.indexOf("\n## ");

        return next < 0
                ? rest.trim()
                : rest.substring(0, next).trim();
    }

    private String extractBalancedJson(String text) {

        int depth = 0;

        boolean inString = false;

        boolean escaped = false;

        for (int i = 0; i < text.length(); i++) {

            char ch = text.charAt(i);

            if (inString) {

                if (escaped) {
                    escaped = false;
                } else if (ch == '\\') {
                    escaped = true;
                } else if (ch == '"') {
                    inString = false;
                }

                continue;
            }

            switch (ch) {

                case '"' -> inString = true;

                case '{' -> depth++;

                case '}' -> {
                    depth--;
                    if (depth == 0) {
                        return text.substring(
                                0,
                                i + 1
                        );
                    }
                }

                default -> {
                    // continue scanning
                }
            }
        }

        return text;
    }

    private Integer extractDurationMinutes(String content) {

        return DurationTextParser.parseMinutes(content);
    }

    // ==================================================
    // 确定性排槽：为这一条任务找第一个合法槽位
    // ==================================================

    private ScheduleSuggestion place(
            int taskId,
            String content,
            int durationMinutes,
            Constraints constraints,
            List<ScheduleSuggestion> occupied) {

        LocalDate weekStart =
                parseDate(
                        constraints.getWeek() == null
                                ? null
                                : constraints.getWeek().getStart()
                );

        LocalDate weekEnd =
                parseDate(
                        constraints.getWeek() == null
                                ? null
                                : constraints.getWeek().getEnd()
                );

        if (weekStart == null ||
                weekEnd == null ||
                weekEnd.isBefore(weekStart)) {

            return null;
        }

        TaskConstraint constraint =
                new TaskConstraintService().getConstraint(
                        taskId,
                        weekStart
                );

        if (isImpossible(constraint)) {
            return null;
        }

        LocalDate allowedStart = weekStart;

        LocalDate allowedEnd = weekEnd;

        if (constraint.getEarliestDate() != null &&
                constraint.getEarliestDate().isAfter(allowedStart)) {
            allowedStart = constraint.getEarliestDate();
        }

        if (constraint.getLatestDate() != null &&
                constraint.getLatestDate().isBefore(allowedEnd)) {
            allowedEnd = constraint.getLatestDate();
        }

        for (LocalDate date = allowedStart;
             !date.isAfter(allowedEnd);
             date = date.plusDays(1)) {

            if (constraint.getFixedDayOfWeek() != null &&
                    date.getDayOfWeek() != constraint.getFixedDayOfWeek()) {
                continue;
            }

            if (constraint.isWeekdaysOnly() &&
                    (date.getDayOfWeek() == DayOfWeek.SATURDAY ||
                            date.getDayOfWeek() == DayOfWeek.SUNDAY)) {
                continue;
            }

            ScheduleSuggestion placed =
                    placeOnDate(
                            taskId,
                            content,
                            durationMinutes,
                            date,
                            constraint,
                            constraints,
                            occupied
                    );

            if (placed != null) {
                return placed;
            }
        }

        return null;
    }

    private ScheduleSuggestion placeOnDate(
            int taskId,
            String content,
            int durationMinutes,
            LocalDate date,
            TaskConstraint constraint,
            Constraints constraints,
            List<ScheduleSuggestion> occupied) {

        List<List<String>> slots =
                availableSlots(
                        date,
                        constraints
                );

        for (List<String> slot : slots) {

            LocalTime slotStart = LocalTime.parse(
                    slot.get(0),
                    TIME_FORMAT
            );

            LocalTime slotEnd = LocalTime.parse(
                    slot.get(1),
                    TIME_FORMAT
            );

            LocalTime candidateStart = slotStart;

            if (constraint.isAfternoonOnly() &&
                    candidateStart.isBefore(LocalTime.NOON)) {
                candidateStart = LocalTime.NOON;
            }

            if (constraint.getEarliestTime() != null &&
                    candidateStart.isBefore(constraint.getEarliestTime())) {
                candidateStart = constraint.getEarliestTime();
            }

            while (!candidateStart.isAfter(slotEnd)) {

                LocalTime candidateEnd =
                        candidateStart.plusMinutes(
                                durationMinutes
                        );

                if (candidateEnd.isAfter(slotEnd)) {
                    break;
                }

                if (constraint.isMorningOnly() &&
                        candidateEnd.isAfter(LocalTime.NOON)) {
                    break;
                }

                if (constraint.getLatestTime() != null &&
                        candidateEnd.isAfter(constraint.getLatestTime())) {
                    break;
                }

                if (fits(
                        date,
                        candidateStart,
                        candidateEnd,
                        durationMinutes,
                        occupied,
                        constraints
                )) {

                    ScheduleSuggestion suggestion =
                            new ScheduleSuggestion();

                    suggestion.setTaskId(taskId);
                    suggestion.setDate(date.toString());
                    suggestion.setStartTime(
                            candidateStart.format(TIME_FORMAT)
                    );
                    suggestion.setEndTime(
                            candidateEnd.format(TIME_FORMAT)
                    );
                    suggestion.setPriority("中");
                    suggestion.setReason(
                            "根据任务描述生成排期："
                                    + content
                                    + "；安排在 "
                                    + date
                                    + " "
                                    + candidateStart.format(TIME_FORMAT)
                                    + "-"
                                    + candidateEnd.format(TIME_FORMAT)
                                    + "。"
                    );

                    return suggestion;
                }

                candidateStart =
                        candidateStart.plusMinutes(
                                STEP_MINUTES
                        );
            }
        }

        return null;
    }

    /**
     * 候选时段不得与已占用安排重叠，且当天总时长不超每日上限。
     */
    private boolean fits(
            LocalDate date,
            LocalTime start,
            LocalTime end,
            int durationMinutes,
            List<ScheduleSuggestion> occupied,
            Constraints constraints) {

        double dayMinutes = durationMinutes;

        for (ScheduleSuggestion entry : occupied) {

            if (entry == null ||
                    !date.toString().equals(entry.getDate())) {
                continue;
            }

            try {

                LocalTime entryStart = LocalTime.parse(
                        entry.getStartTime(),
                        TIME_FORMAT
                );

                LocalTime entryEnd = LocalTime.parse(
                        entry.getEndTime(),
                        TIME_FORMAT
                );

                if (start.isBefore(entryEnd) &&
                        entryStart.isBefore(end)) {
                    return false;
                }

                dayMinutes += Duration.between(
                        entryStart,
                        entryEnd
                ).toMinutes();

            } catch (Exception e) {
                // 已占用条目格式异常：忽略（由引擎层另行把关）
            }
        }

        double limit =
                constraints.getDaily_work_limit_hours();

        if (limit <= 0) {
            limit = Double.MAX_VALUE;
        }

        return dayMinutes / 60.0 <= limit;
    }

    private List<List<String>> availableSlots(
            LocalDate date,
            Constraints constraints) {

        Map<String, List<List<String>>> available =
                constraints.getAvailable_hours();

        if (available == null) {
            return List.of();
        }

        String dayName = englishDayName(
                date.getDayOfWeek()
        );

        List<List<String>> slots =
                available.get(dayName);

        return slots == null
                ? List.of()
                : slots;
    }

    private boolean isImpossible(TaskConstraint constraint) {

        return constraint.getEarliestDate() != null &&
                constraint.getLatestDate() != null &&
                constraint.getEarliestDate()
                        .isAfter(constraint.getLatestDate()) ||
                constraint.getEarliestTime() != null &&
                        constraint.getLatestTime() != null &&
                        constraint.getEarliestTime()
                                .isAfter(constraint.getLatestTime()) ||
                constraint.isMorningOnly() &&
                        constraint.isAfternoonOnly();
    }

    private LocalDate parseDate(String text) {

        if (text == null || text.isBlank()) {
            return null;
        }

        try {
            return LocalDate.parse(text);
        } catch (Exception e) {
            return null;
        }
    }

    private String englishDayName(DayOfWeek dayOfWeek) {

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
                return "";
        }
    }

    private static final class TaskLike {

        final int taskId;

        final String content;

        TaskLike(int taskId, String content) {
            this.taskId = taskId;
            this.content = content;
        }
    }

    /** {"occupied":[...]} 的解析壳。 */
    public static final class JsonWrapper {

        public List<ScheduleSuggestion> occupied;
    }
}
