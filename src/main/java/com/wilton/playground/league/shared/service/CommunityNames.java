package com.wilton.playground.league.shared.service;

import com.wilton.playground.league.exception.EmptyNameException;
import org.springframework.util.StringUtils;

public final class CommunityNames {

    private CommunityNames() {}

    public static void requireText(String name) {
        if (!StringUtils.hasText(name)) {
            throw new EmptyNameException();
        }
    }
}
