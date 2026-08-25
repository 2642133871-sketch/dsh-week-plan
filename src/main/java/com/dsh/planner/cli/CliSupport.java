package com.dsh.planner.cli;

import com.dsh.planner.model.Constraints;
import com.dsh.planner.model.Decision;
import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;
import com.dsh.planner.model.ScheduleSuggestion;
import com.dsh.planner.model.Task;
import com.dsh.planner.service.JsonService;
import com.dsh.planner.service.TaskParser;
import com.dsh.planner.util.FileLoader;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CLI 各运行模式的公共支持。
 *
 * 读取输入、读写 JSON 文件、守恒检查、stdout JSON 输出等。
 */
public final class CliSupport {

    public static final String PENDING_FILE =
            "pending.json";

    public static final String DECISIONS_FILE =
            "decisions.json";

    public static final String FAILURES_FILE =
            "failures.json";

    public static final String SCHEDULE_FINAL_FILE =
            "schedule_final.json";

    public static final String TASKS_SNAPSHOT_FILE =
            "tasks_snapshot.json";

    private static final DateTimeFormatter ISO_OFFSET =
            DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private CliSupport() {
    }

    // ==================================================
    // 输入
    // ==================================================

    public static List<Task> readTasks(
            CliOptions options) {

        String text = FileLoader.readFile(
                options.getInputDir(),
                "tasks.txt"
        );

        List<Task> tasks =
                TaskParser.parse(text);

        return tasks == null
                ? List.of()
                : tasks;
    }

    public static Constraints readConstraints(
            CliOptions options) {

        String text = FileLoader.readFile(
                options.getInputDir(),
                "constraints.json"
        );

        return new JsonService().fromJson(
                text,
                Constraints.class
        );
    }

    public static Map<Integer, String> taskTexts(
            List<Task> tasks) {

        Map<Integer, String> map =
                new HashMap<>();

        if (tasks == null) {
            return map;
        }

        for (Task task : tasks) {

            if (task != null) {

                map.put(
                        task.getTaskId(),
                        task.getContent()
                );
            }
        }

        return map;
    }

    public static LocalDate weekStart(
            Constraints constraints) {

        if (constraints == null ||
                constraints.getWeek() == null ||
                constraints.getWeek().getStart() == null) {

            return null;
        }

        return LocalDate.parse(
                constraints.getWeek().getStart()
        );
    }

    // ==================================================
    // JSON 文件读写
    // ==================================================

    public static void writeJsonFile(
            String outputDir,
            String fileName,
            Object object) {

        String path = resolve(
                outputDir,
                fileName
        );

        String json = new JsonService().toJson(
                object
        );

        writeText(path, json);
    }

    public static <T> List<T> readJsonList(
            String path,
            TypeReference<List<T>> typeReference) {

        if (path == null || path.isBlank()) {
            return List.of();
        }

        if (!Files.exists(Path.of(path))) {
            return List.of();
        }

        String text = readText(path);

        if (text == null || text.isBlank()) {
            return List.of();
        }

        List<T> list = new JsonService().fromJson(
                text,
                typeReference
        );

        return list == null ? List.of() : list;
    }

    public static List<ScheduleSuggestion> readSuggestions(
            String path) {

        return readJsonList(
                path,
                new TypeReference<List<ScheduleSuggestion>>() {
                }
        );
    }

    public static List<ScheduleFinalRecord> readFinalRecords(
            String path) {

        return readJsonList(
                path,
                new TypeReference<List<ScheduleFinalRecord>>() {
                }
        );
    }

    public static List<FailureRecord> readFailures(
            String path) {

        return readJsonList(
                path,
                new TypeReference<List<FailureRecord>>() {
                }
        );
    }

    public static List<Decision> readDecisions(
            String path) {

        return readJsonList(
                path,
                new TypeReference<List<Decision>>() {
                }
        );
    }

    /**
     * taskId -> 决定（同一条目出现多次时取第一次）。
     */
    public static Map<Integer, Decision> decisionMap(
            List<Decision> decisions) {

        Map<Integer, Decision> map =
                new LinkedHashMap<>();

        for (Decision decision : decisions) {

            if (decision != null &&
                    !map.containsKey(
                            decision.getTaskId()
                    )) {

                map.put(
                        decision.getTaskId(),
                        decision
                );
            }
        }

        return map;
    }

    /**
     * 读取任务原文快照（taskId -> 原文）。
     *
     * 文件不存在时返回空 Map。
     */
    public static Map<String, String> readSnapshot(
            String outputDir) {

        String path = resolve(
                outputDir,
                TASKS_SNAPSHOT_FILE
        );

        if (!Files.exists(Path.of(path))) {
            return Map.of();
        }

        String text = readText(path);

        if (text == null || text.isBlank()) {
            return Map.of();
        }

        Map<String, String> snapshot =
                new JsonService().fromJson(
                        text,
                        new TypeReference<
                                Map<String, String>>() {
                        }
                );

        return snapshot == null
                ? Map.of()
                : snapshot;
    }

    public static void writeSnapshot(
            String outputDir,
            Map<Integer, String> taskTexts) {

        Map<String, String> snapshot =
                new LinkedHashMap<>();

        for (Map.Entry<Integer, String> entry :
                taskTexts.entrySet()) {

            snapshot.put(
                    String.valueOf(entry.getKey()),
                    entry.getValue()
            );
        }

        writeJsonFile(
                outputDir,
                TASKS_SNAPSHOT_FILE,
                snapshot
        );
    }

    // ==================================================
    // 守恒检查
    // ==================================================

    /**
     * 检查任务不重不漏。
     *
     * @param allIds  全部待办编号
     * @param groups  各结果分组（终表 / 拒绝 / 未决 / 失败……）
     * @return 缺失与重复的任务编号
     */
    public static ConservationReport checkConservation(
            Set<Integer> allIds,
            List<Set<Integer>> groups) {

        Set<Integer> covered =
                new HashSet<>();

        Set<Integer> duplicated =
                new HashSet<>();

        for (Set<Integer> group : groups) {

            for (Integer taskId : group) {

                if (!covered.add(taskId)) {
                    duplicated.add(taskId);
                }
            }
        }

        Set<Integer> missing =
                new HashSet<>();

        for (Integer taskId : allIds) {

            if (!covered.contains(taskId)) {
                missing.add(taskId);
            }
        }

        return new ConservationReport(
                missing,
                duplicated
        );
    }

    public static class ConservationReport {

        private final Set<Integer> missing;

        private final Set<Integer> duplicated;

        public ConservationReport(
                Set<Integer> missing,
                Set<Integer> duplicated) {

            this.missing = missing;
            this.duplicated = duplicated;
        }

        public Set<Integer> getMissing() {
            return missing;
        }

        public Set<Integer> getDuplicated() {
            return duplicated;
        }

        public boolean isOk() {
            return missing.isEmpty()
                    &&
                    duplicated.isEmpty();
        }
    }

    // ==================================================
    // 文件级完整性检查（写盘后校验两个产物的 task_id）
    // ==================================================

    /**
     * 检查 schedule_final.json 与 failures.json 的 task_id 关系：
     *
     * 1. 互斥：任何 task_id 不得同时出现在两个文件中；
     * 2. 恰好一次：除「按设计只留 decisions.json 的拒绝/未决条目」外，
     *    全部待办必须出现在两文件之一；
     * 3. 成功/失败计数。
     *
     * @param allIds       全部待办编号
     * @param schedule     终表记录（确认后的最终排期）
     * @param failures     失败记录
     * @param rejectedIds  被拒绝的编号（设计上只进 decisions.json）
     * @param undecidedIds 未决定的编号（设计上只留 pending）
     * @return 文件完整性报告
     */
    public static FileIntegrityReport checkFileIntegrity(
            Set<Integer> allIds,
            List<ScheduleFinalRecord> schedule,
            List<FailureRecord> failures,
            Set<Integer> rejectedIds,
            Set<Integer> undecidedIds) {

        Set<Integer> successIds =
                new HashSet<>();

        for (ScheduleFinalRecord record : schedule) {

            if (record != null) {
                successIds.add(record.getTaskId());
            }
        }

        Set<Integer> failureIds =
                new HashSet<>();

        for (FailureRecord failure : failures) {

            if (failure != null) {
                failureIds.add(failure.getTaskId());
            }
        }

        Set<Integer> inBoth =
                new HashSet<>();

        for (Integer id : successIds) {

            if (failureIds.contains(id)) {
                inBoth.add(id);
            }
        }

        Set<Integer> covered =
                new HashSet<>(successIds);

        covered.addAll(failureIds);

        Set<Integer> all =
                allIds == null
                        ? Set.of()
                        : allIds;

        Set<Integer> missing =
                new HashSet<>();

        Set<Integer> designedOutside =
                new HashSet<>();

        if (rejectedIds != null) {
            designedOutside.addAll(rejectedIds);
        }

        if (undecidedIds != null) {
            designedOutside.addAll(undecidedIds);
        }

        for (Integer id : all) {

            if (!covered.contains(id)) {

                if (designedOutside.contains(id)) {

                    // 设计上允许：拒绝/未决条目只记录在 decisions.json
                    continue;
                }

                missing.add(id);
            }
        }

        boolean ok =
                inBoth.isEmpty()
                        &&
                        missing.isEmpty();

        return new FileIntegrityReport(
                ok,
                successIds.size(),
                failureIds.size(),
                inBoth,
                missing
        );
    }

    public static class FileIntegrityReport {

        private final boolean ok;

        private final int successCount;

        private final int failureCount;

        private final Set<Integer> inBoth;

        private final Set<Integer> missingFromBoth;

        public FileIntegrityReport(
                boolean ok,
                int successCount,
                int failureCount,
                Set<Integer> inBoth,
                Set<Integer> missingFromBoth) {

            this.ok = ok;
            this.successCount = successCount;
            this.failureCount = failureCount;
            this.inBoth = inBoth;
            this.missingFromBoth = missingFromBoth;
        }

        public boolean isOk() {
            return ok;
        }

        public int getSuccessCount() {
            return successCount;
        }

        public int getFailureCount() {
            return failureCount;
        }

        public Set<Integer> getInBoth() {
            return inBoth;
        }

        public Set<Integer> getMissingFromBoth() {
            return missingFromBoth;
        }
    }

    // ==================================================
    // 通用工具
    // ==================================================

    public static String nowIso() {

        return OffsetDateTime.now().format(
                ISO_OFFSET
        );
    }

    /**
     * 非缩进的 stdout JSON 输出。
     */
    public static void printStdoutJson(
            Object object,
            PrintStream out) {

        try {

            out.println(
                    new ObjectMapper()
                            .writeValueAsString(
                                    object
                            )
            );

        } catch (Exception e) {

            throw new RuntimeException(
                    "JSON 输出失败",
                    e
            );
        }
    }

    /**
     * 输出目录下解析文件路径。
     *
     * fileName 为绝对路径时原样返回（避免重复拼接）。
     */
    public static String resolve(
            String outputDir,
            String fileName) {

        if (fileName == null ||
                fileName.isEmpty()) {

            return fileName;
        }

        Path path =
                Path.of(fileName);

        if (path.isAbsolute()) {
            return fileName;
        }

        if (outputDir == null ||
                outputDir.isEmpty() ||
                ".".equals(outputDir)) {

            return fileName;
        }

        return outputDir + "/" + fileName;
    }

    private static void writeText(
            String path,
            String content) {

        try {

            Path targetPath =
                    Path.of(path);

            Path parent =
                    targetPath.getParent();

            if (parent != null) {

                Files.createDirectories(parent);
            }

            Files.writeString(
                    targetPath,
                    content,
                    java.nio.charset.StandardCharsets.UTF_8
            );

        } catch (Exception e) {

            throw new RuntimeException(
                    "文件写入失败：" + path,
                    e
            );
        }
    }

    private static String readText(
            String path) {

        try {

            String text =
                    Files.readString(
                            Path.of(path),
                            java.nio.charset.StandardCharsets.UTF_8
                    );

            // 容忍 Windows 记事本 / PowerShell 写入的 UTF-8 BOM
            if (text != null &&
                    text.startsWith("\uFEFF")) {

                text = text.substring(1);
            }

            return text;

        } catch (Exception e) {

            throw new RuntimeException(
                    "文件读取失败：" + path,
                    e
            );
        }
    }

    /**
     * 从 ScheduleFinalRecord 列表还原排期建议
     * （增量重排时作为已锁定的占用）。
     */
    public static List<ScheduleSuggestion> finalRecordsAsSuggestions(
            List<ScheduleFinalRecord> records) {

        List<ScheduleSuggestion> result =
                new ArrayList<>();

        for (ScheduleFinalRecord record : records) {

            if (record == null ||
                    !ScheduleFinalRecord
                            .STATUS_CONFIRMED
                            .equals(
                                    record.getStatus()
                            )) {

                continue;
            }

            ScheduleSuggestion suggestion =
                    new ScheduleSuggestion();

            suggestion.setTaskId(
                    record.getTaskId()
            );

            suggestion.setDate(
                    record.getDate()
            );

            suggestion.setStartTime(
                    record.getStartTime()
            );

            suggestion.setEndTime(
                    record.getEndTime()
            );

            suggestion.setPriority(
                    record.getPriority()
            );

            suggestion.setReason(
                    record.getReason()
            );

            result.add(suggestion);
        }

        return result;
    }
}
