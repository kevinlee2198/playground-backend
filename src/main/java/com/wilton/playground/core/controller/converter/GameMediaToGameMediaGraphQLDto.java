package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.domain.GameMedia;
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
        dto.setResourceId(source.getResource().map(r -> r.getId()).orElse(null));
        dto.setUrl(source.getUrl());
        dto.setEmbedUrl(source.getEmbedUrl().orElse(null));
        dto.setEmbedWidth(source.getEmbedWidth().orElse(null));
        dto.setEmbedHeight(source.getEmbedHeight().orElse(null));
        dto.setThumbnailUrl(source.getThumbnailUrl().orElse(null));
        dto.setTitle(source.getTitle().orElse(null));
        dto.setDescription(source.getDescription().orElse(null));
        dto.setCreatedAt(source.getCreatedDate());
        dto.setUpdatedAt(source.getLastModifiedDate());
        return dto;
    }
}
