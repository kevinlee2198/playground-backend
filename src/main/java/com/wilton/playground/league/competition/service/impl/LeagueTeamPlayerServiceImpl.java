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
import com.wilton.playground.league.competition.service.LeagueTeamPlayerQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.dto.AddTeamPlayerRequest;
import com.wilton.playground.league.competition.service.impl.LeagueTeams.TeamInLeague;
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
    private final LeagueTeams leagueTeams;
    private final LeaguePermissionContext permissionContext;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    LeagueTeamPlayerServiceImpl(
            LeagueTeamPlayerRepository playerRepository,
            MembershipRepository membershipRepository,
            MembershipService membershipService,
            LeagueTeams leagueTeams,
            LeaguePermissionContext permissionContext,
            GameEventPublisher gameEventPublisher) {
        this.playerRepository = playerRepository;
        this.membershipRepository = membershipRepository;
        this.membershipService = membershipService;
        this.leagueTeams = leagueTeams;
        this.permissionContext = permissionContext;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public LeagueTeamPlayer addPlayer(AddTeamPlayerRequest request, PlaygroundPrincipal principal) {
        TeamInLeague team = leagueTeams.lock(request.teamId());
        permissionContext.assertAllowed(principal, team.resource(), PlaygroundResourceAction.ADD);
        return request.name() == null
                ? addMember(team, request.memberId(), principal)
                : addTypedName(team, request, principal);
    }

    private LeagueTeamPlayer addTypedName(
            TeamInLeague team, AddTeamPlayerRequest request, PlaygroundPrincipal principal) {
        Long leagueId = team.in().league().getId();
        Optional<Membership> added = membershipRepository.findByCommunityIdAndRequestId(leagueId, request.requestId());
        if (added.isPresent()) {
            return playerOn(team, playersInSeason(team, added.get().getPerson()))
                    .orElseThrow(WrongStateException::new);
        }
        team.requireOpen();
        Membership member = membershipService.createTypedNameUnchecked(
                leagueId, request.name(), request.requestId(), principal.id());
        return join(team, member.getPerson());
    }

    private LeagueTeamPlayer addMember(TeamInLeague team, Long memberId, PlaygroundPrincipal principal) {
        team.requireOpen();
        Person person = membershipRepository
                .findByIdAndEndedAtIsNull(memberId)
                .filter(member ->
                        member.getCommunityId().equals(team.in().league().getId()))
                .map(Membership::getPerson)
                .orElseThrow(() -> new ResourceNotFoundException("Member", "id", memberId));
        List<LeagueTeamPlayer> inSeason = playersInSeason(team, person);
        Optional<LeagueTeamPlayer> already = playerOn(team, inSeason);
        if (already.isPresent()) {
            return already.get();
        }
        inSeason.forEach(
                onAnotherTeam -> requireAllowed(team, onAnotherTeam, PlaygroundResourceAction.MOVE, principal));
        return join(team, person);
    }

    @Override
    @Transactional
    public void removePlayer(Long teamPlayerId, PlaygroundPrincipal principal) {
        TeamInLeague team = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        requireAllowed(team, player, PlaygroundResourceAction.REMOVE, principal);
        team.requireOpen();
        end(player, principal);
    }

    @Override
    @Transactional
    public LeagueTeamPlayer movePlayer(Long teamPlayerId, Long teamId, PlaygroundPrincipal principal) {
        TeamInLeague from = lockTeamOf(teamPlayerId);
        LeagueTeamPlayer player = activePlayer(teamPlayerId);
        requireAllowed(from, player, PlaygroundResourceAction.MOVE, principal);
        from.requireOpen();
        if (player.getTeamId().equals(teamId)) {
            return player;
        }
        TeamInLeague to = Optional.ofNullable(leagueTeams.find(Set.of(teamId)).get(teamId))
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
        requireAllowed(team, player, PlaygroundResourceAction.MAKE_CAPTAIN, principal);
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
        return permissionContext.answer(questions, principal == null ? Map.of() : possible(questions), principal);
    }

    private Map<LeagueTeamPlayerQuestion, PermissionActionsOnResource> possible(
            Set<LeagueTeamPlayerQuestion> questions) {
        Map<Long, LeagueTeamPlayer> players = playerRepository
                .findByIdInAndEndedAtIsNull(questions.stream()
                        .map(LeagueTeamPlayerQuestion::teamPlayerId)
                        .collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(LeagueTeamPlayer::getId, Function.identity()));
        Map<Long, TeamInLeague> teams = leagueTeams.find(
                players.values().stream().map(LeagueTeamPlayer::getTeamId).collect(Collectors.toSet()));
        Map<LeagueTeamPlayerQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (LeagueTeamPlayerQuestion question : questions) {
            LeagueTeamPlayer player = players.get(question.teamPlayerId());
            if (player == null || !teams.get(player.getTeamId()).isOpen()) {
                continue;
            }
            PlaygroundResourceAction action =
                    switch (question.action()) {
                        case REMOVE -> PlaygroundResourceAction.REMOVE;
                        case MOVE -> PlaygroundResourceAction.MOVE;
                        case MAKE_CAPTAIN ->
                            player.getUserId() == null || player.isCaptain()
                                    ? null
                                    : PlaygroundResourceAction.MAKE_CAPTAIN;
                    };
            if (action != null) {
                Long leagueId = teams.get(player.getTeamId()).in().league().getId();
                requests.put(
                        question,
                        new PermissionActionsOnResource(
                                LeaguePermissionContext.teamPlayerResource(player, leagueId), action));
            }
        }
        return requests;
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
        return leagueTeams.lock(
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
        if (player.isCaptain()) {
            gameEventPublisher.pushRoleLost(player.getUserId());
        }
        principal.attributes().clear();
    }

    private void requireAllowed(
            TeamInLeague team,
            LeagueTeamPlayer player,
            PlaygroundResourceAction action,
            PlaygroundPrincipal principal) {
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.teamPlayerResource(
                        player, team.in().league().getId()),
                action);
    }

    private static ResourceNotFoundException notFound(Long teamPlayerId) {
        return new ResourceNotFoundException("Team player", "id", teamPlayerId);
    }
}
