package com.wilton.playground.league.shared.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Whether the principal may read the League or Group that owns an invitation. An invitee can read
 * their own invitation without being able to read its owner (e.g. an UNLISTED league they have not
 * joined), so any path that would reveal the owner — its id in a role error, or the owner itself —
 * checks this first. A missing owner is unreadable.
 */
@Component
public class InvitationOwnerReadGate {

    private static final Logger log = LoggerFactory.getLogger(InvitationOwnerReadGate.class);

    private final LeagueService leagueService;
    private final GroupService groupService;

    @Autowired
    public InvitationOwnerReadGate(LeagueService leagueService, GroupService groupService) {
        this.leagueService = leagueService;
        this.groupService = groupService;
    }

    /**
     * Authorize-before-reveal: when the owner is unreadable, logs once at WARN and throws the caller's
     * "not found" exception.
     */
    public void requireReadable(
            OwnerType ownerType,
            Long ownerId,
            PlaygroundPrincipal principal,
            Supplier<? extends RuntimeException> notFound) {
        if (!isReadable(ownerType, ownerId, principal)) {
            log.warn(
                    "authz_denied principalId={} kind={} id={} action=READ outcome=NOT_FOUND",
                    principal.id(),
                    ownerType == OwnerType.LEAGUE ? ResourceKinds.LEAGUE : ResourceKinds.GROUP,
                    ownerId);
            throw notFound.get();
        }
    }

    public boolean isReadable(OwnerType ownerType, Long ownerId, PlaygroundPrincipal principal) {
        if (ownerType == OwnerType.LEAGUE) {
            return leagueService.readableLeagueIds(Set.of(ownerId), principal).contains(ownerId);
        }
        return groupService.findReadableByIds(List.of(ownerId), principal).containsKey(ownerId);
    }

    /**
     * Batch form of {@link #isReadable} that also returns the owners: one league read check and one group read
     * check for the whole batch. Not logged — a null {@code owner} field is an ordinary read denial.
     */
    public ReadableOwners readableOwners(Set<Long> leagueIds, Set<Long> groupIds, PlaygroundPrincipal principal) {
        Map<Long, League> leagues = new HashMap<>();
        for (League league : leagueService.findReadableByIds(leagueIds, principal)) {
            leagues.put(league.getId(), league);
        }
        return new ReadableOwners(leagues, groupService.findReadableByIds(groupIds, principal));
    }

    /** The readable owners of a batch, keyed by id; unreadable and missing owners are absent. */
    public record ReadableOwners(Map<Long, League> leagues, Map<Long, Group> groups) {}
}
