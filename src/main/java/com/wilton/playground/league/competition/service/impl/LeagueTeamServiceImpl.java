package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.LeagueTeamCaptainChangedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamCreatedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamDeletedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamRosterChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.CopyTeamsRequest;
import com.wilton.playground.league.competition.service.dto.CopyTeamsResult;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import com.wilton.playground.league.exception.CaptainNotRosteredException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeagueTeamServiceImpl implements LeagueTeamService {

    private static final Logger log = LoggerFactory.getLogger(LeagueTeamServiceImpl.class);

    static final String LEAGUE_TEAM_RESOURCE_KIND = ResourceKinds.LEAGUE_TEAM;

    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterRepository rosterRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueRepository leagueRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final LeaguePermissionContext permissionContext;
    private final LeagueMembershipService leagueMembershipService;
    private final ApplicationEventPublisher eventPublisher;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    public LeagueTeamServiceImpl(
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterRepository rosterRepository,
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            TeamInstanceRepository teamInstanceRepository,
            LeaguePermissionContext permissionContext,
            LeagueMembershipService leagueMembershipService,
            ApplicationEventPublisher eventPublisher,
            OwnerArchiveGate ownerArchiveGate) {
        this.teamRepository = teamRepository;
        this.rosterRepository = rosterRepository;
        this.seasonRepository = seasonRepository;
        this.leagueRepository = leagueRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.permissionContext = permissionContext;
        this.leagueMembershipService = leagueMembershipService;
        this.eventPublisher = eventPublisher;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    @Transactional
    public LeagueTeam createTeam(CreateLeagueTeamRequest request, PlaygroundPrincipal principal) {
        Season season = requireSeason(request.seasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal, resource(null, attrsFor(league)), league.getId(), PlaygroundResourceAction.CREATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        LeagueTeam team = new LeagueTeam();
        team.setSeasonId(season.getId());
        team.setName(request.name());
        team.setColor(request.color());
        LeagueTeam saved = teamRepository.save(team);
        eventPublisher.publishEvent(
                new LeagueTeamCreatedEvent(saved.getId(), season.getId(), league.getId(), principal.id()));
        log.debug("LeagueTeam {} created in season {}", saved.getId(), season.getId());
        return saved;
    }

    @Override
    @Transactional
    public LeagueTeam updateTeam(UpdateLeagueTeamRequest request, PlaygroundPrincipal principal) {
        LeagueTeam team = requireById(request.teamId());
        Season season = requireSeason(team.getSeasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal, resource(team.getId(), attrsFor(league)), league.getId(), PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        if (request.expectedVersion() != null && !request.expectedVersion().equals(team.getVersion())) {
            throw new StaleWriteException("LeagueTeam", team.getId());
        }
        if (request.name() != null) {
            team.setName(request.name());
        }
        if (request.color() != null) {
            team.setColor(request.color());
        }

        try {
            return teamRepository.save(team);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new StaleWriteException("LeagueTeam", team.getId());
        }
    }

    @Override
    @Transactional
    public LeagueTeam setCaptain(Long teamId, Long captainUserId, PlaygroundPrincipal principal) {
        LeagueTeam team = requireById(teamId);
        Season season = requireSeason(team.getSeasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal, resource(team.getId(), attrsFor(league)), league.getId(), PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        if (captainUserId != null
                && !rosterRepository.existsActiveRosterByTeamIdAndUserId(team.getId(), captainUserId)) {
            throw new CaptainNotRosteredException(team.getId(), captainUserId);
        }

        Long previous = team.getCaptainUserId();
        if (Objects.equals(previous, captainUserId)) {
            return team;
        }
        team.setCaptainUserId(captainUserId);
        LeagueTeam saved = teamRepository.save(team);
        eventPublisher.publishEvent(new LeagueTeamCaptainChangedEvent(
                saved.getId(), league.getId(), previous, captainUserId, principal.id()));
        return saved;
    }

    @Override
    @Transactional
    public DeleteLeagueTeamResult deleteTeam(Long teamId, PlaygroundPrincipal principal) {
        LeagueTeam team = requireById(teamId);
        Season season = requireSeason(team.getSeasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal, resource(team.getId(), attrsFor(league)), league.getId(), PlaygroundResourceAction.DELETE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        long gameRefs = teamInstanceRepository.countBySourceTeamId(team.getId());
        if (gameRefs == 0) {
            teamRepository.delete(team);
            eventPublisher.publishEvent(
                    new LeagueTeamDeletedEvent(team.getId(), season.getId(), league.getId(), true, principal.id()));
            return new DeleteLeagueTeamResult.HardDeleted(team.getId());
        }

        // Idempotent repeat-delete of an already-archived team skips the write AND the event.
        if (team.getArchivedAt() == null) {
            team.setArchivedAt(Instant.now());
            team = teamRepository.save(team);
            eventPublisher.publishEvent(
                    new LeagueTeamDeletedEvent(team.getId(), season.getId(), league.getId(), false, principal.id()));
        }
        return new DeleteLeagueTeamResult.Archived(team);
    }

    @Override
    @Transactional
    public CopyTeamsResult copyTeamsFromPreviousSeason(CopyTeamsRequest request, PlaygroundPrincipal principal) {
        // Authorize against the target league BEFORE any cross-league probe so the error shape
        // doesn't leak whether two season ids belong to the same league to unauthorized callers.
        Season target = requireSeason(request.targetSeasonId());
        League league = requireLeague(target.getLeagueId());
        assertLeagueAllowed(
                principal, resource(null, attrsFor(league)), league.getId(), PlaygroundResourceAction.CREATE);
        // Before the dry-run branch too: a preview of a copy that can no longer be applied is refused.
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        Season source = requireSeason(request.sourceSeasonId());
        if (!source.getLeagueId().equals(target.getLeagueId())) {
            // Different leagues would violate the (team.season.leagueId == player.leagueId)
            // invariant on roster insert. Surface as CrossLeaguePlayer for consistency — the
            // source team's players belong to a different league than the target.
            throw new CrossLeaguePlayerException(null, target.getLeagueId());
        }

        List<LeagueTeam> sourceTeams = teamRepository.findBySeasonIdAndArchivedAtIsNull(source.getId()).stream()
                .filter(t -> request.teamIds() == null
                        || request.teamIds().isEmpty()
                        || request.teamIds().contains(t.getId()))
                .toList();

        if (request.dryRun()) {
            List<CopyTeamsResult.Preview> previews = new ArrayList<>();
            for (LeagueTeam src : sourceTeams) {
                List<Long> playerIds = rosterRepository.findByTeamIdAndRemovedAtIsNull(src.getId()).stream()
                        .map(LeagueTeamRoster::getPlayerId)
                        .toList();
                previews.add(new CopyTeamsResult.Preview(
                        src.getId(),
                        src.getName(),
                        src.getColor(),
                        request.carryCaptains() ? src.getCaptainUserId() : null,
                        playerIds));
            }
            return new CopyTeamsResult.Planned(previews);
        }

        List<LeagueTeam> created = new ArrayList<>();
        for (LeagueTeam src : sourceTeams) {
            LeagueTeam copy = new LeagueTeam();
            copy.setSeasonId(target.getId());
            copy.setName(src.getName());
            copy.setColor(src.getColor());
            LeagueTeam savedCopy = teamRepository.save(copy);
            eventPublisher.publishEvent(
                    new LeagueTeamCreatedEvent(savedCopy.getId(), target.getId(), league.getId(), principal.id()));

            List<LeagueTeamRoster> sourceRoster = rosterRepository.findByTeamIdAndRemovedAtIsNull(src.getId());
            List<Long> copiedPlayerIds = new ArrayList<>();
            for (LeagueTeamRoster srcEntry : sourceRoster) {
                LeagueTeamRoster entry = new LeagueTeamRoster();
                entry.setTeamId(savedCopy.getId());
                entry.setPlayerId(srcEntry.getPlayerId());
                entry.setAddedAt(Instant.now());
                rosterRepository.save(entry);
                copiedPlayerIds.add(srcEntry.getPlayerId());
            }
            if (!copiedPlayerIds.isEmpty()) {
                eventPublisher.publishEvent(new LeagueTeamRosterChangedEvent(
                        savedCopy.getId(), league.getId(), copiedPlayerIds, List.of(), principal.id()));
            }

            if (request.carryCaptains() && src.getCaptainUserId() != null) {
                // Captain invariant: a non-removed roster entry with a real-user Player matching
                // captainUserId must exist. Since we just copied the source roster verbatim, the
                // same real-user Player rows now back the target team's roster.
                if (rosterRepository.existsActiveRosterByTeamIdAndUserId(savedCopy.getId(), src.getCaptainUserId())) {
                    Long previous = savedCopy.getCaptainUserId();
                    savedCopy.setCaptainUserId(src.getCaptainUserId());
                    savedCopy = teamRepository.save(savedCopy);
                    eventPublisher.publishEvent(new LeagueTeamCaptainChangedEvent(
                            savedCopy.getId(), league.getId(), previous, src.getCaptainUserId(), principal.id()));
                }
            }
            created.add(savedCopy);
        }
        log.debug(
                "copyTeamsFromPreviousSeason source={} target={} copied={}",
                source.getId(),
                target.getId(),
                created.size());
        return new CopyTeamsResult.Applied(created);
    }

    @Override
    @Transactional(readOnly = true)
    public LeagueTeam requireById(Long teamId) {
        return teamRepository.findById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LeagueTeam> findInLeague(Long teamId, Long leagueId) {
        return teamRepository.findInLeague(teamId, leagueId);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<LeagueTeam> findBySeason(Long seasonId, Scrollable scrollable) {
        return teamRepository.findBySeasonIdAndArchivedAtIsNull(
                seasonId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<LeagueTeamRoster> findRoster(
            Long teamId, Long seasonId, Scrollable scrollable, PlaygroundPrincipal principal) {
        Long leagueId = requireSeason(seasonId).getLeagueId();
        boolean includeRemoved = leagueMembershipService
                .departedVisibleLeagueIds(Set.of(leagueId), principal)
                .contains(leagueId);
        return includeRemoved
                ? rosterRepository.findByTeamId(teamId, scrollable.position(), scrollable.limit(), scrollable.sort())
                : rosterRepository.findByTeamIdAndRemovedAtIsNull(
                        teamId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public List<LeagueTeam> findAllByIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : teamRepository.findByIdIn(ids);
    }

    private Season requireSeason(Long seasonId) {
        return seasonRepository.findById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    /**
     * Runs the Cerbos check and translates a denial into a typed {@link InsufficientLeagueRoleException}
     * (carrying the leagueId) so {@code LeagueTeamController} maps it to the {@code
     * InsufficientLeagueRoleError} union member instead of letting a raw {@code AccessDeniedException}
     * escape as a top-level FORBIDDEN error outside the result union.
     */
    private void assertLeagueAllowed(
            PlaygroundPrincipal principal,
            PermissionResource resource,
            Long leagueId,
            PlaygroundResourceAction action) {
        try {
            permissionContext.assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            throw new InsufficientLeagueRoleException(leagueId, "LEAGUE_ADMIN");
        }
    }

    private PermissionResource resource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(LEAGUE_TEAM_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private Map<String, PermissionAttribute> attrsFor(League league) {
        return Map.of(
                "leagueId", PermissionAttribute.stringValue(league.getId().toString()),
                "organizationId",
                        PermissionAttribute.stringValue(
                                league.getOrganizationId().toString()),
                "leagueVisibility",
                        PermissionAttribute.stringValue(league.getVisibility().name()));
    }
}
