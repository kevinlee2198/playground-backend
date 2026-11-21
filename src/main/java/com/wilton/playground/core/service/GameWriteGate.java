package com.wilton.playground.core.service;

import static com.wilton.playground.core.service.GameWriteKind.CANCEL;
import static com.wilton.playground.core.service.GameWriteKind.DELETE;
import static com.wilton.playground.core.service.GameWriteKind.EDIT;
import static com.wilton.playground.core.service.GameWriteKind.END;
import static com.wilton.playground.core.service.GameWriteKind.FINALIZE;
import static com.wilton.playground.core.service.GameWriteKind.INVITE;
import static com.wilton.playground.core.service.GameWriteKind.ROSTER;
import static com.wilton.playground.core.service.GameWriteKind.SCORES;
import static com.wilton.playground.core.service.GameWriteKind.START;
import static com.wilton.playground.core.service.GameWriteKind.STATS;
import static com.wilton.playground.core.service.GameWriteKind.UNFINALIZE;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.repository.GameParentRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParentArchiveLookup.ArchivedParents;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Every gated core game write calls lockParentsOf first, before any game, team-instance or series row lock: an archive
 * locks its parent (league or group) row first, then its series (a group) and its games. An internal caller that
 * already holds another row lock must take the parent lock before it, or must not call a gated method.
 */
@Component
public class GameWriteGate {

    /**
     * The kinds refused on a game whose parent is archived: the one server-side switch point for each default.
     * PO marks a product-owner decision; "controller default" marks a default the product owner may override.
     */
    public static final Set<GameWriteKind> REFUSED_WHEN_PARENT_ARCHIVED = Collections.unmodifiableSet(EnumSet.of(
            EDIT, // PO (time, place)
            DELETE, // PO
            START, // PO
            END, // PO
            CANCEL, // PO
            FINALIZE, // controller default: marking results final changes the record
            UNFINALIZE, // controller default: reopening results changes the record (a void in effect)
            SCORES, // controller default: score edits change the record
            STATS, // controller default: stat edits change the record
            ROSTER, // PO
            INVITE)); // controller default: a new invitation brings someone into the game

    private final GameRepository gameRepository;
    private final GameParentArchiveLookup lookup;

    @Autowired
    public GameWriteGate(GameRepository gameRepository, GameParentArchiveLookup lookup) {
        this.gameRepository = gameRepository;
        this.lookup = lookup;
    }

    /**
     * Reads the games' parent ids without loading a game, share-locks the parents, and returns which games are
     * read-only. Empty input takes no query and no lock.
     */
    public GameParentLock lockParentsOf(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return new GameParentLock(Map.of(), Set.of());
        }
        Map<Long, GameParent> parentsByGameId = new HashMap<>();
        for (GameParentRow row : gameRepository.findParentsByIdIn(gameIds)) {
            parentsByGameId.put(row.getId(), new GameParent(row.getLeagueId(), row.getGroupId()));
        }
        ArchivedParents archived =
                lookup.lockArchived(leagueIds(parentsByGameId.values()), groupIds(parentsByGameId.values()));
        return new GameParentLock(parentsByGameId, readOnly(parentsByGameId, archived));
    }

    /**
     * The read-only games among {@code games}, read without locks: for display only, never for a write decision. No
     * query when no game has a parent.
     */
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

    /** A game's parent ids, as its columns hold them; at most one is set. */
    public record GameParent(Long leagueId, Long groupId) {

        private boolean isArchivedIn(ArchivedParents archived) {
            return leagueId != null && archived.leagueIds().contains(leagueId)
                    || groupId != null && archived.groupIds().contains(groupId);
        }
    }

    /** The parents locked for some games, by game id, and which of those games are read-only. */
    public record GameParentLock(Map<Long, GameParent> parentsByGameId, Set<Long> readOnlyGameIds) {

        public GameParentLock {
            parentsByGameId = Map.copyOf(parentsByGameId);
            readOnlyGameIds = Set.copyOf(readOnlyGameIds);
        }

        /**
         * Throws {@link GameParentLockMismatchException} unless the pre-read covered the loaded {@code game} with the
         * parent it has now. Call right after the game is loaded (locked or not). Parent columns are written only at
         * insert, so this fires only for a game inserted between the pre-read and the load; the transaction then
         * rolls back with nothing written.
         */
        public void requireCovers(Game game) {
            GameParent parent = parentsByGameId.get(game.getId());
            if (!new GameParent(game.getLeagueId(), game.getGroupId()).equals(parent)) {
                throw new GameParentLockMismatchException(game.getId());
            }
        }

        /** Call after the permission check (not found → permission → read-only → state). */
        public void requireWritable(Long gameId, GameWriteKind... kinds) {
            if (isRefused(gameId, Arrays.asList(kinds))) {
                throw new GameReadOnlyException(gameId);
            }
        }

        /** The batch form: throws for the lowest read-only game id whose kinds are refused. */
        public void requireWritable(Map<Long, Set<GameWriteKind>> kindsByGameId) {
            kindsByGameId.entrySet().stream()
                    .filter(entry -> isRefused(entry.getKey(), entry.getValue()))
                    .map(Map.Entry::getKey)
                    .min(Long::compare)
                    .ifPresent(gameId -> {
                        throw new GameReadOnlyException(gameId);
                    });
        }

        private boolean isRefused(Long gameId, Collection<GameWriteKind> kinds) {
            return readOnlyGameIds.contains(gameId) && kinds.stream().anyMatch(REFUSED_WHEN_PARENT_ARCHIVED::contains);
        }
    }
}
