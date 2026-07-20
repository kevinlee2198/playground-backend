package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.Group;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GroupToGroupGraphQLDto implements Converter<Group, GroupGraphQLDto> {

    @Override
    public @Nullable GroupGraphQLDto convert(Group source) {
        GroupGraphQLDto dto = new GroupGraphQLDto();
        dto.setId(source.getId());
        dto.setSlug(source.getSlug());
        dto.setName(source.getName());
        dto.setSportType(source.getSportType());
        dto.setSportSubtype(source.getSportSubtype());
        dto.setDescription(source.getDescription());
        dto.setVisibility(source.getVisibility());
        dto.setStatus(source.getStatus());
        dto.setTimezone(source.getTimezone());
        dto.setChatRoomId(source.getChatRoomId());
        dto.setLogoResourceId(source.getLogoResourceId());
        dto.setCreatedByUserId(source.getCreatedByUserId());
        dto.setVersion(source.getVersion());
        return dto;
    }
}
