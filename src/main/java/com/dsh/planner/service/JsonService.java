package com.dsh.planner.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

public class JsonService {

    private final ObjectMapper objectMapper;

    public JsonService() {
        objectMapper = new ObjectMapper();

        objectMapper.enable(
                SerializationFeature.INDENT_OUTPUT
        );
    }

    /**
     * Java 对象转换成 JSON。
     */
    public String toJson(Object object) {

        try {

            return objectMapper.writeValueAsString(object);

        } catch (Exception e) {

            throw new RuntimeException(
                    "JSON 序列化失败",
                    e
            );
        }
    }

    /**
     * JSON 转换成 Java 对象。
     */
    public <T> T fromJson(
            String json,
            Class<T> clazz) {

        try {

            return objectMapper.readValue(
                    json,
                    clazz
            );

        } catch (Exception e) {

            throw new RuntimeException(
                    "JSON 反序列化失败",
                    e
            );
        }
    }

    /**
     * JSON 转换成 Java 对象（泛型集合等场景）。
     */
    public <T> T fromJson(
            String json,
            TypeReference<T> typeReference) {

        try {

            return objectMapper.readValue(
                    json,
                    typeReference
            );

        } catch (Exception e) {

            throw new RuntimeException(
                    "JSON 反序列化失败",
                    e
            );
        }
    }
}