package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.resource.domain.ResourceMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GameMediaToGameMediaGraphQLDto implements Converter<GameMedia, GameMediaGraphQLDto> {
    @Override
    public @Nullable GameMediaGraphQLDto convert(GameMedia source) {
        GameMediaGraphQLDto dto = new GameMediaGraphQLDto();
        dto.setId(source.getId());
        dto.setGameId(source.getGame().getId());
        dto.setUserId(source.getAddedBy().getId());
        dto.setType(source.getType());
        dto.setSource(source.getSource());
        ResourceMetadata resource = source.getResource();
        dto.setResourceId(resource == null ? null : resource.getId());
        dto.setUrl(source.getUrl());
        dto.setEmbedUrl(source.getEmbedUrl());
        dto.setEmbedWidth(source.getEmbedWidth());
        dto.setEmbedHeight(source.getEmbedHeight());
        dto.setThumbnailUrl(source.getThumbnailUrl());
        dto.setTitle(source.getTitle());
        dto.setDescription(source.getDescription());
        dto.setCreatedAt(source.getCreatedDate());
        dto.setUpdatedAt(source.getLastModifiedDate());
        return dto;
    }
}
