package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import org.springframework.core.convert.converter.Converter;

public class GroupToGroupGraphQLDto implements Converter<Group, GroupGraphQLDto> {

    @Override
    public GroupGraphQLDto convert(Group source) {
        GroupGraphQLDto dto = new GroupGraphQLDto();
        dto.setId(source.getId());
        dto.setName(source.getName());
        dto.setSportType(source.getSportType());
        dto.setSportSubtype(source.getSportSubtype());
        dto.setDescription(source.getDescription());
        dto.setStatus(source.isArchived() ? GroupStatus.ARCHIVED : GroupStatus.ACTIVE);
        dto.setArchivedAt(source.getArchivedAt());
        dto.setTimezone(source.getTimezone());
        dto.setCreatedByUserId(source.getCreatedByUserId());
        return dto;
    }
}
