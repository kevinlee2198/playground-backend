package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.user.repository.UserBlockRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class BlockedUserContextFactory implements BlockedUserContext.Factory {

    private static final String BLOCKED_USERS_ATTRIBUTE = "user.blockedUsers";

    private final UserBlockRepository userBlockRepository;

    @Autowired
    public BlockedUserContextFactory(UserBlockRepository userBlockRepository) {
        this.userBlockRepository = userBlockRepository;
    }

    @Override
    public BlockedUserContext forPrincipal(PlaygroundPrincipal principal) {
        if (SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return BlockedUserContext.empty();
        }
        return (BlockedUserContext) principal
                .attributes()
                .computeIfAbsent(
                        BLOCKED_USERS_ATTRIBUTE, _ -> new BlockedUserContextImpl(principal.id(), userBlockRepository));
    }
}
