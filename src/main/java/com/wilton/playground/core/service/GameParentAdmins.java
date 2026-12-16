package com.wilton.playground.core.service;

import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Supplies the admins of a game's league or group: the people besides its owner and editors who may manage its
 * roster.
 */
public interface GameParentAdmins {

    /**
     * Active admins of the league (its ADMIN members and the active admins of its organization) or of the group (its
     * ADMIN members). Empty, without a query, when both ids are null.
     */
    Set<Long> adminIds(@Nullable Long leagueId, @Nullable Long groupId);
}
