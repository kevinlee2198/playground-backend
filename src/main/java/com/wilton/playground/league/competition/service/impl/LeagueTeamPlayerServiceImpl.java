package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.event.TeamPlayerChanged;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.NumberOnSideRow;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerAction;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.TeamPlaces;
import com.wilton.playground.league.competition.service.dto.AddTeamPlayerRequest;
import com.wilton.playground.league.competition.service.dto.NumberInLeague;
import com.wilton.playground.league.competition.service.dto.PersonOnSide;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.exception.InvalidShirtNumberException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class LeagueTeamPlayerServiceImpl implements LeagueTeamPlayerService {

    private static final Pattern SHIRT_NUMBER = Pattern.compile("[0-9]{1,3}");

    private final LeagueTeamPlayerRepository playerRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipService membershipService;
    private final TeamPlaces teamPlaces;
    private final LeagueSeasons leagueSeasons;
    private final LeaguePermissionContext permissionContext;
    private final Communities communities;
    private final GameCommands gameCommands;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transaction;

    @Autowired
    LeagueTeamPlayerServiceImpl(
            LeagueTeamPlayerRepository playerRepository,
            MembershipRepository membershipRepository,
            MembershipService membershipService,
            TeamPlaces teamPlaces,
            LeagueSeasons leagueSeasons,
            LeaguePermissionContext permissionContext,
            Communities communities,
            GameCommands gameCommands,
            ApplicationEventPublisher eventPublisher,
            PlatformTransactionManager transactionManager) {
        this.playerRepository = playerRepository;
        this.membershipRepository = membershipRepository;
        this.membershipService = membershipService;
        this.teamPlaces = teamPlaces;
        this.leagueSeasons = leagueSeasons;
        this.permissionContext = permissionContext;
        this.communities = communities;
        this.gameCommands = gameCommands;
        this.eventPublisher = eventPublisher;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public LeagueTeamPlayer addPlayer(AddTeamPlayerRequest request, PlaygroundPrincipal principal) {
        TeamInLeague team = leagueSeasons.lockTeam(request.teamId());
        permissionContext.assertAllowed(principal, team.resource(), PlaygroundResourceAction.ADD);
        requireShirtNumber(request.number());
        return request.name() == null ? addMember(team, request, principal) : addTypedName(team, request, principal);
    }

    private LeagueTeamPlayer addTypedName(
            TeamInLeague team, AddTeamPlayerRequest request, PlaygroundPrincipal principal) {
        Optional<Membership> added =
                membershipRepository.findByCommunityIdAndRequestId(team.leagueId(), request.requestId());
        if (added.isPresent()) {
            return playerOn(request.teamId(), playersInSeason(team, added.get().getPerson()))
                    .orElseThrow(WrongStateException::new);
        }
        team.requireOpen();
        Membership member = membershipService.createTypedNameUnchecked(
                team.leagueId(), request.name(), request.requestId(), principal.id());
        return join(team, member.getPerson(), request.number(), principal);
    }

    private LeagueTeamPlayer addMember(TeamInLeague team, AddTeamPlayerRequest request, PlaygroundPrincipal principal) {
        team.requireOpen();
        Person person = membershipRepository
                .findByIdAndEndedAtIsNull(request.memberId())
                .filter(member -> member.getCommunityId().equals(team.leagueId()))
                .map(Membership::getPerson)
                .orElseThrow(() -> new ResourceNotFoundException("Member", "id", request.memberId()));
        List<LeagueTeamPlayer> inSeason = playersInSeason(team, person);
        Optional<LeagueTeamPlayer> already = playerOn(request.teamId(), inSeason);
        if (already.isPresent()) {
            return already.get();
        }
        inSeason.forEach(onAnotherTeam -> permissionContext.assertAllowed(
                principal, team.resourceOf(onAnotherTeam), PlaygroundResourceAction.MOVE));
        return join(team, person, request.number(), principal);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public LeagueTeam joinUnchecked(Long teamId, boolean asCaptain, PlaygroundPrincipal principal) {
        TeamInLeague team = leagueSeasons.lockTeam(teamId);
        team.requireOpen();
        Person person = membershipService
                .join(CommunityKind.LEAGUE, team.leagueId(), principal.id(), MembershipRole.MEMBER, principal.id())
                .getPerson();
        List<LeagueTeamPlayer> inSeason = playersInSeason(team, person);
        if (inTheWay(teamId, inSeason).isPresent()) {
            throw new WrongStateException();
        }
        Optional<LeagueTeamPlayer> already = playerOn(teamId, inSeason);
        boolean becomesCaptain = asCaptain && findCaptains(Set.of(teamId)).isEmpty();
        if (already.isEmpty() || becomesCaptain) {
            LeagueTeamPlayer player = already.orElseGet(() -> new LeagueTeamPlayer(teamId, person, Instant.now()));
            player.setCaptain(becomesCaptain);
            saveJoined(team, player, principal);
        }
        return team.team();
    }

    @Override
    @Transactional
    public void removePlayer(Long teamPlayerId, PlaygroundPrincipal principal) {
        leave(lockPlace(teamPlayerId, PlaygroundResourceAction.REMOVE, principal), principal);
    }

    private void leave(PlayerOnTeam place, PlaygroundPrincipal principal) {
        teamPlaces.leaveTeam(place.team().leagueId(), place.team().team(), place.player(), principal.id());
        principal.attributes().clear();
    }

    @Override
    @Transactional
    public LeagueTeamPlayer movePlayer(Long teamPlayerId, Long teamId, PlaygroundPrincipal principal) {
        PlayerOnTeam from = lockPlace(teamPlayerId, PlaygroundResourceAction.MOVE, principal);
        if (from.player().getTeamId().equals(teamId)) {
            return from.player();
        }
        TeamInLeague to = Optional.ofNullable(
                        leagueSeasons.findTeams(Set.of(teamId)).get(teamId))
                .filter(team ->
                        team.team().getSeasonId().equals(from.team().team().getSeasonId()))
                .orElseThrow(InvalidRequestException::new);
        to.requireOpen();
        Person person = from.player().getPerson();
        LeagueTeamPlayer moved =
                playerOn(teamId, playersInSeason(to, person)).orElseGet(() -> join(to, person, null, principal));
        leave(from, principal);
        return moved;
    }

    @Override
    @Transactional
    public LeagueTeamPlayer changeNumber(Long teamPlayerId, String number, PlaygroundPrincipal principal) {
        LeagueTeamPlayer player = lockPlace(teamPlayerId, PlaygroundResourceAction.UPDATE, principal)
                .player();
        requireShirtNumber(number);
        player.setNumber(number);
        return playerRepository.save(player);
    }

    @Override
    @Transactional
    public LeagueTeam makeCaptain(Long teamPlayerId, PlaygroundPrincipal principal) {
        PlayerOnTeam place = lockPlace(teamPlayerId, PlaygroundResourceAction.MAKE_CAPTAIN, principal);
        LeagueTeamPlayer player = place.player();
        if (player.getUserId() == null) {
            throw new InvalidRequestException();
        }
        if (!player.isCaptain()) {
            playerRepository
                    .findByTeamIdInAndCaptainTrueAndEndedAtIsNull(Set.of(player.getTeamId()))
                    .forEach(before -> teamPlaces.endCaptaincy(before, principal.id()));
            player.setCaptain(true);
            playerRepository.save(player);
            principal.attributes().clear();
        }
        return place.team().team();
    }

    @Override
    @Transactional
    public LeagueTeam endCaptaincy(Long teamPlayerId, PlaygroundPrincipal principal) {
        PlayerOnTeam place = lockPlace(teamPlayerId, PlaygroundResourceAction.END_CAPTAINCY, principal);
        if (place.player().isCaptain()) {
            teamPlaces.endCaptaincy(place.player(), principal.id());
            principal.attributes().clear();
        }
        return place.team().team();
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public void endCaptaincies(Long personId) {
        for (Long leagueId : playerRepository.findLeagueIdsWhereCaptain(personId)) {
            transaction.executeWithoutResult(_ -> {
                communities.lock(leagueId);
                playerRepository
                        .findCaptainciesIn(leagueId, personId)
                        .forEach(captain -> teamPlaces.endCaptaincy(captain, captain.getUserId()));
            });
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<LeagueTeamPlayerQuestion, Boolean> can(
            Set<LeagueTeamPlayerQuestion> questions, PlaygroundPrincipal principal) {
        return permissionContext.answer(questions, this::requestsForThePossible, principal);
    }

    private Map<LeagueTeamPlayerQuestion, PermissionActionsOnResource> requestsForThePossible(
            Set<LeagueTeamPlayerQuestion> questions) {
        Map<Long, LeagueTeamPlayer> players = playerRepository
                .findByIdInAndEndedAtIsNull(questions.stream()
                        .map(LeagueTeamPlayerQuestion::teamPlayerId)
                        .collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(LeagueTeamPlayer::getId, Function.identity()));
        Map<Long, TeamInLeague> teams = leagueSeasons.findTeams(
                players.values().stream().map(LeagueTeamPlayer::getTeamId).collect(Collectors.toSet()));

        Map<LeagueTeamPlayerQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (LeagueTeamPlayerQuestion question : questions) {
            LeagueTeamPlayer player = players.get(question.teamPlayerId());
            if (player == null || !isPossible(question.action(), player)) {
                continue;
            }
            TeamInLeague team = teams.get(player.getTeamId());
            if (team.isOpen()) {
                PlaygroundResourceAction action =
                        switch (question.action()) {
                            case REMOVE -> PlaygroundResourceAction.REMOVE;
                            case MOVE -> PlaygroundResourceAction.MOVE;
                            case MAKE_CAPTAIN -> PlaygroundResourceAction.MAKE_CAPTAIN;
                            case END_CAPTAINCY -> PlaygroundResourceAction.END_CAPTAINCY;
                            case UPDATE -> PlaygroundResourceAction.UPDATE;
                        };
                requests.put(question, new PermissionActionsOnResource(team.resourceOf(player), action));
            }
        }
        return requests;
    }

    private static boolean isPossible(LeagueTeamPlayerAction action, LeagueTeamPlayer player) {
        return switch (action) {
            case MAKE_CAPTAIN -> player.getUserId() != null && !player.isCaptain();
            case END_CAPTAINCY -> player.isCaptain();
            case REMOVE, MOVE, UPDATE -> true;
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<LeagueTeamPlayer>> findPlayers(Collection<Long> teamIds) {
        return playerRepository.findByTeamIdInAndEndedAtIsNullOrderByJoinedAtAscIdAsc(teamIds).stream()
                .collect(Collectors.groupingBy(LeagueTeamPlayer::getTeamId));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LeagueTeamPlayer> findAllByIds(Collection<Long> teamPlayerIds) {
        return playerRepository.findByIdIn(teamPlayerIds).stream()
                .collect(Collectors.toMap(LeagueTeamPlayer::getId, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LeagueTeamPlayer> findCaptains(Collection<Long> teamIds) {
        return playerRepository.findByTeamIdInAndCaptainTrueAndEndedAtIsNull(teamIds).stream()
                .collect(Collectors.toMap(LeagueTeamPlayer::getTeamId, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LeagueTeam> findTeamInTheWay(LeagueTeam team, Long userId) {
        return inTheWay(team.getId(), playerRepository.findActiveInSeason(team.getSeasonId(), null, userId))
                .map(LeagueTeamPlayer::getTeamId)
                .map(teamId ->
                        leagueSeasons.findTeams(Set.of(teamId)).get(teamId).team());
    }

    private static Optional<LeagueTeamPlayer> inTheWay(Long teamId, List<LeagueTeamPlayer> inSeason) {
        return playerOn(teamId, inSeason).isPresent()
                ? Optional.empty()
                : inSeason.stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<PersonOnSide, NumberInLeague> findNumbers(Collection<PersonOnSide> persons) {
        Set<Long> sideIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        Set<Long> personIds = new HashSet<>();
        for (PersonOnSide person : persons) {
            sideIds.add(person.sideId());
            if (person.userId() == null) {
                personIds.add(person.personId());
            } else {
                userIds.add(person.userId());
            }
        }
        Map<PersonOnSide, NumberInLeague> numbers = new HashMap<>();
        for (NumberOnSideRow row : playerRepository.findNumbersOldestFirst(sideIds, userIds, personIds)) {
            numbers.put(
                    new PersonOnSide(row.getSideId(), row.getUserId(), row.getPersonId()),
                    new NumberInLeague(row.getLeagueId(), row.getNumber()));
        }
        return numbers;
    }

    private PlayerOnTeam lockPlace(Long teamPlayerId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        TeamInLeague team = leagueSeasons.lockTeam(
                playerRepository.findTeamIdById(teamPlayerId).orElseThrow(() -> notFound(teamPlayerId)));
        LeagueTeamPlayer player =
                playerRepository.findByIdAndEndedAtIsNull(teamPlayerId).orElseThrow(() -> notFound(teamPlayerId));
        permissionContext.assertAllowed(principal, team.resourceOf(player), action);
        team.requireOpen();
        return new PlayerOnTeam(player, team);
    }

    private List<LeagueTeamPlayer> playersInSeason(TeamInLeague team, Person person) {
        return playerRepository.findActiveInSeason(team.team().getSeasonId(), person.getId(), person.getUserId());
    }

    private static Optional<LeagueTeamPlayer> playerOn(Long teamId, List<LeagueTeamPlayer> inSeason) {
        return inSeason.stream()
                .filter(player -> player.getTeamId().equals(teamId))
                .findFirst();
    }

    private LeagueTeamPlayer join(TeamInLeague team, Person person, String number, PlaygroundPrincipal principal) {
        LeagueTeamPlayer player = new LeagueTeamPlayer(team.team().getId(), person, Instant.now());
        player.setNumber(number);
        return saveJoined(team, player, principal);
    }

    private LeagueTeamPlayer saveJoined(TeamInLeague team, LeagueTeamPlayer player, PlaygroundPrincipal principal) {
        boolean isNewOnTheTeam = player.getId() == null;
        LeagueTeamPlayer saved = playerRepository.save(player);
        if (isNewOnTheTeam) {
            gameCommands.joined(team.team().getId(), player.getPerson());
        }
        eventPublisher.publishEvent(TeamPlayerChanged.joined(team.leagueId(), saved, principal.id()));
        return saved;
    }

    private static void requireShirtNumber(String number) {
        if (number != null && !SHIRT_NUMBER.matcher(number).matches()) {
            throw new InvalidShirtNumberException();
        }
    }

    private static ResourceNotFoundException notFound(Long teamPlayerId) {
        return new ResourceNotFoundException("Team player", "id", teamPlayerId);
    }

    private record PlayerOnTeam(LeagueTeamPlayer player, TeamInLeague team) {}
}
