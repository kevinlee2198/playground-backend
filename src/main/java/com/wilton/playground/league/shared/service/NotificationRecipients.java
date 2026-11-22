package com.wilton.playground.league.shared.service;

import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Recipient math for the league notifications — the after-commit fan-out listener and the scheduled
 * reminder jobs. Repository-only: no principal, no Cerbos — both run as the system and only compute
 * user ids.
 */
@Component
public class NotificationRecipients {

    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final LeagueMembershipRepository leagueMembershipRepository;
    private final GroupMembershipRepository groupMembershipRepository;
    private final GameMemberRepository gameMemberRepository;

    @Autowired
    public NotificationRecipients(
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            LeagueTeamRepository leagueTeamRepository,
            LeagueMembershipRepository leagueMembershipRepository,
            GroupMembershipRepository groupMembershipRepository,
            GameMemberRepository gameMemberRepository) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.leagueMembershipRepository = leagueMembershipRepository;
        this.groupMembershipRepository = groupMembershipRepository;
        this.gameMemberRepository = gameMemberRepository;
    }

    /** Users on any of the game's team rosters plus its individual participants. */
    public Set<Long> gameRosters(Long gameId) {
        Set<Long> userIds = new HashSet<>(teamInstanceRepository.findUserIdsByGameId(gameId));
        userIds.addAll(individualParticipantRepository.findUserIdsByGameId(gameId));
        return userIds;
    }

    /** Captains of the league teams the game's team instances were created from. */
    public Set<Long> gameCaptains(Long gameId) {
        Set<Long> leagueTeamIds = teamInstanceRepository.findByGame_IdIn(Set.of(gameId)).stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (leagueTeamIds.isEmpty()) {
            return Set.of();
        }
        return leagueTeamRepository.findByIdIn(leagueTeamIds).stream()
                .map(LeagueTeam::getCaptainUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    public Set<Long> leagueMembers(Long leagueId) {
        return leagueMembershipRepository.findByLeagueIdAndDepartedAtIsNull(leagueId).stream()
                .map(LeagueMembership::getUserId)
                .collect(Collectors.toSet());
    }

    public Set<Long> leagueAdmins(Long leagueId) {
        return leagueMembershipRepository.findByLeagueIdAndRoleAndDepartedAtIsNull(leagueId, LeagueRole.ADMIN).stream()
                .map(LeagueMembership::getUserId)
                .collect(Collectors.toSet());
    }

    public Set<Long> groupMembers(Long groupId) {
        return groupMembershipRepository.findByGroupIdAndDepartedAtIsNull(groupId).stream()
                .map(GroupMembership::getUserId)
                .collect(Collectors.toSet());
    }

    public Set<Long> groupAdmins(Long groupId) {
        return groupMembershipRepository.findByGroupIdAndRoleAndDepartedAtIsNull(groupId, GroupRole.ADMIN).stream()
                .map(GroupMembership::getUserId)
                .collect(Collectors.toSet());
    }

    /** The game's OWNER and EDITOR members (the "scorekeeper" of requirements §8 #15). */
    public Set<Long> gameManagers(Long gameId) {
        return gameMemberRepository.findByGame_Id(gameId).stream()
                .map(member -> member.getUser().getId())
                .collect(Collectors.toSet());
    }
}
