package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.event.TeamPlayerChanged;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.service.TeamPlaces;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class TeamPlacesImpl implements TeamPlaces {

    private final LeagueTeamPlayerRepository playerRepository;
    private final InviteLinkRepository inviteLinkRepository;
    private final LeagueSeasons leagueSeasons;
    private final GameCommands gameCommands;
    private final GameEventPublisher gameEventPublisher;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    TeamPlacesImpl(
            LeagueTeamPlayerRepository playerRepository,
            InviteLinkRepository inviteLinkRepository,
            LeagueSeasons leagueSeasons,
            GameCommands gameCommands,
            GameEventPublisher gameEventPublisher,
            ApplicationEventPublisher eventPublisher) {
        this.playerRepository = playerRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.leagueSeasons = leagueSeasons;
        this.gameCommands = gameCommands;
        this.gameEventPublisher = gameEventPublisher;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveTeam(Long leagueId, LeagueTeam team, LeagueTeamPlayer player, Long actorUserId) {
        boolean theirOwn = actorUserId.equals(player.getUserId());
        end(player, Instant.now(), theirOwn ? null : MembershipEndReason.REMOVED, actorUserId);
        gameCommands.left(team.getId(), player.getPerson(), teamIdsOf(player.getPerson(), team.getSeasonId()));
        if (player.getUserId() != null) {
            gameEventPublisher.pushRoleLost(player.getUserId());
        }
        eventPublisher.publishEvent(TeamPlayerChanged.left(leagueId, player, actorUserId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveLeague(Long leagueId, Person person, Instant endedAt, Long actorUserId) {
        List<LeagueTeamPlayer> places = playerRepository.findActiveInLeague(person.getId(), leagueId);
        Map<Long, TeamInLeague> teams = teamsOf(places);
        for (LeagueTeamPlayer place : places) {
            end(place, endedAt, null, actorUserId);
            if (teams.get(place.getTeamId()).isOpen()) {
                eventPublisher.publishEvent(TeamPlayerChanged.left(leagueId, place, actorUserId));
            }
        }
        gameCommands.leftLeague(leagueId, person);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<Long> passToAccount(Long leagueId, Person typedName, Person account, Instant now) {
        List<LeagueTeamPlayer> places = playerRepository.findActiveInLeague(typedName.getId(), leagueId);
        Map<Long, TeamInLeague> teams = teamsOf(places);
        List<LeagueTeamPlayer> openPlaces = places.stream()
                .filter(place -> teams.get(place.getTeamId()).isOpen())
                .toList();
        Map<Long, Set<Long>> ownTeamIdsBySeason = openPlaces.stream()
                .map(place -> teams.get(place.getTeamId()).team().getSeasonId())
                .distinct()
                .collect(Collectors.toMap(Function.identity(), seasonId -> teamIdsOf(account, seasonId)));
        for (LeagueTeamPlayer place : openPlaces) {
            Long teamId = place.getTeamId();
            place.end(now, MembershipEndReason.CLAIMED);
            playerRepository.save(place);
            Set<Long> ownTeamIds =
                    ownTeamIdsBySeason.get(teams.get(teamId).team().getSeasonId());
            if (ownTeamIds.isEmpty()) {
                LeagueTeamPlayer own = new LeagueTeamPlayer(teamId, account, now);
                own.setNumber(place.getNumber());
                playerRepository.save(own);
            } else if (!ownTeamIds.contains(teamId)) {
                gameCommands.left(teamId, typedName, ownTeamIds);
            }
        }
        return openPlaces.stream().map(LeagueTeamPlayer::getTeamId).collect(Collectors.toSet());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void returnToTypedName(Person typedName) {
        List<LeagueTeamPlayer> places =
                playerRepository.findByPerson_IdAndEndReason(typedName.getId(), MembershipEndReason.CLAIMED);
        Map<Long, TeamInLeague> teams = teamsOf(places);
        for (LeagueTeamPlayer place : places) {
            if (teams.get(place.getTeamId()).isOpen()) {
                place.resume();
                playerRepository.save(place);
                gameCommands.joined(place.getTeamId(), typedName);
            }
        }
    }

    private Map<Long, TeamInLeague> teamsOf(List<LeagueTeamPlayer> places) {
        return leagueSeasons.findTeams(
                places.stream().map(LeagueTeamPlayer::getTeamId).collect(Collectors.toSet()));
    }

    private Set<Long> teamIdsOf(Person person, Long seasonId) {
        return playerRepository.findActiveInSeason(seasonId, person.getId(), person.getUserId()).stream()
                .map(LeagueTeamPlayer::getTeamId)
                .collect(Collectors.toSet());
    }

    private void end(LeagueTeamPlayer player, Instant endedAt, MembershipEndReason reason, Long actorUserId) {
        player.end(endedAt, reason);
        playerRepository.save(player);
        if (player.isCaptain()) {
            inviteLinkRepository.revokeOfTeam(player.getTeamId(), endedAt, actorUserId);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void endCaptaincy(LeagueTeamPlayer captain, Long actorUserId) {
        captain.setCaptain(false);
        playerRepository.saveAndFlush(captain);
        inviteLinkRepository.revokeOfTeam(captain.getTeamId(), Instant.now(), actorUserId);
        gameEventPublisher.pushRoleLost(captain.getUserId());
    }
}
