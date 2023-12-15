package com.wilton.playground.common.security;

import com.wilton.playground.common.util.EnumUtil;

import java.util.Locale;

/**
 * Actions that can be performed on a resource
 */
public enum PlaygroundResourceAction {
    READ,
    CREATE,
    UPDATE,
    DELETE;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static PlaygroundResourceAction fromStringIgnoreCase(String enumName) {
        return EnumUtil.valueOfIgnoreCase(PlaygroundResourceAction.class, enumName);
    }
}
