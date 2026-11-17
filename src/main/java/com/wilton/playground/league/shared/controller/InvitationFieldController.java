package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.InvitationOwnerReadGate;
import com.wilton.playground.league.shared.security.InvitationOwnerReadGate.ReadableOwners;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.stereotype.Controller;

/**
 * Field resolvers for {@code Invitation} and {@code InviteLink}: the read-gated {@code owner} (I5) and the user
 * fields. An invitee can read their own invitation without being able to read its owner (an UNLISTED league they
 * have not joined), so {@code owner} goes through {@link InvitationOwnerReadGate} and is null when denied. The
 * values are {@code LeagueGraphQLDto} / {@code GroupGraphQLDto}, which the default type resolver maps to the
 * {@code Owner} implementations by class name. {@code ownerArchived} skips that read gate on purpose: it is the one
 * bit {@code acceptInvitation} already gives the invitee.
 */
@Controller
public class InvitationFieldController {

    private final InvitationOwnerReadGate ownerReadGate;
    private final OwnerArchiveGate ownerArchiveGate;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public InvitationFieldController(
            InvitationOwnerReadGate ownerReadGate,
            OwnerArchiveGate ownerArchiveGate,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.ownerReadGate = ownerReadGate;
        this.ownerArchiveGate = ownerArchiveGate;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Invitation", field = "owner")
    public Map<InvitationGraphQLDto, Object> invitationOwner(
            List<InvitationGraphQLDto> invitations, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveOwners(invitations, InvitationGraphQLDto::ownerType, InvitationGraphQLDto::ownerId, principal);
    }

    @BatchMapping(typeName = "Invitation", field = "ownerArchived")
    public Map<InvitationGraphQLDto, Boolean> ownerArchived(List<InvitationGraphQLDto> invitations) {
        Instant now = Instant.now();
        Set<Long> leagueIds = new HashSet<>();
        Set<Long> groupIds = new HashSet<>();
        Set<InvitationGraphQLDto> tellable = new HashSet<>();
        for (InvitationGraphQLDto invitation : invitations) {
            if (canTellOwnerArchived(invitation, now)) {
                tellable.add(invitation);
                (invitation.ownerType() == OwnerType.LEAGUE ? leagueIds : groupIds).add(invitation.ownerId());
            }
        }
        Set<Long> archivedLeagues = ownerArchiveGate.archivedIds(OwnerType.LEAGUE, leagueIds);
        Set<Long> archivedGroups = ownerArchiveGate.archivedIds(OwnerType.GROUP, groupIds);

        Map<InvitationGraphQLDto, Boolean> result = new HashMap<>();
        for (InvitationGraphQLDto invitation : invitations) {
            Set<Long> archived = invitation.ownerType() == OwnerType.LEAGUE ? archivedLeagues : archivedGroups;
            result.put(invitation, tellable.contains(invitation) && archived.contains(invitation.ownerId()));
        }
        return result;
    }

    /** Only SENT and REVOKED invitations that have not expired: what accept answers with the archived error. */
    private static boolean canTellOwnerArchived(InvitationGraphQLDto invitation, Instant now) {
        boolean pendingOrRevoked =
                invitation.status() == InvitationStatus.SENT || invitation.status() == InvitationStatus.REVOKED;
        return pendingOrRevoked
                && invitation.expiresAt() != null
                && !invitation.expiresAt().isBefore(now);
    }

    @BatchMapping(typeName = "InviteLink", field = "owner")
    public Map<InviteLinkGraphQLDto, Object> inviteLinkOwner(
            List<InviteLinkGraphQLDto> links, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveOwners(links, InviteLinkGraphQLDto::ownerType, InviteLinkGraphQLDto::ownerId, principal);
    }

    @BatchMapping(typeName = "Invitation", field = "invitee")
    public Map<InvitationGraphQLDto, UserGraphQLDto> invitee(
            List<InvitationGraphQLDto> invitations, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(invitations, InvitationGraphQLDto::inviteeUserId, principal);
    }

    @BatchMapping(typeName = "Invitation", field = "invitedBy")
    public Map<InvitationGraphQLDto, UserGraphQLDto> invitedBy(
            List<InvitationGraphQLDto> invitations, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(invitations, InvitationGraphQLDto::invitedByUserId, principal);
    }

    @BatchMapping(typeName = "Invitation", field = "acceptedBy")
    public Map<InvitationGraphQLDto, UserGraphQLDto> acceptedBy(
            List<InvitationGraphQLDto> invitations, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(invitations, InvitationGraphQLDto::acceptedByUserId, principal);
    }

    @BatchMapping(typeName = "InviteLink", field = "createdBy")
    public Map<InviteLinkGraphQLDto, UserGraphQLDto> createdBy(
            List<InviteLinkGraphQLDto> links, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(links, InviteLinkGraphQLDto::createdByUserId, principal);
    }

    @BatchMapping(typeName = "InviteLink", field = "revokedBy")
    public Map<InviteLinkGraphQLDto, UserGraphQLDto> revokedBy(
            List<InviteLinkGraphQLDto> links, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(links, InviteLinkGraphQLDto::revokedByUserId, principal);
    }

    private <S> Map<S, UserGraphQLDto> users(List<S> sources, Function<S, Long> userId, PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(sources, userId, principal, playgroundUserService, conversionService);
    }

    private <S> Map<S, Object> resolveOwners(
            List<S> sources,
            Function<S, OwnerType> ownerTypeOf,
            Function<S, Long> ownerIdOf,
            PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        Set<Long> groupIds = new HashSet<>();
        for (S source : sources) {
            (ownerTypeOf.apply(source) == OwnerType.LEAGUE ? leagueIds : groupIds).add(ownerIdOf.apply(source));
        }
        ReadableOwners owners = ownerReadGate.readableOwners(
                leagueIds, groupIds, principal != null ? principal : SecurityUtil.getAnonymousUser());

        Map<Long, LeagueGraphQLDto> leagues = new HashMap<>();
        for (League league : owners.leagues().values()) {
            leagues.put(league.getId(), conversionService.convert(league, LeagueGraphQLDto.class));
        }
        Map<Long, GroupGraphQLDto> groups = new HashMap<>();
        for (Group group : owners.groups().values()) {
            groups.put(group.getId(), conversionService.convert(group, GroupGraphQLDto.class));
        }
        Map<S, Object> result = new HashMap<>();
        for (S source : sources) {
            Long ownerId = ownerIdOf.apply(source);
            result.put(
                    source, ownerTypeOf.apply(source) == OwnerType.LEAGUE ? leagues.get(ownerId) : groups.get(ownerId));
        }
        return result;
    }
}
