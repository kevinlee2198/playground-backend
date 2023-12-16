package com.wilton.playground.common.security;

import com.wilton.playground.common.util.EnumUtil;

import java.util.Locale;

/**
 * Roles that a user can have
 */
public enum PlaygroundRole {
    USER,
    ADMIN;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static PlaygroundRole fromStringIgnoreCase(String enumName) {
        return EnumUtil.valueOfIgnoreCase(PlaygroundRole.class, enumName);
    }
}
