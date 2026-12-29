package com.wilton.playground.league.shared.service;

import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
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

    private final GameParticipantUserIdResolver participants;
    private final GameSideRepository gameSideRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final MembershipRepository membershipRepository;
    private final GameMemberRepository gameMemberRepository;

    @Autowired
    public NotificationRecipients(
            GameParticipantUserIdResolver participants,
            GameSideRepository gameSideRepository,
            LeagueTeamRepository leagueTeamRepository,
            MembershipRepository membershipRepository,
            GameMemberRepository gameMemberRepository) {
        this.participants = participants;
        this.gameSideRepository = gameSideRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.membershipRepository = membershipRepository;
        this.gameMemberRepository = gameMemberRepository;
    }

    public Set<Long> gameRosters(Long gameId) {
        return participants.resolveParticipantUserIds(gameId);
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

    public Set<Long> gameManagers(Long gameId) {
        return gameMemberRepository.findByGame_Id(gameId).stream()
                .map(member -> member.getUser().getId())
                .collect(Collectors.toSet());
    }
}
