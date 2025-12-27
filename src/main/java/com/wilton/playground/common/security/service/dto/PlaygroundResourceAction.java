package com.wilton.playground.common.security.service.dto;

import com.wilton.playground.common.util.EnumUtil;
import java.util.Locale;

public enum PlaygroundResourceAction {
    READ,
    CREATE,
    UPDATE,
    DELETE,
    START,
    END;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static PlaygroundResourceAction fromStringIgnoreCase(String enumName) {
        return EnumUtil.valueOfIgnoreCase(PlaygroundResourceAction.class, enumName);
    }
}
