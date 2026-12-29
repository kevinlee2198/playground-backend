package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.util.Ids;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.convert.TypeDescriptor;

final class StrictIdConversionService extends ApplicationConversionService {

    @Override
    public Object convert(Object source, TypeDescriptor sourceType, TypeDescriptor targetType) {
        if (source instanceof String text && targetType.getObjectType() == Long.class) {
            // Not a ConversionFailedException: Spring's TypeConverterDelegate answers that by retrying with its default
            // CustomNumberEditor, which reads "" as null and accepts padded and hex numbers.
            return Ids.parse(text).orElseThrow(() -> new IllegalArgumentException("Not a plain decimal id"));
        }
        return super.convert(source, sourceType, targetType);
    }
}
