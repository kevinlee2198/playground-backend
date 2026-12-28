package com.wilton.playground.core.service;

import static org.mockito.ArgumentMatchers.argThat;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameWriteGate.GameParent;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class GameParentLocks {

    private GameParentLocks() {}

    public static GameParentLock writable(Collection<Long> gameIds) {
        Map<Long, GameParent> parents = new HashMap<>();
        gameIds.forEach(id -> parents.put(id, new GameParent(null, null)));
        return new GameParentLock(parents, Set.of());
    }

    public static GameParentLock parentLock(Set<Long> readOnlyGameIds, Game... games) {
        Map<Long, GameParent> parents = new HashMap<>();
        for (Game game : games) {
            parents.put(game.getId(), new GameParent(game.getLeagueId(), game.getGroupId()));
        }
        return new GameParentLock(parents, readOnlyGameIds);
    }

    public static LockedGame locked(Game game) {
        return new LockedGame(game, parentLock(Set.of(), game));
    }

    public static LockedGame lockedReadOnly(Game game) {
        return new LockedGame(game, parentLock(Set.of(game.getId()), game));
    }

    public static LockedGame lockOf(Game game) {
        return argThat(locked -> locked != null && locked.game() == game);
    }
}
