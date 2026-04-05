package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.repository.UserBlockRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class BlockedUserContextFactory implements BlockedUserContext.Factory {

    private final UserBlockRepository userBlockRepository;

    @Autowired
    public BlockedUserContextFactory(UserBlockRepository userBlockRepository) {
        this.userBlockRepository = userBlockRepository;
    }

    @Override
    public BlockedUserContext create(String principalId) {
        return new BlockedUserContextImpl(principalId, userBlockRepository);
    }
}
