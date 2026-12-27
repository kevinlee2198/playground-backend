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

    public Set<Long> archivedIds(OwnerType ownerType, Collection<Long> ownerIds) {
        if (ownerIds.isEmpty()) {
            return Set.of();
        }
        return switch (ownerType) {
            case LEAGUE -> leagueRepository.findIdsByIdInAndStatus(ownerIds, LeagueStatus.ARCHIVED);
            case GROUP -> groupRepository.findIdsByIdInAndStatus(ownerIds, GroupStatus.ARCHIVED);
        };
    }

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

    public void requireNotArchived(OwnerType ownerType, Long ownerId) {
        if (lockArchived(ownerType, ownerId)) {
            throw switch (ownerType) {
                case LEAGUE -> new LeagueArchivedException(ownerId);
                case GROUP -> new GroupArchivedException(ownerId);
            };
        }
    }

    /**
     * The league lock of a write that targets a game. Call it before the game is loaded and before any other lock, so
     * the lock order is league → game → game_result → team_instance. Only a role check on scalar rows may come before
     * it, to refuse a caller without rights before the wait; it does not replace the one in step 3:
     *
     * <ol>
     *   <li>this method: an unlocked scalar read of the game's league id, then the league share lock;
     *   <li>{@code GameRepository.findWithLockById}, then {@link GameLeagueLock#requireLockedFor} on the locked game;
     *   <li>the read gate, the league load and the role check, after the result lock where it depends on the result;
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

    public record GameLeagueLock(Long leagueId, boolean archived) {

        public static final GameLeagueLock NONE = new GameLeagueLock(null, false);

        public void requireLockedFor(Game game) {
            if (!Objects.equals(game.getLeagueId(), leagueId)) {
                throw new IllegalStateException("Game " + game.getId() + " is not in the league locked for it");
            }
        }
    }
}
