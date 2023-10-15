package com.wilton.playground.common.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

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
        } catch (final JsonProcessingException e) {
            logger.error("JSON writing error", e);
        }

        return customerInfoJson;
    }

    @Override
    public Map<String, Object> convertToEntityAttribute(String dbData) {
        Map<String, Object> customerInfo = new HashMap<>();
        try {
            customerInfo = new ObjectMapper().readValue(dbData, new TypeReference<HashMap<String, Object>>() {
            });
        } catch (final IOException e) {
            logger.error("JSON reading error", e);
        }

        return customerInfo;
    }
}
