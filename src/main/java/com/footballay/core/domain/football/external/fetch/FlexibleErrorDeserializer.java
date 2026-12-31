package com.footballay.core.domain.football.external.fetch;


import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.Map;

public class FlexibleErrorDeserializer extends ValueDeserializer<ApiError> {
    @Override
    public ApiError deserialize(JsonParser p, DeserializationContext ctxt) {
        JsonNode node = p.readValueAsTree();

        // 배열이면 에러 없음
        if (node.isArray()) {
            return new ApiError(new HashMap<>());
        }

        // 객체면 에러 있음
        if (node.isObject()) {
            Map<String, String> errorMap = new HashMap<>();
            node.properties().forEach(entry ->
                errorMap.put(entry.getKey(), entry.getValue().asString(""))
            );
            return new ApiError(errorMap);
        }

        return new ApiError(new HashMap<>());
    }
}
