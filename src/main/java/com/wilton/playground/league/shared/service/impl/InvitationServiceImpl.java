package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.InvitationSentEvent;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class InvitationServiceImpl implements InvitationService {

    private static final int MAX_AT_ONCE = 60;

    private final InvitationRepository invitationRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipService membershipService;
    private final Communities communities;
    private final PlaygroundUserService playgroundUserService;
    private final FollowService followService;
    private final LeaguePermissionContext permissionContext;
    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    InvitationServiceImpl(
            InvitationRepository invitationRepository,
            MembershipRepository membershipRepository,
            MembershipService membershipService,
            Communities communities,
            PlaygroundUserService playgroundUserService,
            FollowService followService,
            LeaguePermissionContext permissionContext,
            LeagueRateLimiter rateLimiter,
            ApplicationEventPublisher eventPublisher) {
        this.invitationRepository = invitationRepository;
        this.membershipRepository = membershipRepository;
        this.membershipService = membershipService;
        this.communities = communities;
        this.playgroundUserService = playgroundUserService;
        this.followService = followService;
        this.permissionContext = permissionContext;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public InvitedPeople invite(
            CommunityKind kind, Long communityId, List<Long> userIds, PlaygroundPrincipal principal) {
        Community community = communities.lock(kind, communityId);
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.resourceIn(communityId, ResourceKinds.INVITATION, null),
                PlaygroundResourceAction.SEND);
        Communities.requireNotArchived(community);
        Set<Long> asked = new LinkedHashSet<>(userIds);
        if (asked.isEmpty() || asked.size() > MAX_AT_ONCE) {
            throw new SizeException();
        }

        List<Membership> members =
                membershipRepository.findByCommunityIdAndPerson_UserIdInAndEndedAtIsNull(communityId, asked);
        List<Invitation> open = invitationRepository.findByCommunityIdAndInviteeUserIdInAndStatus(
                communityId, asked, InvitationStatus.SENT);
        Set<Long> others = new LinkedHashSet<>(asked);
        members.forEach(member -> others.remove(member.getUserId()));
        open.forEach(invitation -> others.remove(invitation.getInviteeUserId()));

        Set<Long> invitable = invitable(communityId, others, principal);
        List<Long> notInvited =
                others.stream().filter(userId -> !invitable.contains(userId)).toList();
        List<Invitation> sent =
                send(communityId, others.stream().filter(invitable::contains).toList(), principal);
        return new InvitedPeople(
                members, Stream.concat(open.stream(), sent.stream()).toList(), notInvited);
    }

    private Set<Long> invitable(Long communityId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> invitable = playgroundUserService.getUsers(userIds, Scrollable.unbounded(), principal).stream()
                .map(PlaygroundUser::getId)
                .collect(Collectors.toCollection(HashSet::new));
        invitable.removeAll(followService.blockedAmong(userIds, Set.of(principal.id())));
        invitable.removeAll(invitationRepository.findUserIdsWhoDeclinedAndNeverJoinedSince(communityId, userIds));
        return invitable;
    }

    private List<Invitation> send(Long communityId, List<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        rateLimiter.tryConsumeOrThrow("sendInvitations:" + principal.id(), userIds.size());
        Instant now = Instant.now();
        List<Invitation> sent = invitationRepository.saveAll(userIds.stream()
                .map(userId -> new Invitation(communityId, userId, principal.id(), now))
                .toList());
        for (Invitation invitation : sent) {
            eventPublisher.publishEvent(new InvitationSentEvent(
                    invitation.getId(), communityId, invitation.getInviteeUserId(), principal.id()));
        }
        return sent;
    }

    @Override
    @Transactional
    public Community accept(Long invitationId, PlaygroundPrincipal principal) {
        Community community = lockedCommunityOf(invitationId);
        Invitation invitation = requireAllowed(invitationId, PlaygroundResourceAction.ACCEPT, principal);
        if (invitation.getStatus() != InvitationStatus.SENT) {
            if (membershipRepository.existsByCommunityIdAndPerson_UserIdAndEndedAtIsNull(
                    community.getId(), principal.id())) {
                return community;
            }
            throw new WrongStateException();
        }
        membershipService.join(
                community.getKind(),
                community.getId(),
                principal.id(),
                community.getKind() == CommunityKind.ORGANIZATION ? MembershipRole.ADMIN : MembershipRole.MEMBER,
                invitation.getInvitedById());
        principal.attributes().clear();
        return community;
    }

    @Override
    @Transactional
    public void decline(Long invitationId, PlaygroundPrincipal principal) {
        lockedCommunityOf(invitationId);
        Invitation invitation = requireAllowed(invitationId, PlaygroundResourceAction.DECLINE, principal);
        if (invitation.getStatus() == InvitationStatus.DECLINED) {
            return;
        }
        requireOpen(invitation);
        invitation.decline(Instant.now());
        invitationRepository.save(invitation);
    }

    @Override
    @Transactional
    public void revoke(Long invitationId, PlaygroundPrincipal principal) {
        lockedCommunityOf(invitationId);
        Invitation invitation = requireAllowed(invitationId, PlaygroundResourceAction.REVOKE, principal);
        if (invitation.getStatus() == InvitationStatus.REVOKED) {
            return;
        }
        requireOpen(invitation);
        invitation.revoke();
        invitationRepository.save(invitation);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Invitation> findMine(Scrollable scrollable, PlaygroundPrincipal principal) {
        return invitationRepository.findByInviteeUserIdAndStatus(
                principal.id(), InvitationStatus.SENT, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Invitation> findOpen(Long communityId, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (!permissionContext.isListAllowed(principal, ResourceKinds.INVITATION, communityId)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        return invitationRepository.findByCommunityIdAndStatus(
                communityId, InvitationStatus.SENT, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    private Community lockedCommunityOf(Long invitationId) {
        return invitationRepository
                .findCommunityIdById(invitationId)
                .map(communities::lock)
                .orElseThrow(() -> notFound(invitationId));
    }

    private Invitation requireAllowed(
            Long invitationId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Invitation invitation = invitationRepository.findById(invitationId).orElseThrow(() -> notFound(invitationId));
        permissionContext.assertAllowed(principal, LeaguePermissionContext.invitationResource(invitation), action);
        return invitation;
    }

    private static void requireOpen(Invitation invitation) {
        if (invitation.getStatus() != InvitationStatus.SENT) {
            throw new WrongStateException();
        }
    }

    private static RuntimeException notFound(Long invitationId) {
        return new ResourceNotFoundException("Invitation", "id", invitationId);
    }
}
