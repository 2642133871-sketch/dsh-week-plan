package com.dsh.planner.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class FileService {

    /**
     * 写入文本文件。
     */
    public void write(
            String fileName,
            String content) {

        try {

            Files.writeString(
                    Path.of(fileName),
                    content,
                    StandardCharsets.UTF_8
            );

        } catch (IOException e) {

            throw new RuntimeException(
                    "文件写入失败：" + fileName,
                    e
            );
        }
    }

    /**
     * 读取文本文件。
     */
    public String read(
            String fileName) {

        try {

            return Files.readString(
                    Path.of(fileName),
                    StandardCharsets.UTF_8
            );

        } catch (IOException e) {

            throw new RuntimeException(
                    "文件读取失败：" + fileName,
                    e
            );
        }
    }
}