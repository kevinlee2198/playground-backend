package com.wilton.playground.league.competition.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.event.TeamsCopiedEvent;
import com.wilton.playground.league.competition.event.TeamsCopiedEvent.CopiedPlayer;
import com.wilton.playground.league.competition.repository.LeagueOfTeamRow;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.repository.TeamOfPlayerRow;
import com.wilton.playground.league.competition.service.LeagueTeamAction;
import com.wilton.playground.league.competition.service.LeagueTeamQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.PlayerInSeason;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.SeasonInLeague;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.CommunityNames;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class LeagueTeamServiceImpl implements LeagueTeamService {

    private static final Logger log = LoggerFactory.getLogger(LeagueTeamServiceImpl.class);

    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamPlayerRepository playerRepository;
    private final SeasonRepository seasonRepository;
    private final MembershipRepository membershipRepository;
    private final GameSideRepository gameSideRepository;
    private final LeagueSeasons leagueSeasons;
    private final SeasonDivisions seasonDivisions;
    private final LeaguePermissionContext permissionContext;
    private final GameCommands gameCommands;
    private final GameEventPublisher gameEventPublisher;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    LeagueTeamServiceImpl(
            LeagueTeamRepository teamRepository,
            LeagueTeamPlayerRepository playerRepository,
            SeasonRepository seasonRepository,
            MembershipRepository membershipRepository,
            GameSideRepository gameSideRepository,
            LeagueSeasons leagueSeasons,
            SeasonDivisions seasonDivisions,
            LeaguePermissionContext permissionContext,
            GameCommands gameCommands,
            GameEventPublisher gameEventPublisher,
            ApplicationEventPublisher eventPublisher) {
        this.teamRepository = teamRepository;
        this.playerRepository = playerRepository;
        this.seasonRepository = seasonRepository;
        this.membershipRepository = membershipRepository;
        this.gameSideRepository = gameSideRepository;
        this.leagueSeasons = leagueSeasons;
        this.seasonDivisions = seasonDivisions;
        this.permissionContext = permissionContext;
        this.gameCommands = gameCommands;
        this.gameEventPublisher = gameEventPublisher;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public LeagueTeam createTeam(CreateLeagueTeamRequest request, PlaygroundPrincipal principal) {
        SeasonInLeague season = lockSeasonForNewTeams(request.seasonId(), principal);
        Optional<LeagueTeam> created =
                teamRepository.findBySeasonIdAndRequestId(request.seasonId(), request.requestId());
        if (created.isPresent()) {
            return created.get();
        }
        season.requireOpen();

        LeagueTeam team = new LeagueTeam();
        team.setSeasonId(request.seasonId());
        team.setRequestId(request.requestId());
        team.setName(accepted(request.name()));
        team.setColor(request.color());
        seasonDivisions.requireInSeason(request.divisionId(), request.seasonId());
        team.setDivisionId(request.divisionId());
        LeagueTeam saved = teamRepository.save(team);
        log.debug("LeagueTeam {} created in season {}", saved.getId(), request.seasonId());
        return saved;
    }

    @Override
    @Transactional
    public LeagueTeam updateTeam(UpdateLeagueTeamRequest request, PlaygroundPrincipal principal) {
        LeagueTeam team = lockOpenTeam(request.teamId(), PlaygroundResourceAction.UPDATE, principal)
                .team();
        String nameBefore = team.getName();
        String colorBefore = team.getColor();
        callIfNotOmittedRejectNull(request.name(), name -> team.setName(accepted(name)), "name");
        callIfNotOmitted(request.color(), team::setColor);
        callIfNotOmitted(request.divisionId(), divisionId -> moveTo(divisionId, team));
        if (!nameBefore.equals(team.getName()) || !Objects.equals(colorBefore, team.getColor())) {
            gameCommands.teamLooksDifferent(team.getId());
        }
        return teamRepository.save(team);
    }

    private void moveTo(Long divisionId, LeagueTeam team) {
        if (Objects.equals(divisionId, team.getDivisionId())) {
            return;
        }
        seasonDivisions.requireInSeason(divisionId, team.getSeasonId());
        if (!withAComingGame(Set.of(team.getId())).isEmpty()) {
            throw new WrongStateException();
        }
        team.setDivisionId(divisionId);
    }

    private Set<Long> withAComingGame(Set<Long> teamIds) {
        return teamIds.isEmpty()
                ? Set.of()
                : gameSideRepository.findLeagueTeamIdsWithAComingGame(teamIds, Instant.now());
    }

    private Set<Long> withAWaitingScore(Set<Long> teamIds) {
        return teamIds.isEmpty() ? Set.of() : gameSideRepository.findLeagueTeamIdsWithAWaitingScore(teamIds);
    }

    @Override
    @Transactional
    public DeleteLeagueTeamResult deleteTeam(Long teamId, PlaygroundPrincipal principal) {
        LeagueTeam team =
                lockOpenTeam(teamId, PlaygroundResourceAction.DELETE, principal).team();
        if (!withAWaitingScore(Set.of(teamId)).isEmpty()) {
            throw new WrongStateException();
        }
        if (gameSideRepository.countByLeagueTeamId(teamId) == 0) {
            teamRepository.delete(team);
            return new DeleteLeagueTeamResult.HardDeleted(teamId);
        }
        team.setArchivedAt(Instant.now());
        playerRepository.findUserIdsOnTeam(teamId).forEach(gameEventPublisher::pushRoleLost);
        return new DeleteLeagueTeamResult.Archived(teamRepository.save(team));
    }

    @Override
    @Transactional
    public List<LeagueTeam> copyTeams(Long fromSeasonId, Long toSeasonId, PlaygroundPrincipal principal) {
        SeasonInLeague to = lockSeasonForNewTeams(toSeasonId, principal);
        to.requireOpen();
        Long leagueId = to.league().getId();
        if (seasonRepository.findByIdAndLeagueId(fromSeasonId, leagueId).isEmpty()) {
            throw new SeasonNotFoundException(fromSeasonId);
        }

        Set<String> namesThere = teamRepository.findBySeasonIdAndArchivedAtIsNull(toSeasonId).stream()
                .map(team -> inAnyCase(team.getName()))
                .collect(Collectors.toSet());
        List<LeagueTeam> missing = teamRepository.findBySeasonIdAndArchivedAtIsNull(fromSeasonId).stream()
                .filter(team -> !namesThere.contains(inAnyCase(team.getName())))
                .sorted(Comparator.comparing(LeagueTeam::getId))
                .toList();
        if (missing.isEmpty()) {
            return List.of();
        }

        Map<Long, Long> divisionIdByOldId = seasonDivisions.copy(fromSeasonId, toSeasonId);
        Map<Long, LeagueTeam> copyByTeamId = new LinkedHashMap<>();
        for (LeagueTeam team : missing) {
            LeagueTeam copy = new LeagueTeam();
            copy.setSeasonId(toSeasonId);
            copy.setName(team.getName());
            copy.setColor(team.getColor());
            copy.setDivisionId(divisionIdByOldId.get(team.getDivisionId()));
            copyByTeamId.put(team.getId(), teamRepository.save(copy));
        }
        copyPlayers(copyByTeamId, leagueId, principal.id());
        log.debug("{} teams copied from season {} to {}", copyByTeamId.size(), fromSeasonId, toSeasonId);
        return List.copyOf(copyByTeamId.values());
    }

    private void copyPlayers(Map<Long, LeagueTeam> copyByTeamId, Long leagueId, Long actorUserId) {
        List<LeagueTeamPlayer> players =
                playerRepository.findByTeamIdInAndEndedAtIsNullOrderByJoinedAtAscIdAsc(copyByTeamId.keySet());
        Map<Long, Person> membersByUserId = membersWithAccount(players, leagueId);
        Map<Long, Person> membersByPersonId = typedMembers(players, leagueId);
        Instant now = Instant.now();
        Map<PersonOnTeam, LeagueTeamPlayer> copies = new LinkedHashMap<>();
        for (LeagueTeamPlayer player : players) {
            Person member = player.getUserId() == null
                    ? membersByPersonId.get(player.getPerson().getId())
                    : membersByUserId.get(player.getUserId());
            if (member == null) {
                continue;
            }
            Long teamId = copyByTeamId.get(player.getTeamId()).getId();
            LeagueTeamPlayer copy = copies.computeIfAbsent(
                    new PersonOnTeam(member.getId(), teamId), _ -> new LeagueTeamPlayer(teamId, member, now));
            copy.setCaptain(copy.isCaptain() || player.isCaptain());
            if (copy.getNumber() == null) {
                copy.setNumber(player.getNumber());
            }
        }
        Map<Long, CopiedPlayer> copiedByUserId = new LinkedHashMap<>();
        for (LeagueTeamPlayer copy : playerRepository.saveAll(copies.values())) {
            if (copy.getUserId() != null) {
                copiedByUserId.putIfAbsent(copy.getUserId(), new CopiedPlayer(copy.getUserId(), copy.getId()));
            }
        }
        eventPublisher.publishEvent(new TeamsCopiedEvent(leagueId, List.copyOf(copiedByUserId.values()), actorUserId));
    }

    private Map<Long, Person> membersWithAccount(List<LeagueTeamPlayer> players, Long leagueId) {
        Set<Long> userIds = players.stream()
                .map(LeagueTeamPlayer::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return membershipRepository.findByCommunityIdAndPerson_UserIdInAndEndedAtIsNull(leagueId, userIds).stream()
                .collect(Collectors.toMap(Membership::getUserId, Membership::getPerson));
    }

    private Map<Long, Person> typedMembers(List<LeagueTeamPlayer> players, Long leagueId) {
        Set<Long> personIds = players.stream()
                .filter(player -> player.getUserId() == null)
                .map(player -> player.getPerson().getId())
                .collect(Collectors.toSet());
        return membershipRepository
                .findByCommunityIdInAndPerson_IdInAndEndedAtIsNull(Set.of(leagueId), personIds)
                .stream()
                .collect(Collectors.toMap(member -> member.getPerson().getId(), Membership::getPerson));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<LeagueTeamQuestion, Boolean> can(Set<LeagueTeamQuestion> questions, PlaygroundPrincipal principal) {
        return permissionContext.answer(questions, this::requestsForThePossible, principal);
    }

    private Map<LeagueTeamQuestion, PermissionActionsOnResource> requestsForThePossible(
            Set<LeagueTeamQuestion> questions) {
        Map<Long, TeamInLeague> teams = leagueSeasons.findTeams(
                questions.stream().map(LeagueTeamQuestion::teamId).collect(Collectors.toSet()));
        Set<Long> withAComingGame = withAComingGame(teamsAskedAbout(LeagueTeamAction.MOVE, questions));
        Set<Long> withAWaitingScore = withAWaitingScore(teamsAskedAbout(LeagueTeamAction.DELETE, questions));

        Map<LeagueTeamQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (LeagueTeamQuestion question : questions) {
            TeamInLeague team = teams.get(question.teamId());
            boolean isHeldByAGame =
                    switch (question.action()) {
                        case MOVE -> withAComingGame.contains(question.teamId());
                        case DELETE -> withAWaitingScore.contains(question.teamId());
                        case UPDATE, ADD_PLAYER, INVITE -> false;
                    };
            if (team == null || !team.isOpen() || isHeldByAGame) {
                continue;
            }
            PlaygroundResourceAction action =
                    switch (question.action()) {
                        case UPDATE, MOVE -> PlaygroundResourceAction.UPDATE;
                        case DELETE -> PlaygroundResourceAction.DELETE;
                        case ADD_PLAYER -> PlaygroundResourceAction.ADD;
                        case INVITE -> PlaygroundResourceAction.INVITE;
                    };
            requests.put(question, new PermissionActionsOnResource(team.resource(), action));
        }
        return requests;
    }

    private static Set<Long> teamsAskedAbout(LeagueTeamAction action, Set<LeagueTeamQuestion> questions) {
        return questions.stream()
                .filter(question -> question.action() == action)
                .map(LeagueTeamQuestion::teamId)
                .collect(Collectors.toSet());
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
        for (TeamOfPlayerRow row : playerRepository.findTeamsOfPlayers(personIds, seasonIds)) {
            LeagueTeam team = row.getTeam();
            List<LeagueTeam> asked =
                    teams.get(new PlayerInSeason(row.getLeagueId(), team.getSeasonId(), row.getPersonId()));
            if (asked != null && !asked.contains(team)) {
                asked.add(team);
            }
        }
        return teams;
    }

    private SeasonInLeague lockSeasonForNewTeams(Long seasonId, PlaygroundPrincipal principal) {
        SeasonInLeague season = leagueSeasons.lockSeason(seasonId);
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.teamResource(null, season.league()),
                PlaygroundResourceAction.CREATE);
        return season;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long lockLeagueToInvite(Long teamId, PlaygroundPrincipal principal) {
        return lockOpenTeam(teamId, PlaygroundResourceAction.INVITE, principal).leagueId();
    }

    private TeamInLeague lockOpenTeam(Long teamId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        TeamInLeague team = leagueSeasons.lockTeam(teamId);
        permissionContext.assertAllowed(principal, team.resource(), action);
        team.requireOpen();
        return team;
    }

    private static String accepted(String name) {
        return CommunityNames.stripped(name, LeagueTeam.MAX_NAME_LENGTH);
    }

    private static String inAnyCase(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private record PersonOnTeam(Long personId, Long teamId) {}
}
