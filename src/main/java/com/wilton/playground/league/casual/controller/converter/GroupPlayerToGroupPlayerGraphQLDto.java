package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.GroupPlayerGraphQLDto;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GroupPlayerToGroupPlayerGraphQLDto implements Converter<GroupPlayer, GroupPlayerGraphQLDto> {

    @Override
    public @Nullable GroupPlayerGraphQLDto convert(GroupPlayer source) {
        GroupPlayerGraphQLDto dto = new GroupPlayerGraphQLDto();
        dto.setId(source.getId());
        dto.setGroupId(source.getGroupId());
        dto.setUserId(source.getUserId());
        dto.setDisplayName(source.getDisplayName());
        dto.setStatus(source.getStatus());
        return dto;
    }
}
