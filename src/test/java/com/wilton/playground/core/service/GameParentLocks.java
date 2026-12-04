package com.wilton.playground.core.service;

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
}
