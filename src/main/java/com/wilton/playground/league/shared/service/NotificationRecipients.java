package com.wilton.playground.league.shared.service;

import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class NotificationRecipients {

    private final GameAthleteUserIdResolver athletes;
    private final GameSideRepository gameSideRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final MembershipRepository membershipRepository;
    private final GameMemberRepository gameMemberRepository;

    @Autowired
    public NotificationRecipients(
            GameAthleteUserIdResolver athletes,
            GameSideRepository gameSideRepository,
            LeagueTeamRepository leagueTeamRepository,
            MembershipRepository membershipRepository,
            GameMemberRepository gameMemberRepository) {
        this.athletes = athletes;
        this.gameSideRepository = gameSideRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.membershipRepository = membershipRepository;
        this.gameMemberRepository = gameMemberRepository;
    }

    public Set<Long> gameRosters(Long gameId) {
        return athletes.resolveAthleteUserIds(gameId);
    }

    public Set<Long> gameCaptains(Long gameId) {
        List<Long> leagueTeamIds = gameSideRepository.findLeagueTeamIdsByGameId(gameId);
        if (leagueTeamIds.isEmpty()) {
            return Set.of();
        }
        return leagueTeamRepository.findByIdIn(leagueTeamIds).stream()
                .map(LeagueTeam::getCaptainUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    public Set<Long> communityMembers(Long communityId) {
        return membershipRepository.findUserIds(communityId);
    }

    public Set<Long> communityAdmins(Long communityId) {
        return membershipRepository.findUserIdsByRole(communityId, MembershipRole.ADMIN);
    }

    public Set<Long> whoeverRuns(Long communityId) {
        return membershipRepository.findUserIdsOfAdmins(communityId);
    }

    public Set<Long> gameManagers(Long gameId) {
        return gameMemberRepository.findByGame_Id(gameId).stream()
                .map(member -> member.getUser().getId())
                .collect(Collectors.toSet());
    }
}
