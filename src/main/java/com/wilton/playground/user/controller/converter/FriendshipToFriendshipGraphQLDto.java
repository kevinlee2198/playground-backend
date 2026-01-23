package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.FriendshipGraphQLDto;
import com.wilton.playground.user.domain.Friendship;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class FriendshipToFriendshipGraphQLDto implements Converter<Friendship, FriendshipGraphQLDto> {
    @Override
    public @Nullable FriendshipGraphQLDto convert(Friendship source) {
        FriendshipGraphQLDto destination = new FriendshipGraphQLDto();
        destination.setId(source.getId());
        PlaygroundUserToPlaygroundUserGraphQLDto userConverter = new PlaygroundUserToPlaygroundUserGraphQLDto();

        destination.setAddressee(userConverter.convert(source.getAddressee()));
        destination.setRequester(userConverter.convert(source.getRequester()));
        destination.setFriendshipStatus(source.getFriendshipStatus());
        destination.setCreatedDate(source.getCreatedDate());
        return destination;
    }
}
