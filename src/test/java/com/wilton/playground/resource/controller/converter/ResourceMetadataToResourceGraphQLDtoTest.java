package com.wilton.playground.resource.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.VideoResourceGraphQLDto;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ResourceMetadataToResourceGraphQLDtoTest {

    private final ResourceMetadataToResourceGraphQLDto converter = new ResourceMetadataToResourceGraphQLDto();

    private ResourceGraphQLDto convert(FileFormat format) {
        ResourceMetadata row = new ResourceMetadata();
        row.setFormat(format);
        return converter.convert(row);
    }

    @ParameterizedTest
    @CsvSource({"JPEG, image/jpeg", "PNG, image/png", "WEBP, image/webp", "GIF, image/gif"})
    void picture_isImageResource_withItsMimeType(FileFormat format, String mimeType) {
        assertThat(convert(format))
                .isInstanceOf(ImageResourceGraphQLDto.class)
                .extracting(ResourceGraphQLDto::getMimeType)
                .isEqualTo(mimeType);
    }

    @ParameterizedTest
    @CsvSource({"MP4, video/mp4", "QUICKTIME, video/quicktime", "WEBM, video/webm"})
    void video_isVideoResource_withItsMimeType(FileFormat format, String mimeType) {
        assertThat(convert(format))
                .isInstanceOf(VideoResourceGraphQLDto.class)
                .extracting(ResourceGraphQLDto::getMimeType)
                .isEqualTo(mimeType);
    }
}
