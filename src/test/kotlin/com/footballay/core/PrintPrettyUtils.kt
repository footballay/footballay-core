package com.footballay.core

import tools.jackson.databind.ObjectMapper

fun prettyPrintJson(
    objectMapper: ObjectMapper,
    response: Any,
): String = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(response)
