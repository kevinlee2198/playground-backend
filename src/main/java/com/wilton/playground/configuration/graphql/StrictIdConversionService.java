package com.wilton.playground.configuration.graphql;

import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.convert.TypeDescriptor;

final class StrictIdConversionService extends ApplicationConversionService {

    @Override
    public Object convert(Object source, TypeDescriptor sourceType, TypeDescriptor targetType) {
        if (source instanceof String text && targetType.getObjectType() == Long.class) {
            return parseId(text);
        }
        return super.convert(source, sourceType, targetType);
    }

    // Not a ConversionFailedException: Spring's TypeConverterDelegate answers that by retrying with its default
    // CustomNumberEditor, which reads "" as null and accepts padded and hex numbers.
    private static long parseId(String text) {
        if (!text.chars().allMatch(c -> c >= '0' && c <= '9')) {
            throw new IllegalArgumentException("Not a plain decimal id");
        }
        return Long.parseLong(text);
    }
}
