package com.dsh.planner.service;

import com.dsh.planner.model.ScheduleFinalRecord;

import java.util.List;

public class ScheduleWriter {

    private final JsonService jsonService;
    private final FileService fileService;

    public ScheduleWriter() {

        this.jsonService =
                new JsonService();

        this.fileService =
                new FileService();
    }

    /**
     * 写入最终排期。
     *
     * 元素为 ScheduleFinalRecord，
     * 含 status（confirmed / rejected）
     * 与 decided_at（ISO 时间戳）。
     */
    public void writeFinalSchedule(
            List<ScheduleFinalRecord> schedule,
            String fileName) {

        String json =
                jsonService.toJson(schedule);

        fileService.write(
                fileName,
                json
        );
    }
}
