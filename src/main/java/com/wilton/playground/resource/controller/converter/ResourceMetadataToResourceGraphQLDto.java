package com.wilton.playground.resource.controller.converter;

import com.wilton.playground.resource.controller.dto.FileResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ResourceMetadataToResourceGraphQLDto implements Converter<ResourceMetadata, ResourceGraphQLDto> {
    @Override
    public @Nullable ResourceGraphQLDto convert(ResourceMetadata source) {
        ResourceGraphQLDto dto;
        boolean isImage = FileFormat.fromMime(source.getMimeType())
                .filter(format -> format.category() == FileFormat.Category.IMAGE)
                .isPresent();
        if (isImage) {
            dto = new ImageResourceGraphQLDto();
        } else {
            dto = new FileResourceGraphQLDto();
        }
        dto.setId(source.getId());
        dto.setFilename(source.getFilename());
        dto.setSize(source.getSize());
        dto.setMimeType(source.getMimeType());
        dto.setCreatedDate(source.getCreatedDate());
        // downloadUrl is NOT set here — it's resolved lazily by a field resolver
        return dto;
    }
}
