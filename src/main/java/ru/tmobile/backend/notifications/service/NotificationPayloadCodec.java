package ru.tmobile.backend.notifications.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class NotificationPayloadCodec {

    private static final TypeReference<Map<String, String>> DATA_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;

    public String encode(Map<String, String> data) {
        return objectMapper.writeValueAsString(data == null ? Map.of() : data);
    }

    public Map<String, String> decode(String data) {
        if (data == null || data.isBlank()) {
            return Map.of();
        }
        return new LinkedHashMap<>(objectMapper.readValue(data, DATA_TYPE));
    }
}
