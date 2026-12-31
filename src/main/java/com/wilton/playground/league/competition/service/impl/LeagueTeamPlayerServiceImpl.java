package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.event.TeamPlayerJoinedEvent;
import com.wilton.playground.league.competition.event.TeamPlayerLeftEvent;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.NumberOnSideRow;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerAction;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.dto.AddTeamPlayerRequest;
import com.wilton.playground.league.competition.service.dto.NumberInLeague;
import com.wilton.playground.league.competition.service.dto.PersonOnSide;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.exception.InvalidShirtNumberException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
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
    private final InviteLinkRepository inviteLinkRepository;
    private final MembershipService membershipService;
    private final LeagueSeasons leagueSeasons;
    private final LeaguePermissionContext permissionContext;
    private final GameEventPublisher gameEventPublisher;
    private final Communities communities;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transaction;

    @Autowired
    LeagueTeamPlayerServiceImpl(
            LeagueTeamPlayerRepository playerRepository,
            MembershipRepository membershipRepository,
            InviteLinkRepository inviteLinkRepository,
            MembershipService membershipService,
            LeagueSeasons leagueSeasons,
            LeaguePermissionContext permissionContext,
            GameEventPublisher gameEventPublisher,
            Communities communities,
            ApplicationEventPublisher eventPublisher,
            PlatformTransactionManager transactionManager) {
        this.playerRepository = playerRepository;
        this.membershipRepository = membershipRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.membershipService = membershipService;
        this.leagueSeasons = leagueSeasons;
        this.permissionContext = permissionContext;
        this.gameEventPublisher = gameEventPublisher;
        this.communities = communities;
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
            return playerOn(team, playersInSeason(team, added.get().getPerson()))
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
        Optional<LeagueTeamPlayer> already = playerOn(team, inSeason);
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
        Optional<LeagueTeamPlayer> already = playerOn(team, inSeason);
        if (already.isEmpty() && !inSeason.isEmpty()) {
            throw new WrongStateException();
        }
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
        TeamInLeague team = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        permissionContext.assertAllowed(principal, team.resourceOf(player), PlaygroundResourceAction.REMOVE);
        team.requireOpen();
        end(team, player, principal);
    }

    @Override
    @Transactional
    public LeagueTeamPlayer movePlayer(Long teamPlayerId, Long teamId, PlaygroundPrincipal principal) {
        TeamInLeague from = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        permissionContext.assertAllowed(principal, from.resourceOf(player), PlaygroundResourceAction.MOVE);
        from.requireOpen();
        if (player.getTeamId().equals(teamId)) {
            return player;
        }
        TeamInLeague to = Optional.ofNullable(
                        leagueSeasons.findTeams(Set.of(teamId)).get(teamId))
                .filter(team -> team.team().getSeasonId().equals(from.team().getSeasonId()))
                .orElseThrow(InvalidRequestException::new);
        to.requireOpen();
        end(from, player, principal);
        return playerOn(to, playersInSeason(to, player.getPerson()))
                .orElseGet(() -> join(to, player.getPerson(), null, principal));
    }

    @Override
    @Transactional
    public LeagueTeamPlayer changeNumber(Long teamPlayerId, String number, PlaygroundPrincipal principal) {
        TeamInLeague team = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        permissionContext.assertAllowed(principal, team.resourceOf(player), PlaygroundResourceAction.UPDATE);
        team.requireOpen();
        requireShirtNumber(number);
        player.setNumber(number);
        return playerRepository.save(player);
    }

    @Override
    @Transactional
    public LeagueTeam makeCaptain(Long teamPlayerId, PlaygroundPrincipal principal) {
        TeamInLeague team = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        permissionContext.assertAllowed(principal, team.resourceOf(player), PlaygroundResourceAction.MAKE_CAPTAIN);
        team.requireOpen();
        if (player.getUserId() == null) {
            throw new InvalidRequestException();
        }
        if (!player.isCaptain()) {
            playerRepository
                    .findByTeamIdInAndCaptainTrueAndEndedAtIsNull(Set.of(player.getTeamId()))
                    .forEach(before -> demote(before, principal.id()));
            player.setCaptain(true);
            playerRepository.save(player);
            principal.attributes().clear();
        }
        return team.team();
    }

    @Override
    @Transactional
    public LeagueTeam endCaptaincy(Long teamPlayerId, PlaygroundPrincipal principal) {
        TeamInLeague team = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        permissionContext.assertAllowed(principal, team.resourceOf(player), PlaygroundResourceAction.END_CAPTAINCY);
        team.requireOpen();
        if (player.isCaptain()) {
            demote(player, principal.id());
            principal.attributes().clear();
        }
        return team.team();
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public void endCaptaincies(Long personId) {
        for (Long leagueId : playerRepository.findLeagueIdsWhereCaptain(personId)) {
            transaction.executeWithoutResult(_ -> {
                communities.lock(leagueId);
                playerRepository
                        .findCaptainciesIn(leagueId, personId)
                        .forEach(captain -> demote(captain, captain.getUserId()));
            });
        }
    }

    private void demote(LeagueTeamPlayer captain, Long actorUserId) {
        captain.setCaptain(false);
        playerRepository.saveAndFlush(captain);
        inviteLinkRepository.revokeOfTeam(captain.getTeamId(), Instant.now(), actorUserId);
        gameEventPublisher.pushRoleLost(captain.getUserId());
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
        List<Long> teamIds = playerRepository.findActiveInSeason(team.getSeasonId(), null, userId).stream()
                .map(LeagueTeamPlayer::getTeamId)
                .toList();
        if (teamIds.isEmpty() || teamIds.contains(team.getId())) {
            return Optional.empty();
        }
        Long first = teamIds.getFirst();
        return Optional.of(leagueSeasons.findTeams(Set.of(first)).get(first).team());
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
                    PersonOnSide.of(row.getSideId(), row.getUserId(), row.getPersonId()),
                    new NumberInLeague(row.getLeagueId(), row.getNumber()));
        }
        return numbers;
    }

    private TeamInLeague lockTeamOf(Long teamPlayerId) {
        return leagueSeasons.lockTeam(
                playerRepository.findTeamIdById(teamPlayerId).orElseThrow(() -> notFound(teamPlayerId)));
    }

    private LeagueTeamPlayer activePlayer(Long teamPlayerId) {
        return playerRepository.findByIdAndEndedAtIsNull(teamPlayerId).orElseThrow(() -> notFound(teamPlayerId));
    }

    private List<LeagueTeamPlayer> playersInSeason(TeamInLeague team, Person person) {
        return playerRepository.findActiveInSeason(team.team().getSeasonId(), person.getId(), person.getUserId());
    }

    private static Optional<LeagueTeamPlayer> playerOn(TeamInLeague team, List<LeagueTeamPlayer> inSeason) {
        return inSeason.stream()
                .filter(player -> player.getTeamId().equals(team.team().getId()))
                .findFirst();
    }

    private LeagueTeamPlayer join(TeamInLeague team, Person person, String number, PlaygroundPrincipal principal) {
        LeagueTeamPlayer player = new LeagueTeamPlayer(team.team().getId(), person, Instant.now());
        player.setNumber(number);
        return saveJoined(team, player, principal);
    }

    private LeagueTeamPlayer saveJoined(TeamInLeague team, LeagueTeamPlayer player, PlaygroundPrincipal principal) {
        LeagueTeamPlayer saved = playerRepository.save(player);
        eventPublisher.publishEvent(new TeamPlayerJoinedEvent(team.leagueId(), saved, principal.id()));
        return saved;
    }

    private static void requireShirtNumber(String number) {
        if (number != null && !SHIRT_NUMBER.matcher(number).matches()) {
            throw new InvalidShirtNumberException();
        }
    }

    private void end(TeamInLeague team, LeagueTeamPlayer player, PlaygroundPrincipal principal) {
        boolean theirOwn = principal.id().equals(player.getUserId());
        Instant now = Instant.now();
        player.end(now, theirOwn ? null : MembershipEndReason.REMOVED);
        playerRepository.save(player);
        if (player.isCaptain()) {
            inviteLinkRepository.revokeOfTeam(player.getTeamId(), now, principal.id());
        }
        if (player.getUserId() != null) {
            gameEventPublisher.pushRoleLost(player.getUserId());
        }
        eventPublisher.publishEvent(new TeamPlayerLeftEvent(team.leagueId(), player, principal.id()));
        principal.attributes().clear();
    }

    private static ResourceNotFoundException notFound(Long teamPlayerId) {
        return new ResourceNotFoundException("Team player", "id", teamPlayerId);
    }
}
