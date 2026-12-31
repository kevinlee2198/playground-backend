package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueOfTeamRow;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.repository.TeamOfPlayerRow;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.CopyTeamsRequest;
import com.wilton.playground.league.competition.service.dto.CopyTeamsResult;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.PlayerInSeason;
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
import com.wilton.playground.league.shared.service.MembershipService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class LeagueTeamServiceImpl implements LeagueTeamService {

    private static final Logger log = LoggerFactory.getLogger(LeagueTeamServiceImpl.class);

    static final String LEAGUE_TEAM_RESOURCE_KIND = ResourceKinds.LEAGUE_TEAM;

    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterRepository rosterRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueRepository leagueRepository;
    private final GameSideRepository gameSideRepository;
    private final LeaguePermissionContext permissionContext;
    private final MembershipService membershipService;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    LeagueTeamServiceImpl(
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterRepository rosterRepository,
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            GameSideRepository gameSideRepository,
            LeaguePermissionContext permissionContext,
            MembershipService membershipService,
            OwnerArchiveGate ownerArchiveGate) {
        this.teamRepository = teamRepository;
        this.rosterRepository = rosterRepository;
        this.seasonRepository = seasonRepository;
        this.leagueRepository = leagueRepository;
        this.gameSideRepository = gameSideRepository;
        this.permissionContext = permissionContext;
        this.membershipService = membershipService;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    @Transactional
    public LeagueTeam createTeam(CreateLeagueTeamRequest request, PlaygroundPrincipal principal) {
        Season season = requireSeason(request.seasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal,
                resource(null, league),
                league,
                PlaygroundResourceAction.CREATE,
                () -> new SeasonNotFoundException(season.getId()));
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        LeagueTeam team = new LeagueTeam();
        team.setSeasonId(season.getId());
        team.setName(request.name());
        team.setColor(request.color());
        LeagueTeam saved = teamRepository.save(team);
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
                principal,
                resource(team.getId(), league),
                league,
                PlaygroundResourceAction.UPDATE,
                () -> new LeagueTeamNotFoundException(team.getId()));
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
                principal,
                resource(team.getId(), league),
                league,
                PlaygroundResourceAction.UPDATE,
                () -> new LeagueTeamNotFoundException(teamId));
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        if (captainUserId != null
                && !rosterRepository.existsActiveRosterByTeamIdAndUserId(team.getId(), captainUserId)) {
            throw new CaptainNotRosteredException(team.getId(), captainUserId);
        }

        if (Objects.equals(team.getCaptainUserId(), captainUserId)) {
            return team;
        }
        team.setCaptainUserId(captainUserId);
        return teamRepository.save(team);
    }

    @Override
    @Transactional
    public DeleteLeagueTeamResult deleteTeam(Long teamId, PlaygroundPrincipal principal) {
        LeagueTeam team = requireById(teamId);
        Season season = requireSeason(team.getSeasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal,
                resource(team.getId(), league),
                league,
                PlaygroundResourceAction.DELETE,
                () -> new LeagueTeamNotFoundException(teamId));
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        long gameRefs = gameSideRepository.countByLeagueTeamId(team.getId());
        if (gameRefs == 0) {
            teamRepository.delete(team);
            return new DeleteLeagueTeamResult.HardDeleted(team.getId());
        }

        if (team.getArchivedAt() == null) {
            team.setArchivedAt(Instant.now());
            team = teamRepository.save(team);
        }
        return new DeleteLeagueTeamResult.Archived(team);
    }

    @Override
    @Transactional
    public CopyTeamsResult copyTeamsFromPreviousSeason(CopyTeamsRequest request, PlaygroundPrincipal principal) {
        Season target = requireSeason(request.targetSeasonId());
        League league = requireLeague(target.getLeagueId());
        assertLeagueAllowed(
                principal,
                resource(null, league),
                league,
                PlaygroundResourceAction.CREATE,
                () -> new SeasonNotFoundException(target.getId()));
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        Season source = requireSeason(request.sourceSeasonId());
        if (!source.getLeagueId().equals(target.getLeagueId())) {
            throw new CrossLeaguePlayerException(target.getLeagueId());
        }

        List<LeagueTeam> sourceTeams = teamRepository.findBySeasonIdAndArchivedAtIsNull(source.getId()).stream()
                .filter(t -> CollectionUtils.isEmpty(request.teamIds())
                        || request.teamIds().contains(t.getId()))
                .toList();

        if (request.dryRun()) {
            List<CopyTeamsResult.Preview> previews = new ArrayList<>();
            for (LeagueTeam src : sourceTeams) {
                previews.add(new CopyTeamsResult.Preview(
                        src.getId(),
                        src.getName(),
                        src.getColor(),
                        request.carryCaptains() ? src.getCaptainUserId() : null,
                        rosterRepository.findMemberIdsOnTeam(src.getId(), league.getId())));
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

            List<LeagueTeamRoster> sourceRoster = rosterRepository.findByTeamIdAndRemovedAtIsNull(src.getId());
            for (LeagueTeamRoster srcEntry : sourceRoster) {
                LeagueTeamRoster entry = new LeagueTeamRoster();
                entry.setTeamId(savedCopy.getId());
                entry.setPerson(srcEntry.getPerson());
                entry.setAddedAt(Instant.now());
                rosterRepository.save(entry);
            }

            if (request.carryCaptains() && src.getCaptainUserId() != null) {
                if (rosterRepository.existsActiveRosterByTeamIdAndUserId(savedCopy.getId(), src.getCaptainUserId())) {
                    savedCopy.setCaptainUserId(src.getCaptainUserId());
                    savedCopy = teamRepository.save(savedCopy);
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
        return membershipService.seesDeparted(leagueId, principal)
                ? rosterRepository.findByTeamId(teamId, scrollable.position(), scrollable.limit(), scrollable.sort())
                : rosterRepository.findByTeamIdAndRemovedAtIsNull(
                        teamId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public List<LeagueTeam> findAllByIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : teamRepository.findByIdIn(ids);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Long> findLeagueIdByTeamId(Collection<Long> teamIds) {
        if (teamIds.isEmpty()) {
            return Map.of();
        }
        return teamRepository.findLeagueIdsByIds(teamIds).stream()
                .collect(Collectors.toMap(LeagueOfTeamRow::getTeamId, LeagueOfTeamRow::getLeagueId));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<PlayerInSeason, List<LeagueTeam>> findTeamsOf(Collection<PlayerInSeason> players) {
        Map<PlayerInSeason, List<LeagueTeam>> teams = new HashMap<>();
        Set<Long> personIds = new HashSet<>();
        Set<Long> seasonIds = new HashSet<>();
        for (PlayerInSeason player : players) {
            teams.put(player, new ArrayList<>());
            personIds.add(player.personId());
            seasonIds.add(player.seasonId());
        }
        for (TeamOfPlayerRow row : rosterRepository.findTeamsOfPlayers(personIds, seasonIds)) {
            LeagueTeam team = row.getTeam();
            List<LeagueTeam> asked =
                    teams.get(new PlayerInSeason(row.getLeagueId(), team.getSeasonId(), row.getPersonId()));
            if (asked != null) {
                asked.add(team);
            }
        }
        return teams;
    }

    private Season requireSeason(Long seasonId) {
        return seasonRepository.findById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    private void assertLeagueAllowed(
            PlaygroundPrincipal principal,
            PermissionResource resource,
            League league,
            PlaygroundResourceAction action,
            Supplier<? extends RuntimeException> notFound) {
        try {
            permissionContext.assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            permissionContext.requireReadable(principal, permissionContext.leagueResource(league), notFound);
            throw new InsufficientLeagueRoleException(league.getId(), "LEAGUE_ADMIN");
        }
    }

    private PermissionResource resource(Long id, League league) {
        return PermissionResource.builder()
                .kind(LEAGUE_TEAM_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(LeaguePermissionContext.leagueAttributes(league))
                .build();
    }
}
