package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;

/**
 * Lets core ask whether somebody may give a group a game without depending on the module that owns groups.
 * Implemented by the league module.
 */
public interface GroupGameAdmission {

    /**
     * Share-locks the group until the caller's transaction ends, so that it is not archived and the person does not
     * leave it before the game is stored, and refuses with an {@code AccessDeniedException} unless the person may add a
     * game. The refusal is the same for a group that is missing, archived or not theirs. Call it before the first
     * game lock, or for a group {@link GameWriteGate#lockForWrite(Long, Long)} locked already.
     */
    void requireMayAddGame(Long groupId, PlaygroundPrincipal principal);
}
