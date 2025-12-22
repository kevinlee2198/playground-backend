package com.wilton.playground.common.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Converter for converting map into string to database column
 */
@Converter
public class EntityAttributeConverter implements AttributeConverter<Map<String, Object>, String> {
    private static final Logger logger = LoggerFactory.getLogger(EntityAttributeConverter.class);

    @Override
    public String convertToDatabaseColumn(Map<String, Object> attribute) {
        String customerInfoJson = null;
        try {
            customerInfoJson = new ObjectMapper().writeValueAsString(attribute);
        } catch (final JacksonException e) {
            logger.error("JSON writing error", e);
        }

        return customerInfoJson;
    }

    @Override
    public Map<String, Object> convertToEntityAttribute(String dbData) {
        Map<String, Object> customerInfo = new HashMap<>();
        try {
            customerInfo = new ObjectMapper().readValue(dbData, new TypeReference<HashMap<String, Object>>() {});
        } catch (final JacksonException e) {
            logger.error("JSON reading error", e);
        }

        return customerInfo;
    }
}
