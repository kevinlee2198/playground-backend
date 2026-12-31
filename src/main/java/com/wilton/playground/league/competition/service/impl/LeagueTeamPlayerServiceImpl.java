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
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerAction;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.dto.AddTeamPlayerRequest;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LeagueTeamPlayerServiceImpl implements LeagueTeamPlayerService {

    private final LeagueTeamPlayerRepository playerRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipService membershipService;
    private final LeagueSeasons leagueSeasons;
    private final LeaguePermissionContext permissionContext;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    LeagueTeamPlayerServiceImpl(
            LeagueTeamPlayerRepository playerRepository,
            MembershipRepository membershipRepository,
            MembershipService membershipService,
            LeagueSeasons leagueSeasons,
            LeaguePermissionContext permissionContext,
            GameEventPublisher gameEventPublisher) {
        this.playerRepository = playerRepository;
        this.membershipRepository = membershipRepository;
        this.membershipService = membershipService;
        this.leagueSeasons = leagueSeasons;
        this.permissionContext = permissionContext;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public LeagueTeamPlayer addPlayer(AddTeamPlayerRequest request, PlaygroundPrincipal principal) {
        TeamInLeague team = leagueSeasons.lockTeam(request.teamId());
        permissionContext.assertAllowed(principal, team.resource(), PlaygroundResourceAction.ADD);
        return request.name() == null
                ? addMember(team, request.memberId(), principal)
                : addTypedName(team, request, principal);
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
        return join(team, member.getPerson());
    }

    private LeagueTeamPlayer addMember(TeamInLeague team, Long memberId, PlaygroundPrincipal principal) {
        team.requireOpen();
        Person person = membershipRepository
                .findByIdAndEndedAtIsNull(memberId)
                .filter(member -> member.getCommunityId().equals(team.leagueId()))
                .map(Membership::getPerson)
                .orElseThrow(() -> new ResourceNotFoundException("Member", "id", memberId));
        List<LeagueTeamPlayer> inSeason = playersInSeason(team, person);
        Optional<LeagueTeamPlayer> already = playerOn(team, inSeason);
        if (already.isPresent()) {
            return already.get();
        }
        inSeason.forEach(onAnotherTeam -> permissionContext.assertAllowed(
                principal, team.resourceOf(onAnotherTeam), PlaygroundResourceAction.MOVE));
        return join(team, person);
    }

    @Override
    @Transactional
    public void removePlayer(Long teamPlayerId, PlaygroundPrincipal principal) {
        TeamInLeague team = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        permissionContext.assertAllowed(principal, team.resourceOf(player), PlaygroundResourceAction.REMOVE);
        team.requireOpen();
        end(player, principal);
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
        end(player, principal);
        return playerOn(to, playersInSeason(to, player.getPerson())).orElseGet(() -> join(to, player.getPerson()));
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
                    .forEach(before -> {
                        before.setCaptain(false);
                        playerRepository.saveAndFlush(before);
                        gameEventPublisher.pushRoleLost(before.getUserId());
                    });
            player.setCaptain(true);
            playerRepository.save(player);
            principal.attributes().clear();
        }
        return team.team();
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
                        };
                requests.put(question, new PermissionActionsOnResource(team.resourceOf(player), action));
            }
        }
        return requests;
    }

    private static boolean isPossible(LeagueTeamPlayerAction action, LeagueTeamPlayer player) {
        return action != LeagueTeamPlayerAction.MAKE_CAPTAIN || (player.getUserId() != null && !player.isCaptain());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<LeagueTeamPlayer>> findPlayers(Collection<Long> teamIds) {
        return playerRepository.findByTeamIdInAndEndedAtIsNullOrderByJoinedAtAscIdAsc(teamIds).stream()
                .collect(Collectors.groupingBy(LeagueTeamPlayer::getTeamId));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LeagueTeamPlayer> findCaptains(Collection<Long> teamIds) {
        return playerRepository.findByTeamIdInAndCaptainTrueAndEndedAtIsNull(teamIds).stream()
                .collect(Collectors.toMap(LeagueTeamPlayer::getTeamId, Function.identity()));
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

    private LeagueTeamPlayer join(TeamInLeague team, Person person) {
        return playerRepository.save(new LeagueTeamPlayer(team.team().getId(), person, Instant.now()));
    }

    private void end(LeagueTeamPlayer player, PlaygroundPrincipal principal) {
        boolean theirOwn = principal.id().equals(player.getUserId());
        player.end(Instant.now(), theirOwn ? null : MembershipEndReason.REMOVED);
        playerRepository.save(player);
        if (player.getUserId() != null) {
            gameEventPublisher.pushRoleLost(player.getUserId());
        }
        principal.attributes().clear();
    }

    private static ResourceNotFoundException notFound(Long teamPlayerId) {
        return new ResourceNotFoundException("Team player", "id", teamPlayerId);
    }
}
