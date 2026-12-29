package com.wilton.playground.league.shared.security;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParentArchiveLookup;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class OwnerArchiveGate implements GameParentArchiveLookup {

    private final CommunityRepository communityRepository;
    private final GameRepository gameRepository;

    @Autowired
    public OwnerArchiveGate(CommunityRepository communityRepository, GameRepository gameRepository) {
        this.communityRepository = communityRepository;
        this.gameRepository = gameRepository;
    }

    public Set<Long> archivedIds(Collection<Long> communityIds) {
        return communityIds.isEmpty() ? Set.of() : communityRepository.findArchivedIds(communityIds);
    }

    public boolean lockArchived(Long communityId) {
        return communityRepository.lockArchivedForShare(communityId).orElse(false);
    }

    @Override
    public ArchivedParents lockArchived(Set<Long> leagueIds, Set<Long> groupIds) {
        Set<Long> inIdOrder = new TreeSet<>(leagueIds);
        inIdOrder.addAll(groupIds);
        Set<Long> archivedIds = new HashSet<>();
        for (Long communityId : inIdOrder) {
            if (lockArchived(communityId)) {
                archivedIds.add(communityId);
            }
        }
        return parents(archivedIds, leagueIds, groupIds);
    }

    @Override
    public ArchivedParents archived(Set<Long> leagueIds, Set<Long> groupIds) {
        Set<Long> communityIds = new HashSet<>(leagueIds);
        communityIds.addAll(groupIds);
        return parents(archivedIds(communityIds), leagueIds, groupIds);
    }

    private static ArchivedParents parents(Set<Long> archivedIds, Set<Long> leagueIds, Set<Long> groupIds) {
        Set<Long> archivedLeagueIds = new HashSet<>(leagueIds);
        archivedLeagueIds.retainAll(archivedIds);
        Set<Long> archivedGroupIds = new HashSet<>(groupIds);
        archivedGroupIds.retainAll(archivedIds);
        return new ArchivedParents(archivedLeagueIds, archivedGroupIds);
    }

    public void requireNotArchived(OwnerType ownerType, Long ownerId) {
        refuseArchived(ownerType, ownerId, lockArchived(ownerId));
    }

    /**
     * As {@link #requireNotArchived}, for a transaction that goes on to change who belongs to the community: it takes
     * {@link CommunityRepository#lock} at once, because it cannot take that lock after the share lock.
     */
    public void requireNotArchivedToJoin(OwnerType ownerType, Long ownerId) {
        communityRepository.lock(ownerId);
        refuseArchived(ownerType, ownerId, !archivedIds(Set.of(ownerId)).isEmpty());
    }

    private static void refuseArchived(OwnerType ownerType, Long ownerId, boolean archived) {
        if (archived) {
            throw switch (ownerType) {
                case LEAGUE -> new LeagueArchivedException(ownerId);
                case GROUP -> new GroupArchivedException(ownerId);
            };
        }
    }

    /**
     * The league lock of a write that targets a game. Call it before the game is loaded and before any other lock, so
     * the lock order is league → game → game_result → game_side. Only a role check on scalar rows may come before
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
                .map(leagueId -> new GameLeagueLock(leagueId, lockArchived(leagueId)))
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
