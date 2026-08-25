package com.dsh.planner.service;

import com.dsh.planner.model.FailureRecord;
import com.dsh.planner.model.ScheduleFinalRecord;

import java.util.List;

public class OutputService {

    private final ScheduleWriter scheduleWriter;
    private final JsonService jsonService;
    private final FileService fileService;
    private final String outputDir;

    public OutputService() {

        this(
                "."
        );
    }

    public OutputService(
            String outputDir) {

        this.scheduleWriter =
                new ScheduleWriter();

        this.jsonService =
                new JsonService();

        this.fileService =
                new FileService();

        this.outputDir =
                outputDir == null
                        ? "."
                        : outputDir;
    }

    /**
     * 输出最终排期文件。
     *
     * schedule_final.json 的元素是
     * ScheduleFinalRecord：建议六字段
     * + status + decided_at。
     */
    public void writeSchedule(
            List<ScheduleFinalRecord> schedule) {

        scheduleWriter.writeFinalSchedule(
                schedule,
                resolvePath(
                        "schedule_final.json"
                )
        );
    }

    /**
     * 输出失败任务文件。
     */
    public void writeFailures(
            List<FailureRecord> failures) {

        String json =
                jsonService.toJson(
                        failures
                );

        fileService.write(
                resolvePath(
                        "failures.json"
                ),
                json
        );
    }

    /**
     * 同时输出最终排期和失败任务。
     */
    public void writeResults(
            List<ScheduleFinalRecord> schedule,
            List<FailureRecord> failures) {

        writeSchedule(
                schedule
        );

        writeFailures(
                failures
        );
    }

    private String resolvePath(
            String fileName) {

        if (".".equals(outputDir)
                || outputDir.isEmpty()) {

            return fileName;
        }

        return outputDir
                + "/"
                + fileName;
    }
}
