package com.footballay.core.config;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import tools.jackson.module.kotlin.KotlinFeature;
import tools.jackson.module.kotlin.KotlinModule;
import tools.jackson.databind.ext.javatime.ser.ZonedDateTimeSerializer;
import tools.jackson.module.blackbird.BlackbirdModule;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.cfg.DateTimeFeature;
import org.springframework.context.annotation.Configuration;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

@Configuration
public class JacksonConfig {

    @Bean
    public JsonMapper objectMapper() {
        KotlinModule kotlinModule = new KotlinModule.Builder()
                .enable(KotlinFeature.StrictNullChecks)
                .build();
        SimpleModule timeModule = new SimpleModule();
        timeModule.addSerializer(ZonedDateTime.class, new ZonedDateTimeSerializer(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        return JsonMapper.builderWithJackson2Defaults()
                .addModule(kotlinModule)
                .addModule(new BlackbirdModule())
                .addModule(timeModule)
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
    }
}
