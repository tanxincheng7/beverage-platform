package com.beverage.platform.common.json;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * Jackson 3 全局序列化配置：
 * <ul>
 *   <li>BigDecimal 统一输出 JSON 字符串（toPlainString），避免前端 JS 精度丢失</li>
 *   <li>LocalDateTime 统一输出 yyyy-MM-dd HH:mm:ss（Asia/Shanghai）</li>
 * </ul>
 */
@Configuration
public class JacksonConfig {

    public static final String DATE_TIME_PATTERN = "yyyy-MM-dd HH:mm:ss";
    public static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern(DATE_TIME_PATTERN);

    @Bean
    public JsonMapperBuilderCustomizer beverageJacksonCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule("beverage-platform-json-module");
            module.addSerializer(BigDecimal.class, new BigDecimalPlainStringSerializer());
            module.addDeserializer(BigDecimal.class, new BigDecimalFlexibleDeserializer());
            module.addSerializer(LocalDateTime.class, new LocalDateTimeStringSerializer());
            module.addDeserializer(LocalDateTime.class, new LocalDateTimeStringDeserializer());
            builder.addModule(module);
        };
    }

    /** BigDecimal -> JSON 字符串（不做科学计数法） */
    public static class BigDecimalPlainStringSerializer extends ValueSerializer<BigDecimal> {
        @Override
        public void serialize(BigDecimal value, JsonGenerator gen, SerializationContext ctxt) throws JacksonException {
            gen.writeString(value.toPlainString());
        }
    }

    /** JSON 数字或字符串 -> BigDecimal */
    public static class BigDecimalFlexibleDeserializer extends ValueDeserializer<BigDecimal> {
        @Override
        public BigDecimal deserialize(JsonParser p, DeserializationContext ctxt) throws JacksonException {
            JsonToken token = p.currentToken();
            if (token == JsonToken.VALUE_NUMBER_FLOAT || token == JsonToken.VALUE_NUMBER_INT) {
                return p.getDecimalValue();
            }
            if (token == JsonToken.VALUE_STRING) {
                String text = p.getString().trim();
                if (text.isEmpty()) {
                    return null;
                }
                try {
                    return new BigDecimal(text);
                } catch (NumberFormatException ex) {
                    throw ctxt.weirdStringException(text, BigDecimal.class, "无法解析为 BigDecimal");
                }
            }
            return (BigDecimal) ctxt.handleUnexpectedToken(BigDecimal.class, p);
        }
    }

    /** LocalDateTime -> "yyyy-MM-dd HH:mm:ss" */
    public static class LocalDateTimeStringSerializer extends ValueSerializer<LocalDateTime> {
        @Override
        public void serialize(LocalDateTime value, JsonGenerator gen, SerializationContext ctxt) throws JacksonException {
            gen.writeString(value.format(DATE_TIME_FORMATTER));
        }
    }

    /** "yyyy-MM-dd HH:mm:ss"（兼容 ISO-8601） -> LocalDateTime */
    public static class LocalDateTimeStringDeserializer extends ValueDeserializer<LocalDateTime> {
        @Override
        public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) throws JacksonException {
            if (p.currentToken() == JsonToken.VALUE_STRING) {
                String text = p.getString().trim();
                if (text.isEmpty()) {
                    return null;
                }
                try {
                    return LocalDateTime.parse(text, DATE_TIME_FORMATTER);
                } catch (DateTimeParseException ignored) {
                    try {
                        return LocalDateTime.parse(text);
                    } catch (DateTimeParseException ex) {
                        throw ctxt.weirdStringException(text, LocalDateTime.class, "无法解析为 LocalDateTime");
                    }
                }
            }
            return (LocalDateTime) ctxt.handleUnexpectedToken(LocalDateTime.class, p);
        }
    }
}
