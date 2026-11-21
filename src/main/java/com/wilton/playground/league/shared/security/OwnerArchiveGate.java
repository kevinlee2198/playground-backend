package com.wilton.playground.league.shared.security;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParentArchiveLookup;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Refuses joins and competition writes on an archived League or Group. As core's GameParentArchiveLookup, it also
 * share-locks the parents of a core game write and reports which are archived; core's GameWriteGate refuses the
 * write. Share-locks the owner row and decides from that query's result, so an archive that commits first is always
 * seen and an archive that arrives later waits for the caller's transaction. {@link #archivedIds}, and
 * {@link #archived} which delegates to it, are the unlocked status reads here: display helpers whose answer can be
 * stale by the time it is used, so they are not gates.
 */
@Component
public class OwnerArchiveGate implements GameParentArchiveLookup {

    private final LeagueRepository leagueRepository;
    private final GroupRepository groupRepository;
    private final GameRepository gameRepository;

    @Autowired
    public OwnerArchiveGate(
            LeagueRepository leagueRepository, GroupRepository groupRepository, GameRepository gameRepository) {
        this.leagueRepository = leagueRepository;
        this.groupRepository = groupRepository;
        this.gameRepository = gameRepository;
    }

    /**
     * The ids among {@code ownerIds} whose League or Group is archived: one unlocked query per call, none for
     * empty input. A plain read for display, never for a join or write decision: use
     * {@link #requireNotArchived} or {@link #lockArchived} there.
     */
    public Set<Long> archivedIds(OwnerType ownerType, Collection<Long> ownerIds) {
        if (ownerIds.isEmpty()) {
            return Set.of();
        }
        return switch (ownerType) {
            case LEAGUE -> leagueRepository.findIdsByIdInAndStatus(ownerIds, LeagueStatus.ARCHIVED);
            case GROUP -> groupRepository.findIdsByIdInAndStatus(ownerIds, GroupStatus.ARCHIVED);
        };
    }

    /**
     * Share-locks the owner row until the caller's transaction ends and returns whether it is archived, read from
     * the locked row: false when it is active or there is no such row. For a caller that must answer something else
     * first (its role check) and raise the archived answer later; {@link #requireNotArchived} otherwise.
     */
    public boolean lockArchived(OwnerType ownerType, Long ownerId) {
        return switch (ownerType) {
            case LEAGUE -> leagueRepository.lockArchivedForShare(ownerId).orElse(false);
            case GROUP -> groupRepository.lockArchivedForShare(ownerId).orElse(false);
        };
    }

    @Override
    public ArchivedParents lockArchived(Set<Long> leagueIds, Set<Long> groupIds) {
        Set<Long> archivedLeagueIds = lockArchivedInIdOrder(OwnerType.LEAGUE, leagueIds);
        Set<Long> archivedGroupIds = lockArchivedInIdOrder(OwnerType.GROUP, groupIds);
        return new ArchivedParents(archivedLeagueIds, archivedGroupIds);
    }

    @Override
    public ArchivedParents archived(Set<Long> leagueIds, Set<Long> groupIds) {
        return new ArchivedParents(archivedIds(OwnerType.LEAGUE, leagueIds), archivedIds(OwnerType.GROUP, groupIds));
    }

    private Set<Long> lockArchivedInIdOrder(OwnerType ownerType, Set<Long> ownerIds) {
        Set<Long> archivedIds = new HashSet<>();
        for (Long ownerId : new TreeSet<>(ownerIds)) {
            if (lockArchived(ownerType, ownerId)) {
                archivedIds.add(ownerId);
            }
        }
        return archivedIds;
    }

    /**
     * Throws {@link LeagueArchivedException} or {@link GroupArchivedException} when the owner is
     * archived. The decision comes from the share-locked row, never from an entity the caller
     * already loaded. A missing row passes, so the caller's own not-found handling stays in charge.
     * Call it inside the caller's transaction, after the caller's authorization checks and before
     * its first write or child-row lock. Re-locking in the same transaction is a no-op.
     */
    public void requireNotArchived(OwnerType ownerType, Long ownerId) {
        if (lockArchived(ownerType, ownerId)) {
            throw switch (ownerType) {
                case LEAGUE -> new LeagueArchivedException(ownerId);
                case GROUP -> new GroupArchivedException(ownerId);
            };
        }
    }

    /**
     * The league lock of a write that targets a game. Call it first in the transaction, before the game is loaded,
     * so the lock order is league → game → game_result → team_instance:
     *
     * <ol>
     *   <li>this method: an unlocked scalar read of the game's league id, then the league share lock;
     *   <li>{@code GameRepository.findWithLockById}, then {@link GameLeagueLock#requireLockedFor} on the locked game;
     *   <li>the read gate, the league load and the role check;
     *   <li>{@code if (lock.archived()) throw new LeagueArchivedException(league.getId())};
     *   <li>the state checks, the result lock and the writes.
     * </ol>
     *
     * <p>The pre-read never loads the {@code Game}: the locked load must be the first in the persistence context, or
     * it would return an already-managed instance with pre-lock state. A caller waiting here holds no game lock, so
     * an archive that locks the league and then its games cannot deadlock with it. A missing or non-league game takes
     * no lock and gets {@link GameLeagueLock#NONE}, leaving the caller's not-found handling in charge.
     */
    public GameLeagueLock lockLeagueOfGame(Long gameId) {
        return gameRepository
                .findLeagueIdById(gameId)
                .map(leagueId -> new GameLeagueLock(leagueId, lockArchived(OwnerType.LEAGUE, leagueId)))
                .orElse(GameLeagueLock.NONE);
    }

    /** The league share-locked for a game, and whether it was archived; {@link #NONE} when no league was locked. */
    public record GameLeagueLock(Long leagueId, boolean archived) {

        public static final GameLeagueLock NONE = new GameLeagueLock(null, false);

        /**
         * Throws {@link IllegalStateException} when the locked game's league is not the one locked for it. Since
         * {@code game.league_id} is written only at insert, that happens only for a game inserted between the
         * pre-read and the game lock; the transaction then rolls back with nothing written.
         */
        public void requireLockedFor(Game game) {
            if (!Objects.equals(game.getLeagueId(), leagueId)) {
                throw new IllegalStateException("Game " + game.getId() + " is not in the league locked for it");
            }
        }
    }
}
