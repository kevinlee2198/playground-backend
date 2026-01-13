package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.FriendshipGraphQLDto;
import com.wilton.playground.user.domain.Friendship;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class FriendshipToFriendshipGraphQLDto implements Converter<Friendship, FriendshipGraphQLDto> {
    @Override
    public @Nullable FriendshipGraphQLDto convert(Friendship source) {
        FriendshipGraphQLDto destination = new FriendshipGraphQLDto();
        destination.setAddresseeId(source.getAddressee().getId());
        destination.setRequesterId(source.getRequester().getId());
        destination.setFriendshipStatus(source.getFriendshipStatus());
        return destination;
    }
}
