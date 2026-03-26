package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.domain.FollowRequest;
import org.springframework.core.convert.converter.Converter;

public class FollowRequestToFollowRequestGraphQLDto implements Converter<FollowRequest, FollowRequestGraphQLDto> {

    @Override
    public FollowRequestGraphQLDto convert(FollowRequest source) {
        FollowRequestGraphQLDto dto = new FollowRequestGraphQLDto();
        dto.setId(source.getId());
        dto.setRequesterId(source.getRequester().getId());
        dto.setTargetId(source.getTarget().getId());
        dto.setCreatedDate(source.getCreatedDate());
        return dto;
    }
}
