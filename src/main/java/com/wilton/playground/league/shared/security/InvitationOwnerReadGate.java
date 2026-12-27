package com.wilton.playground.league.shared.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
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

    public void requireReadable(
            OwnerType ownerType,
            Long ownerId,
            PlaygroundPrincipal principal,
            Supplier<? extends RuntimeException> notFound) {
        if (!isReadable(ownerType, ownerId, principal)) {
            SecurityUtil.logDenied(
                    log,
                    principal,
                    ownerType == OwnerType.LEAGUE ? ResourceKinds.LEAGUE : ResourceKinds.GROUP,
                    ownerId,
                    PlaygroundResourceAction.READ,
                    "NOT_FOUND");
            throw notFound.get();
        }
    }

    public boolean isReadable(OwnerType ownerType, Long ownerId, PlaygroundPrincipal principal) {
        if (ownerType == OwnerType.LEAGUE) {
            return leagueService.readableLeagueIds(Set.of(ownerId), principal).contains(ownerId);
        }
        return groupService.findReadableByIds(List.of(ownerId), principal).containsKey(ownerId);
    }

    public ReadableOwners readableOwners(Set<Long> leagueIds, Set<Long> groupIds, PlaygroundPrincipal principal) {
        Map<Long, League> leagues = new HashMap<>();
        for (League league : leagueService.findReadableByIds(leagueIds, principal)) {
            leagues.put(league.getId(), league);
        }
        return new ReadableOwners(leagues, groupService.findReadableByIds(groupIds, principal));
    }

    public record ReadableOwners(Map<Long, League> leagues, Map<Long, Group> groups) {}
}
