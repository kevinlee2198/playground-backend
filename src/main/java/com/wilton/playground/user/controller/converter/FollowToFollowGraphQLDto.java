package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.FollowGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

@Component
public class FollowToFollowGraphQLDto implements Converter<Follow, FollowGraphQLDto> {
    @Override
    public FollowGraphQLDto convert(Follow source) {
        FollowGraphQLDto dto = new FollowGraphQLDto();
        dto.setId(source.getId());
        dto.setFollowerId(source.getFollower().getId());
        dto.setFollowingId(source.getFollowing().getId());
        dto.setCreatedDate(source.getCreatedDate());
        return dto;
    }
}
