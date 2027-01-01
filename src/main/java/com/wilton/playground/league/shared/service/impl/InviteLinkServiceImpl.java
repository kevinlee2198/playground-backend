package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.service.LeagueTeamAction;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.LeagueTeamQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.InviteLinkService;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.league.shared.service.dto.InviteLinkDestination;
import com.wilton.playground.league.shared.service.dto.JoinedByLink;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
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
class InviteLinkServiceImpl implements InviteLinkService {

    private static final Duration GOOD_FOR = Duration.ofDays(30);

    private final InviteLinkRepository inviteLinkRepository;
    private final CommunityRepository communityRepository;
    private final MembershipService membershipService;
    private final LeagueTeamService teamService;
    private final LeagueTeamPlayerService teamPlayerService;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    InviteLinkServiceImpl(
            InviteLinkRepository inviteLinkRepository,
            CommunityRepository communityRepository,
            MembershipService membershipService,
            LeagueTeamService teamService,
            LeagueTeamPlayerService teamPlayerService,
            Communities communities,
            LeaguePermissionContext permissionContext) {
        this.inviteLinkRepository = inviteLinkRepository;
        this.communityRepository = communityRepository;
        this.membershipService = membershipService;
        this.teamService = teamService;
        this.teamPlayerService = teamPlayerService;
        this.communities = communities;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional
    public InviteLink share(CommunityKind kind, Long communityId, PlaygroundPrincipal principal) {
        Community community = communities.lock(kind, communityId);
        requireAllowed(communityId, PlaygroundResourceAction.SEND, principal);
        if (kind == CommunityKind.ORGANIZATION) {
            throw new InvalidRequestException();
        }
        Communities.requireNotArchived(community);
        return goodFromNow(inviteLinkRepository
                .findByCommunityIdAndTeamIdIsNullAndRevokedAtIsNull(communityId)
                .orElseGet(() -> new InviteLink(communityId, principal.id(), ShareTokens.newToken())));
    }

    @Override
    @Transactional
    public InviteLink shareOfTeam(Long teamId, PlaygroundPrincipal principal) {
        Long leagueId = teamService.lockLeagueToInvite(teamId, principal);
        return goodFromNow(inviteLinkRepository
                .findByTeamIdAndRevokedAtIsNull(teamId)
                .orElseGet(() -> InviteLink.ofTeam(teamId, leagueId, principal.id(), ShareTokens.newToken())));
    }

    private InviteLink goodFromNow(InviteLink link) {
        link.setExpiresAt(Instant.now().plus(GOOD_FOR));
        return inviteLinkRepository.save(link);
    }

    @Override
    @Transactional
    public void revoke(Long linkId, PlaygroundPrincipal principal) {
        Community community = inviteLinkRepository
                .findCommunityIdById(linkId)
                .map(communities::lock)
                .orElseThrow(() -> notFound(linkId));
        InviteLink link = inviteLinkRepository.findById(linkId).orElseThrow(() -> notFound(linkId));
        if (link.getTeamId() == null) {
            requireAllowed(community.getId(), PlaygroundResourceAction.REVOKE, principal);
        } else {
            permissionContext.assertAllowed(
                    principal,
                    LeaguePermissionContext.teamResource(link.getTeamId(), (League) community),
                    PlaygroundResourceAction.INVITE);
        }
        if (link.getRevokedAt() == null) {
            link.setRevokedAt(Instant.now());
            inviteLinkRepository.save(link);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InviteLink> findGood(Long communityId, PlaygroundPrincipal principal) {
        if (!permissionContext.isListAllowed(principal, ResourceKinds.INVITATION, communityId)) {
            return Optional.empty();
        }
        return inviteLinkRepository.findByCommunityIdAndTeamIdIsNullAndRevokedAtIsNullAndExpiresAtAfter(
                communityId, Instant.now());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, InviteLink> findGoodOfTeams(Collection<Long> teamIds, PlaygroundPrincipal principal) {
        Set<LeagueTeamQuestion> questions = teamIds.stream()
                .map(teamId -> new LeagueTeamQuestion(teamId, LeagueTeamAction.INVITE))
                .collect(Collectors.toSet());
        Set<Long> theirs = teamService.can(questions, principal).entrySet().stream()
                .filter(Map.Entry::getValue)
                .map(answer -> answer.getKey().teamId())
                .collect(Collectors.toSet());
        return theirs.isEmpty()
                ? Map.of()
                : inviteLinkRepository.findByTeamIdInAndRevokedAtIsNullAndExpiresAtAfter(theirs, Instant.now()).stream()
                        .collect(Collectors.toMap(InviteLink::getTeamId, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InviteLinkDestination> findDestination(String token, PlaygroundPrincipal principal) {
        Long viewerId = principal == null ? null : principal.id();
        return inviteLinkRepository
                .findWorking(token, Instant.now(), viewerId)
                .flatMap(link -> communityRepository
                        .findById(link.getCommunityId())
                        .map(community -> destination(community, link.getTeamId(), viewerId)));
    }

    private InviteLinkDestination destination(Community community, Long teamId, Long viewerId) {
        if (teamId == null) {
            boolean isMember = viewerId != null
                    && !membershipService
                            .findActive(Set.of(community.getId()), viewerId)
                            .isEmpty();
            return new InviteLinkDestination(community, isMember, null, null, false);
        }
        LeagueTeam team = teamService.findAllByIds(Set.of(teamId)).getFirst();
        LeagueTeam playsFor = viewerId == null
                ? null
                : teamPlayerService.findThisOrAnotherTeamOf(viewerId, team).orElse(null);
        boolean isOnTheTeam = playsFor != null && playsFor.getId().equals(teamId);
        LeagueTeam anotherTeam = isOnTheTeam ? null : playsFor;
        boolean canBeCaptain = anotherTeam == null
                && teamPlayerService.findCaptains(List.of(teamId)).isEmpty();
        return new InviteLinkDestination(community, isOnTheTeam, team, anotherTeam, canBeCaptain);
    }

    @Override
    @Transactional
    public JoinedByLink join(String token, boolean asCaptain, PlaygroundPrincipal principal) {
        Community community = communities.lock(requireWorking(token, principal).getCommunityId());
        InviteLink link = requireWorking(token, principal);
        LeagueTeam team = null;
        if (link.getTeamId() == null) {
            membershipService.join(
                    community.getKind(),
                    community.getId(),
                    principal.id(),
                    MembershipRole.MEMBER,
                    link.getCreatedById());
        } else {
            team = teamPlayerService.joinUnchecked(link.getTeamId(), asCaptain, principal);
        }
        principal.attributes().clear();
        return new JoinedByLink(community, team);
    }

    private InviteLink requireWorking(String token, PlaygroundPrincipal principal) {
        return inviteLinkRepository
                .findWorking(token, Instant.now(), principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("Invite link", "token", null));
    }

    private void requireAllowed(Long communityId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        permissionContext.assertAllowed(
                principal, LeaguePermissionContext.resourceIn(communityId, ResourceKinds.INVITATION, null), action);
    }

    private static RuntimeException notFound(Long linkId) {
        return new ResourceNotFoundException("Invite link", "id", linkId);
    }
}
