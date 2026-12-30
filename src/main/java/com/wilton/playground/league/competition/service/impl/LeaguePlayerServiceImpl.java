package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.service.LeaguePlayerService;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeaguePlayerNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LeaguePlayerServiceImpl implements LeaguePlayerService {

    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterRepository rosterRepository;
    private final LeagueRepository leagueRepository;
    private final MembershipRepository membershipRepository;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    LeaguePlayerServiceImpl(
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterRepository rosterRepository,
            LeagueRepository leagueRepository,
            MembershipRepository membershipRepository,
            Communities communities,
            LeaguePermissionContext permissionContext) {
        this.teamRepository = teamRepository;
        this.rosterRepository = rosterRepository;
        this.leagueRepository = leagueRepository;
        this.membershipRepository = membershipRepository;
        this.communities = communities;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional
    public LeagueTeamRoster addPlayerToTeam(Long teamId, Long memberId, PlaygroundPrincipal principal) {
        League league = lockedLeagueOf(teamId);
        requireChangeable(teamId, league, principal);
        return putOnTeam(teamId, personOf(memberId, league));
    }

    @Override
    @Transactional
    public LeagueTeamRoster removePlayerFromTeam(Long teamId, Long memberId, PlaygroundPrincipal principal) {
        League league = lockedLeagueOf(teamId);
        requireChangeable(teamId, league, principal);
        return takeOffTeam(teamId, memberId, league);
    }

    @Override
    @Transactional
    public SwapLeagueTeamPlayerResult swapTeamPlayer(
            Long teamId, Long fromMemberId, Long toMemberId, PlaygroundPrincipal principal) {
        if (Objects.equals(fromMemberId, toMemberId)) {
            throw new IllegalArgumentException("fromMemberId and toMemberId must differ (got " + fromMemberId + ")");
        }
        League league = lockedLeagueOf(teamId);
        requireChangeable(teamId, league, principal);
        Person coming = personOf(toMemberId, league);
        LeagueTeamRoster removed = takeOffTeam(teamId, fromMemberId, league);
        return new SwapLeagueTeamPlayerResult(removed, putOnTeam(teamId, coming));
    }

    private League lockedLeagueOf(Long teamId) {
        League league = teamRepository
                .findLeagueIdById(teamId)
                .flatMap(leagueRepository::findById)
                .orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
        communities.lock(league);
        return league;
    }

    private void requireChangeable(Long teamId, League league, PlaygroundPrincipal principal) {
        LeagueTeam team = teamRepository.findById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
        PermissionResource resource = PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE_TEAM)
                .id(teamId.toString())
                .attributes(LeaguePermissionContext.leagueAttributes(league))
                .build();
        try {
            permissionContext.assertAllowed(principal, resource, PlaygroundResourceAction.UPDATE);
        } catch (AccessDeniedException e) {
            permissionContext.requireReadable(
                    principal, permissionContext.leagueResource(league), () -> new LeagueTeamNotFoundException(teamId));
            throw new InsufficientLeagueRoleException(league.getId(), "LEAGUE_ADMIN");
        }
        if (league.isArchived()) {
            throw new LeagueArchivedException(league.getId());
        }
        if (team.getArchivedAt() != null) {
            throw new ArchivedLeagueTeamException(teamId);
        }
    }

    private Person personOf(Long memberId, League league) {
        return membershipRepository
                .findByIdAndEndedAtIsNull(memberId)
                .filter(member -> member.getCommunityId().equals(league.getId()))
                .map(Membership::getPerson)
                .orElseThrow(() -> new LeaguePlayerNotFoundException(memberId));
    }

    private LeagueTeamRoster putOnTeam(Long teamId, Person person) {
        return rosterRepository
                .findByTeamIdAndPerson_IdAndRemovedAtIsNull(teamId, person.getId())
                .orElseGet(() -> {
                    LeagueTeamRoster place = new LeagueTeamRoster();
                    place.setTeamId(teamId);
                    place.setPerson(person);
                    place.setAddedAt(Instant.now());
                    return rosterRepository.save(place);
                });
    }

    private LeagueTeamRoster takeOffTeam(Long teamId, Long memberId, League league) {
        LeagueTeamRoster place = rosterRepository
                .findByTeamIdAndPerson_IdAndRemovedAtIsNull(
                        teamId, personOf(memberId, league).getId())
                .orElseThrow(() -> new LeaguePlayerNotFoundException(memberId));
        place.setRemovedAt(Instant.now());
        return rosterRepository.save(place);
    }
}
