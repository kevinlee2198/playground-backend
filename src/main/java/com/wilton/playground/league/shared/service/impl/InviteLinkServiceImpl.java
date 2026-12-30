package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.security.ShareTokens;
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
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class InviteLinkServiceImpl implements InviteLinkService {

    private static final Duration GOOD_FOR = Duration.ofDays(30);

    private final InviteLinkRepository inviteLinkRepository;
    private final CommunityRepository communityRepository;
    private final MembershipService membershipService;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    InviteLinkServiceImpl(
            InviteLinkRepository inviteLinkRepository,
            CommunityRepository communityRepository,
            MembershipService membershipService,
            Communities communities,
            LeaguePermissionContext permissionContext) {
        this.inviteLinkRepository = inviteLinkRepository;
        this.communityRepository = communityRepository;
        this.membershipService = membershipService;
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
        InviteLink link = inviteLinkRepository
                .findByCommunityIdAndRevokedAtIsNull(communityId)
                .orElseGet(() -> new InviteLink(communityId, principal.id(), ShareTokens.newToken()));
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
        requireAllowed(community.getId(), PlaygroundResourceAction.REVOKE, principal);
        InviteLink link = inviteLinkRepository.findById(linkId).orElseThrow(() -> notFound(linkId));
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
        return inviteLinkRepository.findByCommunityIdAndRevokedAtIsNullAndExpiresAtAfter(communityId, Instant.now());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Community> findCommunity(String token, PlaygroundPrincipal principal) {
        return inviteLinkRepository
                .findWorking(token, Instant.now(), principal == null ? null : principal.id())
                .flatMap(link -> communityRepository.findById(link.getCommunityId()));
    }

    @Override
    @Transactional
    public Community join(String token, PlaygroundPrincipal principal) {
        Community community = communities.lock(requireWorking(token, principal).getCommunityId());
        InviteLink link = requireWorking(token, principal);
        membershipService.join(
                community.getKind(), community.getId(), principal.id(), MembershipRole.MEMBER, link.getCreatedById());
        principal.attributes().clear();
        return community;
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
