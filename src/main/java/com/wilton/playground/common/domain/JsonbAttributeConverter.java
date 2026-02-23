package com.wilton.playground.common.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.sql.SQLException;
import org.postgresql.util.PGobject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Converter
public class JsonbAttributeConverter implements AttributeConverter<Object, PGobject> {
    private static final Logger logger = LoggerFactory.getLogger(JsonbAttributeConverter.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public PGobject convertToDatabaseColumn(Object attribute) {
        PGobject pgObject = new PGobject();
        pgObject.setType("jsonb");
        try {
            pgObject.setValue(attribute == null ? null : objectMapper.writeValueAsString(attribute));
        } catch (final JacksonException | SQLException e) {
            logger.error("JSON writing error", e);
        }
        return pgObject;
    }

    @Override
    public Object convertToEntityAttribute(PGobject dbData) {
        if (dbData == null || dbData.getValue() == null) {
            return null;
        }
        try {
            return objectMapper.readValue(dbData.getValue(), Object.class);
        } catch (final JacksonException e) {
            logger.error("JSON reading error", e);
            return null;
        }
    }
}
