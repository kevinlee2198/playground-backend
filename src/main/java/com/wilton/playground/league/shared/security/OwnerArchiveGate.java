package com.wilton.playground.league.shared.security;

import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.Collection;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Refuses joins and competition writes on an archived League or Group. Share-locks the owner row and decides from
 * that query's result, so an archive that commits first is always seen and an archive that arrives
 * later waits for the caller's transaction. {@link #archivedIds} is the one unlocked read here: a display
 * helper whose answer can be stale by the time it is used, so it is not a gate.
 */
@Component
public class OwnerArchiveGate {

    private final LeagueRepository leagueRepository;
    private final GroupRepository groupRepository;

    @Autowired
    public OwnerArchiveGate(LeagueRepository leagueRepository, GroupRepository groupRepository) {
        this.leagueRepository = leagueRepository;
        this.groupRepository = groupRepository;
    }

    /**
     * The ids among {@code ownerIds} whose League or Group is archived: one unlocked query per call, none for
     * empty input. A plain read for display, never for a join decision: use
     * {@link #requireNotArchived} there.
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
     * Throws {@link LeagueArchivedException} or {@link GroupArchivedException} when the owner is
     * archived. The decision comes from the share-locked row, never from an entity the caller
     * already loaded. A missing row passes, so the caller's own not-found handling stays in charge.
     * Call it inside the caller's transaction, after the caller's authorization checks and before
     * its first write or child-row lock. Re-locking in the same transaction is a no-op.
     */
    public void requireNotArchived(OwnerType ownerType, Long ownerId) {
        boolean archived =
                switch (ownerType) {
                    case LEAGUE ->
                        leagueRepository.lockArchivedForShare(ownerId).orElse(false);
                    case GROUP -> groupRepository.lockArchivedForShare(ownerId).orElse(false);
                };
        if (archived) {
            throw switch (ownerType) {
                case LEAGUE -> new LeagueArchivedException(ownerId);
                case GROUP -> new GroupArchivedException(ownerId);
            };
        }
    }
}
