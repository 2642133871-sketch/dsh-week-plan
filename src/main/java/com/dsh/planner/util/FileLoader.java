package com.dsh.planner.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class FileLoader {

    /**
     * 读取 data 目录下的文本文件。
     *
     * 工作目录必须是项目根目录
     * （即包含 data/ 的目录）。
     */
    public static String readFile(String fileName) {

        return readFile(
                "data",
                fileName
        );
    }

    /**
     * 读取指定目录下的文本文件。
     *
     * @param dir 目录名（相对工作目录），
     *            便于测试或外部调用方指定
     *            其他数据目录
     */
    public static String readFile(
            String dir,
            String fileName) {

        Path path =
                Path.of(dir, fileName);

        try {

            return Files.readString(
                    path,
                    StandardCharsets.UTF_8
            );

        } catch (IOException e) {

            throw new RuntimeException(
                    "读取文件失败："
                            + path.toAbsolutePath(),
                    e
            );
        }
    }
}
