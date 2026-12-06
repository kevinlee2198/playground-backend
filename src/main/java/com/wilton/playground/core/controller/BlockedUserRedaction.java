package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;

final class BlockedUserRedaction {

    private BlockedUserRedaction() {}

    static UserGraphQLDto redactIfBlocked(UserGraphQLDto userDto, BlockedUserContext blockedUserContext) {
        if (userDto == null || userDto.getId() == null || !blockedUserContext.isBlocked(userDto.getId())) {
            return userDto;
        }
        UserGraphQLDto redacted = new UserGraphQLDto();
        redacted.setId(userDto.getId());
        return redacted;
    }
}
