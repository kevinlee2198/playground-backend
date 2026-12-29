package com.wilton.playground.core.service;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;

/**
 * A game whose row the running transaction has locked for writing, after the league or group it belongs to. A command
 * that writes a game takes one instead of an id. Only {@link GameWriteGate#lockForWrite} makes one, and it is good for
 * that transaction only.
 */
public final class LockedGame {

    private final Game game;
    private final GameParentLock parentLock;

    LockedGame(Game game, GameParentLock parentLock) {
        parentLock.requireCovers(game);
        this.game = game;
        this.parentLock = parentLock;
    }

    public Game game() {
        return game;
    }

    public GameParentLock parentLock() {
        return parentLock;
    }

    public boolean isParentArchived() {
        return parentLock.readOnlyGameIds().contains(game.getId());
    }

    /** Call after the permission check (not found → permission → read-only → state). */
    public void requireWritable(GameWriteKind kind) {
        if (isParentArchived() && GameWriteGate.REFUSED_WHEN_PARENT_ARCHIVED.contains(kind)) {
            throw new GameReadOnlyException();
        }
    }
}
