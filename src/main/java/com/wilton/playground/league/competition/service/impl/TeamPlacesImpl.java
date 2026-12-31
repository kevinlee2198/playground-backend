package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.event.TeamPlayerChanged;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.service.TeamPlaces;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
    private final GameEventPublisher gameEventPublisher;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    TeamPlacesImpl(
            LeagueTeamPlayerRepository playerRepository,
            InviteLinkRepository inviteLinkRepository,
            LeagueSeasons leagueSeasons,
            GameEventPublisher gameEventPublisher,
            ApplicationEventPublisher eventPublisher) {
        this.playerRepository = playerRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.leagueSeasons = leagueSeasons;
        this.gameEventPublisher = gameEventPublisher;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveTeam(Long leagueId, LeagueTeamPlayer player, Long actorUserId) {
        boolean theirOwn = actorUserId.equals(player.getUserId());
        end(player, Instant.now(), theirOwn ? null : MembershipEndReason.REMOVED, actorUserId);
        if (player.getUserId() != null) {
            gameEventPublisher.pushRoleLost(player.getUserId());
        }
        eventPublisher.publishEvent(TeamPlayerChanged.left(leagueId, player, actorUserId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveLeague(Long leagueId, Long personId, Instant endedAt, Long actorUserId) {
        List<LeagueTeamPlayer> places = playerRepository.findActiveInLeague(personId, leagueId);
        Map<Long, TeamInLeague> teams = leagueSeasons.findTeams(
                places.stream().map(LeagueTeamPlayer::getTeamId).collect(Collectors.toSet()));
        for (LeagueTeamPlayer place : places) {
            end(place, endedAt, null, actorUserId);
            if (teams.get(place.getTeamId()).isOpen()) {
                eventPublisher.publishEvent(TeamPlayerChanged.left(leagueId, place, actorUserId));
            }
        }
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
