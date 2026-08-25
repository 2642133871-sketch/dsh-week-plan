package com.dsh.planner.cli;

import com.dsh.planner.TestFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * CLI runner 测试公共助手：
 * 在临时目录写 tasks.txt / constraints.json，
 * 捕获 stdout JSON。
 */
public final class CliTestSupport {

    private CliTestSupport() {
    }

    /**
     * 写入 tasks.txt（每行一条）。
     */
    public static void writeTasks(
            Path dir,
            String... lines) throws Exception {

        Files.writeString(
                dir.resolve("tasks.txt"),
                String.join(
                        System.lineSeparator(),
                        lines
                ),
                StandardCharsets.UTF_8
        );
    }

    /**
     * 写入与 TestFixtures 等价的 constraints.json。
     */
    public static void writeConstraints(
            Path dir) throws Exception {

        String json =
                new ObjectMapper()
                        .writeValueAsString(
                                TestFixtures.buildConstraints()
                        );

        Files.writeString(
                dir.resolve("constraints.json"),
                json,
                StandardCharsets.UTF_8
        );
    }

    /**
     * 捕获 System.out 执行任务，返回输出文本。
     */
    public static String captureStdout(
            Runnable task) {

        PrintStream original =
                System.out;

        ByteArrayOutputStream buffer =
                new ByteArrayOutputStream();

        try {

            System.setOut(
                    new PrintStream(
                            buffer,
                            true,
                            StandardCharsets.UTF_8
                    )
            );

            task.run();

            return buffer.toString(
                    StandardCharsets.UTF_8
            );

        } finally {

            System.setOut(original);
        }
    }

    /**
     * 解析 stdout 的 JSON。
     */
    public static JsonNode parseJson(
            String text) throws Exception {

        return new ObjectMapper().readTree(
                text.trim()
        );
    }

    /**
     * 构造指向临时目录的选项。
     */
    public static CliOptions options(
            Path inputDir,
            Path outputDir,
            String mode) {

        CliOptions options =
                new CliOptions();

        options.setMode(mode);

        options.setInputDir(
                inputDir.toString()
        );

        options.setOutputDir(
                outputDir.toString()
        );

        options.setJsonStdout(true);

        options.setQuiet(true);

        return options;
    }
}
