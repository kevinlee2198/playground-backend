package com.wilton.playground.resource.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.resource.controller.dto.FileResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import org.junit.jupiter.api.Test;

class ResourceMetadataToResourceGraphQLDtoTest {

    private final ResourceMetadataToResourceGraphQLDto converter = new ResourceMetadataToResourceGraphQLDto();

    private ResourceGraphQLDto convert(String mimeType) {
        ResourceMetadata row = new ResourceMetadata();
        row.setMimeType(mimeType);
        return converter.convert(row);
    }

    @Test
    void image_isImageResource() {
        assertThat(convert("image/gif")).isInstanceOf(ImageResourceGraphQLDto.class);
    }

    @Test
    void video_isFileResource() {
        assertThat(convert("video/webm")).isInstanceOf(FileResourceGraphQLDto.class);
    }

    @Test
    void theNameSaysWhatTheFileIs() {
        assertThat(convert("image/jpeg").getFilename()).isEqualTo("photo.jpg");
        assertThat(convert("video/quicktime").getFilename()).isEqualTo("video.mov");
    }

    @Test
    void nullType_isFileResource() {
        assertThat(convert(null)).isInstanceOf(FileResourceGraphQLDto.class);
    }

    @Test
    void unknownType_isFileResource() {
        assertThat(convert("image/svg+xml")).isInstanceOf(FileResourceGraphQLDto.class);
    }
}
