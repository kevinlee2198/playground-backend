package com.wilton.playground.core.service;

import static com.wilton.playground.core.service.GameWriteKind.CANCEL;
import static com.wilton.playground.core.service.GameWriteKind.DELETE;
import static com.wilton.playground.core.service.GameWriteKind.EDIT;
import static com.wilton.playground.core.service.GameWriteKind.END;
import static com.wilton.playground.core.service.GameWriteKind.FINALIZE;
import static com.wilton.playground.core.service.GameWriteKind.INVITE;
import static com.wilton.playground.core.service.GameWriteKind.ROSTER;
import static com.wilton.playground.core.service.GameWriteKind.START;
import static com.wilton.playground.core.service.GameWriteKind.STATS;
import static com.wilton.playground.core.service.GameWriteKind.UNFINALIZE;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.repository.GameParentRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParentArchiveLookup.ArchivedParents;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every gated core game write calls lockForWrite first, before any game, side or series row lock: an archive
 * locks its parent (league or group) row first, then its series (a group) and its games. An internal caller that
 * already holds another row lock must take the parent lock before it, or must not call a gated method.
 */
@Component
public class GameWriteGate {

    static final Set<GameWriteKind> REFUSED_WHEN_PARENT_ARCHIVED = Collections.unmodifiableSet(
            EnumSet.of(EDIT, DELETE, START, END, CANCEL, FINALIZE, UNFINALIZE, STATS, ROSTER, INVITE));

    private final GameRepository gameRepository;
    private final GameParentArchiveLookup lookup;

    @Autowired
    public GameWriteGate(GameRepository gameRepository, GameParentArchiveLookup lookup) {
        this.gameRepository = gameRepository;
        this.lookup = lookup;
    }

    /**
     * Share-locks the league or group of the game, then locks the game for writing. Empty for a game that is gone. Ask
     * for permission after it, because a role can depend on what the lock protects. Load no game before it in the
     * transaction, unless the transaction inserted or locked it itself: Hibernate would keep the values of the first
     * load, not those of the locked row.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<LockedGame> lockForWrite(Long gameId) {
        GameParentLock parentLock = lockParentsOf(List.of(gameId));
        return gameRepository.findWithLockById(gameId).map(game -> new LockedGame(game, parentLock));
    }

    /**
     * {@link #lockForWrite(Long)} for a game that moves into a group: share-locks that group together with the league or
     * group the game belongs to now, in id order, so that two moves in opposite directions never wait for each other.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<LockedGame> lockForWrite(Long gameId, Long newGroupId) {
        GameParentLock parentLock = lockParentsOf(List.of(gameId), Set.of(newGroupId));
        return gameRepository.findWithLockById(gameId).map(game -> new LockedGame(game, parentLock));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<LockedGame> lockForWrite(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return List.of();
        }
        GameParentLock parentLock = lockParentsOf(gameIds);
        return gameRepository.findWithLockByIdInOrderByIdAsc(gameIds).stream()
                .map(game -> new LockedGame(game, parentLock))
                .toList();
    }

    /**
     * Reads the games' parent ids without loading a game, share-locks the parents, and returns which games are
     * read-only. Empty input takes no query and no lock. For a save of statistics, which share-locks its games; a
     * write of a game goes through {@link #lockForWrite}.
     */
    public GameParentLock lockParentsOf(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return new GameParentLock(Map.of(), Set.of());
        }
        return lockParentsOf(gameIds, Set.of());
    }

    private GameParentLock lockParentsOf(Collection<Long> gameIds, Set<Long> newGroupIds) {
        Map<Long, GameParent> parentsByGameId = new HashMap<>();
        for (GameParentRow row : gameRepository.findParentsByIdIn(gameIds)) {
            parentsByGameId.put(row.getId(), new GameParent(row.getLeagueId(), row.getGroupId()));
        }
        Set<Long> groupIds = new HashSet<>(groupIds(parentsByGameId.values()));
        groupIds.addAll(newGroupIds);
        ArchivedParents archived = lookup.lockArchived(leagueIds(parentsByGameId.values()), groupIds);
        return new GameParentLock(parentsByGameId, readOnly(parentsByGameId, archived));
    }

    /**
     * Takes a share lock on these games in id order. Call right after {@link #lockParentsOf} and before loading any
     * of them; statistic saves use it so that a save and a roster write on the same game wait for each other. A
     * transaction holding this lock must not write the game row or take findWithLockById on it; two concurrent savers
     * would deadlock on the upgrade.
     */
    public void shareLockGames(Collection<Long> gameIds) {
        if (!gameIds.isEmpty()) {
            gameRepository.findWithShareLockByIdInOrderByIdAsc(gameIds);
        }
    }

    public static boolean isRefusedWhenArchived(GameWriteKind kind, GameStatus status) {
        boolean deletesACancelledGame = kind == DELETE && status == GameStatus.CANCELLED;
        return !deletesACancelledGame && REFUSED_WHEN_PARENT_ARCHIVED.contains(kind);
    }

    public Set<Long> readOnlyGameIds(Collection<Game> games) {
        Map<Long, GameParent> parentsByGameId = new HashMap<>();
        games.forEach(game -> parentsByGameId.put(game.getId(), new GameParent(game.getLeagueId(), game.getGroupId())));
        Set<Long> leagueIds = leagueIds(parentsByGameId.values());
        Set<Long> groupIds = groupIds(parentsByGameId.values());
        if (leagueIds.isEmpty() && groupIds.isEmpty()) {
            return Set.of();
        }
        return readOnly(parentsByGameId, lookup.archived(leagueIds, groupIds));
    }

    private static Set<Long> leagueIds(Collection<GameParent> parents) {
        return parents.stream()
                .map(GameParent::leagueId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private static Set<Long> groupIds(Collection<GameParent> parents) {
        return parents.stream()
                .map(GameParent::groupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private static Set<Long> readOnly(Map<Long, GameParent> parentsByGameId, ArchivedParents archived) {
        return parentsByGameId.entrySet().stream()
                .filter(entry -> entry.getValue().isArchivedIn(archived))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    public record GameParent(Long leagueId, Long groupId) {

        private boolean isArchivedIn(ArchivedParents archived) {
            return leagueId != null && archived.leagueIds().contains(leagueId)
                    || groupId != null && archived.groupIds().contains(groupId);
        }
    }

    public record GameParentLock(Map<Long, GameParent> parentsByGameId, Set<Long> readOnlyGameIds) {

        public GameParentLock {
            parentsByGameId = Map.copyOf(parentsByGameId);
            readOnlyGameIds = Set.copyOf(readOnlyGameIds);
        }

        /**
         * Throws {@link GameParentLockMismatchException} unless the pre-read covered the loaded {@code game} with the
         * parent it has now. Call right after the game is loaded (locked or not). It fires for a game that moved into a
         * group or out of one, or was inserted, between the pre-read and the load. It is a refusal, so the person tries
         * again; the transaction rolls back with nothing written.
         */
        public void requireCovers(Game game) {
            GameParent parent = parentsByGameId.get(game.getId());
            if (!new GameParent(game.getLeagueId(), game.getGroupId()).equals(parent)) {
                throw new GameParentLockMismatchException();
            }
        }
    }
}
