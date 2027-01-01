package com.wilton.playground.league.shared.service;

import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideIdRow;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class NotificationRecipients {

    private final GameAthleteUserIdResolver athletes;
    private final GameSideRepository gameSideRepository;
    private final LeagueTeamPlayerRepository teamPlayerRepository;
    private final MembershipRepository membershipRepository;
    private final GameMemberRepository gameMemberRepository;

    @Autowired
    public NotificationRecipients(
            GameAthleteUserIdResolver athletes,
            GameSideRepository gameSideRepository,
            LeagueTeamPlayerRepository teamPlayerRepository,
            MembershipRepository membershipRepository,
            GameMemberRepository gameMemberRepository) {
        this.athletes = athletes;
        this.gameSideRepository = gameSideRepository;
        this.teamPlayerRepository = teamPlayerRepository;
        this.membershipRepository = membershipRepository;
        this.gameMemberRepository = gameMemberRepository;
    }

    public Set<Long> gameRosters(Long gameId) {
        return athletes.resolveAthleteUserIds(gameId);
    }

    public Set<Long> gameCaptains(Long gameId) {
        List<Long> leagueTeamIds = gameSideRepository.findLeagueTeamIdsByGameId(gameId);
        return leagueTeamIds.isEmpty() ? Set.of() : teamPlayerRepository.findUserIdsOfCaptains(leagueTeamIds);
    }

    public Set<Long> sideCaptains(Long gameId, Long sideId) {
        return captainsOfSides(gameId, side -> side.equals(sideId));
    }

    public Set<Long> captainsWhoMayConfirm(Long gameId, Long reportedSideId) {
        Set<Long> captains = new HashSet<>(captainsOfSides(gameId, side -> !side.equals(reportedSideId)));
        leagueTeamIdsOf(gameId, side -> side.equals(reportedSideId))
                .forEach(
                        reportingTeamId -> captains.removeAll(teamPlayerRepository.findUserIdsOnTeam(reportingTeamId)));
        return captains;
    }

    private Set<Long> captainsOfSides(Long gameId, Predicate<Long> whichSide) {
        List<Long> leagueTeamIds = leagueTeamIdsOf(gameId, whichSide);
        return leagueTeamIds.isEmpty() ? Set.of() : teamPlayerRepository.findUserIdsOfCaptains(leagueTeamIds);
    }

    private List<Long> leagueTeamIdsOf(Long gameId, Predicate<Long> whichSide) {
        return gameSideRepository.findIdRowsByGameIdIn(Set.of(gameId)).stream()
                .filter(side -> side.leagueTeamId() != null && whichSide.test(side.sideId()))
                .map(SideIdRow::leagueTeamId)
                .toList();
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

    public Set<Long> whoeverRunsTeam(Long teamId, Long leagueId) {
        Set<Long> captains = teamPlayerRepository.findUserIdsOfCaptains(Set.of(teamId));
        return captains.isEmpty() ? whoeverRuns(leagueId) : captains;
    }

    public Set<Long> gameManagers(Long gameId) {
        return gameMemberRepository.findByGame_Id(gameId).stream()
                .map(member -> member.getUser().getId())
                .collect(Collectors.toSet());
    }
}
