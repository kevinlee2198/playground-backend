package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.league.competition.controller.dto.AddLeagueMemberInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.AddLeagueMemberResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ArchiveLeagueResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DemoteFromLeagueAdminResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueArchivePreviewGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueFilterInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueMemberTargetInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueMembershipGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeaveLeagueResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.PromoteToLeagueAdminResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveLeagueMemberResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.GameDefaultsRequiredError;
import com.wilton.playground.league.competition.controller.dto.error.GameDefaultsSportMismatchError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientOrganizationRoleError;
import com.wilton.playground.league.competition.controller.dto.error.InvalidTimezoneError;
import com.wilton.playground.league.competition.controller.dto.error.LastAdminError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.OrganizationArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.OrganizationNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.SlugUnavailableError;
import com.wilton.playground.league.competition.controller.dto.error.StaleWriteError;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import com.wilton.playground.league.competition.service.LeagueMembershipService.MembershipState;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.ArchivedLeague;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueArchivePreview;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import com.wilton.playground.league.exception.GameDefaultsRequiredException;
import com.wilton.playground.league.exception.GameDefaultsSportMismatchException;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.controller.converter.GameDefaultsToGameMetadataResponse;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LeagueController {

    private final LeagueService leagueService;
    private final LeagueMembershipService leagueMembershipService;
    private final OrganizationService organizationService;
    private final ChatRoomService chatRoomService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;
    private final GameMetadataResponseFactory gameMetadataResponseFactory;

    @Autowired
    public LeagueController(
            LeagueService leagueService,
            LeagueMembershipService leagueMembershipService,
            OrganizationService organizationService,
            ChatRoomService chatRoomService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            GameMetadataResponseFactory gameMetadataResponseFactory) {
        this.leagueService = leagueService;
        this.leagueMembershipService = leagueMembershipService;
        this.organizationService = organizationService;
        this.chatRoomService = chatRoomService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.gameMetadataResponseFactory = gameMetadataResponseFactory;
    }

    // ============================================================================
    // Queries — readable without authentication for PUBLIC leagues
    // ============================================================================

    @QueryMapping
    public LeagueGraphQLDto league(@Argument String idOrSlug, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        PlaygroundPrincipal effective = principal != null ? principal : SecurityUtil.getAnonymousUser();
        return leagueService
                .resolveByIdOrSlug(idOrSlug, effective)
                .map(this::toLeagueDto)
                .orElse(null);
    }

    @QueryMapping
    public Window<LeagueGraphQLDto> leagues(@Argument LeagueFilterInputGraphQLDto filter, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        String nameContains = filter == null ? null : filter.nameContains();
        com.wilton.playground.common.shared.SportType sportType = filter == null ? null : filter.sportType();
        return leagueService
                .searchPublicLeagues(nameContains, sportType, new Scrollable(position, limit, sort))
                .map(this::toLeagueDto);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<LeagueGraphQLDto> myLeagues(
            @Argument LeagueRole role,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        return leagueService
                .findMyLeagues(principal, role, new Scrollable(position, limit, sort))
                .map(this::toLeagueDto);
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createLeague(
            @Argument CreateLeagueInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            League league =
                    leagueService.createLeague(conversionService.convert(input, CreateLeagueRequest.class), principal);
            return new CreateLeagueResponseGraphQLDto(toLeagueDto(league));
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), input.organizationId());
        } catch (OrganizationArchivedException e) {
            return new OrganizationArchivedError(e.getMessage(), input.organizationId());
        } catch (InvalidTimezoneException e) {
            return new InvalidTimezoneError(e.getMessage(), input.timezone());
        } catch (GameDefaultsRequiredException e) {
            return new GameDefaultsRequiredError(
                    e.getMessage(), e.getSportType(), sortedSports(e.getSupportedSports()));
        } catch (GameDefaultsSportMismatchException e) {
            return new GameDefaultsSportMismatchError(e.getMessage(), e.getExpectedSport(), e.getProvidedSport());
        } catch (SlugUnavailableException e) {
            return new SlugUnavailableError(e.getMessage(), e.getSlug());
        } catch (AccessDeniedException e) {
            return new InsufficientOrganizationRoleError(e.getMessage(), input.organizationId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLeague(
            @Argument UpdateLeagueInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            League league =
                    leagueService.updateLeague(conversionService.convert(input, UpdateLeagueRequest.class), principal);
            return new UpdateLeagueResponseGraphQLDto(toLeagueDto(league));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), input.leagueId());
        } catch (InvalidTimezoneException e) {
            return new InvalidTimezoneError(e.getMessage(), input.timezone());
        } catch (AccessDeniedException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), input.leagueId());
        } catch (StaleWriteException e) {
            return new StaleWriteError(e.getMessage(), "League", input.leagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object archiveLeague(@Argument Long leagueId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ArchivedLeague archived = leagueService.archiveLeague(leagueId, principal);
            return new ArchiveLeagueResponseGraphQLDto(toLeagueDto(archived.league()), archived.cancelledGameCount());
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), leagueId);
        } catch (AccessDeniedException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), leagueId);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addLeagueMember(
            @Argument AddLeagueMemberInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        // Direct-add path only. Email flow delegates to sendInvitations; the schema exposes
        // SendInvitationsResponse in the result union for forward-compat.
        if (input.recipient() == null || input.recipient().userId() == null) {
            throw new UnsupportedOperationException("Email-based addLeagueMember must go through sendInvitations");
        }
        try {
            LeagueRole role = input.role() == null ? LeagueRole.MEMBER : input.role();
            LeagueMembership membership = leagueMembershipService.addMember(
                    input.leagueId(), input.recipient().userId(), role, principal);
            return new AddLeagueMemberResponseGraphQLDto(toMembershipDto(membership));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), input.leagueId());
        } catch (AccessDeniedException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), input.leagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object promoteToLeagueAdmin(
            @Argument LeagueMemberTargetInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueMembership membership =
                    leagueMembershipService.promoteToAdmin(input.leagueId(), input.userId(), principal);
            return new PromoteToLeagueAdminResponseGraphQLDto(toMembershipDto(membership));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (AccessDeniedException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), input.leagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object demoteFromLeagueAdmin(
            @Argument LeagueMemberTargetInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueMembership membership =
                    leagueMembershipService.demoteFromAdmin(input.leagueId(), input.userId(), principal);
            return new DemoteFromLeagueAdminResponseGraphQLDto(toMembershipDto(membership));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (AccessDeniedException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), input.leagueId());
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), null, input.leagueId(), null);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeLeagueMember(
            @Argument LeagueMemberTargetInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueMembership membership =
                    leagueMembershipService.removeMember(input.leagueId(), input.userId(), principal);
            return new RemoveLeagueMemberResponseGraphQLDto(toMembershipDto(membership));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (AccessDeniedException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), input.leagueId());
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), null, input.leagueId(), null);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object leaveLeague(@Argument Long leagueId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueMembership membership = leagueMembershipService.leaveLeague(leagueId, principal);
            return new LeaveLeagueResponseGraphQLDto(toMembershipDto(membership));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), leagueId);
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), null, leagueId, null);
        }
    }

    // ============================================================================
    // Field resolvers — League
    // ============================================================================

    /**
     * Renders {@code League.gameDefaults} as the reused {@code GameMetadata} union. Returns null only
     * defensively — createLeague requires gameDefaults, so any league created through the API has
     * them.
     */
    @SchemaMapping(typeName = "League", field = "gameDefaults")
    public Object gameDefaults(LeagueGraphQLDto source) {
        GameDefaults defaults = source.getGameDefaults();
        if (defaults == null) {
            return null;
        }
        return GameDefaultsToGameMetadataResponse.toResponse(gameMetadataResponseFactory, defaults);
    }

    @SchemaMapping(typeName = "League", field = "members")
    public Window<LeagueMembershipGraphQLDto> leagueMembers(
            LeagueGraphQLDto source,
            @Argument LeagueRole role,
            @Argument com.wilton.playground.league.competition.controller.dto.LeagueMembershipStatus status,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        MembershipState state =
                status == com.wilton.playground.league.competition.controller.dto.LeagueMembershipStatus.DEPARTED
                        ? MembershipState.DEPARTED
                        : MembershipState.ACTIVE;
        return leagueMembershipService
                .findMembers(source.getId(), role, state, new Scrollable(position, limit, sort), principal)
                .map(this::toMembershipDto);
    }

    @BatchMapping(typeName = "League", field = "organization")
    public Map<LeagueGraphQLDto, OrganizationGraphQLDto> leagueOrganization(List<LeagueGraphQLDto> sources) {
        Set<Long> orgIds = new HashSet<>();
        Map<Long, List<LeagueGraphQLDto>> sourcesByOrgId = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            orgIds.add(league.getOrganizationId());
            sourcesByOrgId
                    .computeIfAbsent(league.getOrganizationId(), _ -> new ArrayList<>())
                    .add(league);
        }
        Map<LeagueGraphQLDto, OrganizationGraphQLDto> result = new HashMap<>();
        for (Long orgId : orgIds) {
            organizationService.resolveByIdOrSlug(orgId.toString()).ifPresent(org -> {
                OrganizationGraphQLDto dto = conversionService.convert(org, OrganizationGraphQLDto.class);
                sourcesByOrgId.get(orgId).forEach(src -> result.put(src, dto));
            });
        }
        for (LeagueGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    @BatchMapping(typeName = "League", field = "chatRoom")
    public Map<LeagueGraphQLDto, ChatRoomGraphQLDto> leagueChatRoom(
            List<LeagueGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> chatRoomIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            if (league.getChatRoomId() != null) {
                chatRoomIds.add(league.getChatRoomId());
            }
        }
        Map<Long, ChatRoom> roomsById =
                chatRoomService.findRoomsWhereMember(chatRoomIds, principal != null ? principal.id() : null);
        Map<LeagueGraphQLDto, ChatRoomGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            ChatRoom chatRoom = league.getChatRoomId() != null ? roomsById.get(league.getChatRoomId()) : null;
            result.put(league, chatRoom != null ? conversionService.convert(chatRoom, ChatRoomGraphQLDto.class) : null);
        }
        return result;
    }

    @BatchMapping(typeName = "League", field = "viewerIsAdmin")
    public Map<LeagueGraphQLDto, Boolean> viewerIsAdmin(
            List<LeagueGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        Map<LeagueGraphQLDto, Boolean> result = new HashMap<>();
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            for (LeagueGraphQLDto league : sources) {
                result.put(league, false);
            }
            return result;
        }
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            leagueIds.add(league.getId());
        }
        Set<Long> administrable = leagueService.administrableLeagueIds(leagueIds, principal);
        for (LeagueGraphQLDto league : sources) {
            result.put(league, administrable.contains(league.getId()));
        }
        return result;
    }

    @BatchMapping(typeName = "League", field = "archivePreview")
    public Map<LeagueGraphQLDto, LeagueArchivePreviewGraphQLDto> archivePreview(
            List<LeagueGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            leagueIds.add(league.getId());
        }
        Map<Long, LeagueArchivePreview> previews = leagueService.archivePreviews(leagueIds, principal);
        // HashMap, not toMap: a league the viewer may not archive maps to null.
        Map<LeagueGraphQLDto, LeagueArchivePreviewGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            LeagueArchivePreview preview = previews.get(league.getId());
            result.put(
                    league,
                    preview == null
                            ? null
                            : new LeagueArchivePreviewGraphQLDto(
                                    preview.gamesToCancelCount(),
                                    preview.unconfirmedResultCount(),
                                    preview.unreportedPastGameCount(),
                                    preview.activeSeasonCount()));
        }
        return result;
    }

    @BatchMapping(typeName = "League", field = "viewerMembership")
    public Map<LeagueGraphQLDto, LeagueMembershipGraphQLDto> viewerMembership(
            List<LeagueGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        Map<LeagueGraphQLDto, LeagueMembershipGraphQLDto> result = new HashMap<>();
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            for (LeagueGraphQLDto league : sources) {
                result.put(league, null);
            }
            return result;
        }
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            leagueIds.add(league.getId());
        }
        Map<Long, LeagueMembership> byLeagueId =
                leagueMembershipService.findActiveForUserByLeagues(leagueIds, principal.id());
        for (LeagueGraphQLDto league : sources) {
            LeagueMembership membership = byLeagueId.get(league.getId());
            result.put(league, membership != null ? toMembershipDto(membership) : null);
        }
        return result;
    }

    @BatchMapping(typeName = "League", field = "createdBy")
    public Map<LeagueGraphQLDto, UserGraphQLDto> leagueCreatedBy(
            List<LeagueGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, LeagueGraphQLDto::getCreatedByUserId, principal, playgroundUserService, conversionService);
    }

    /** Null when the viewer cannot read the league — e.g. their own membership after leaving an UNLISTED league. */
    @BatchMapping(typeName = "LeagueMembership", field = "league")
    public Map<LeagueMembershipGraphQLDto, LeagueGraphQLDto> membershipLeague(
            List<LeagueMembershipGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        Map<Long, List<LeagueMembershipGraphQLDto>> sourcesByLeagueId = new HashMap<>();
        for (LeagueMembershipGraphQLDto membership : sources) {
            leagueIds.add(membership.getLeagueId());
            sourcesByLeagueId
                    .computeIfAbsent(membership.getLeagueId(), _ -> new ArrayList<>())
                    .add(membership);
        }
        Map<LeagueMembershipGraphQLDto, LeagueGraphQLDto> result = new HashMap<>();
        Set<Long> readable = leagueService.readableLeagueIds(leagueIds, principal);
        List<League> leagues = leagueService.findAllByIds(readable);
        for (League league : leagues) {
            LeagueGraphQLDto dto = toLeagueDto(league);
            List<LeagueMembershipGraphQLDto> matching = sourcesByLeagueId.get(league.getId());
            if (matching != null) {
                for (LeagueMembershipGraphQLDto src : matching) {
                    result.put(src, dto);
                }
            }
        }
        for (LeagueMembershipGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    @BatchMapping(typeName = "LeagueMembership", field = "user")
    public Map<LeagueMembershipGraphQLDto, UserGraphQLDto> membershipUser(
            List<LeagueMembershipGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, LeagueMembershipGraphQLDto::getUserId, principal, playgroundUserService, conversionService);
    }

    /** Null unless the viewer is a league admin ({@code list_departed}). */
    @BatchMapping(typeName = "LeagueMembership", field = "invitedBy")
    public Map<LeagueMembershipGraphQLDto, UserGraphQLDto> membershipInvitedBy(
            List<LeagueMembershipGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> visibleLeagueIds = departedVisibleLeagueIds(sources, principal);
        return BatchUserResolver.resolveBatch(
                sources,
                m -> visibleLeagueIds.contains(m.getLeagueId()) ? m.getInvitedByUserId() : null,
                principal,
                playgroundUserService,
                conversionService);
    }

    /** Null unless the viewer is a league admin ({@code list_departed}). */
    @BatchMapping(typeName = "LeagueMembership", field = "departedAt")
    public Map<LeagueMembershipGraphQLDto, Instant> membershipDepartedAt(
            List<LeagueMembershipGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return departedVisible(sources, principal, LeagueMembershipGraphQLDto::getDepartedAt);
    }

    /** Null unless the viewer is a league admin ({@code list_departed}). */
    @BatchMapping(typeName = "LeagueMembership", field = "departureReason")
    public Map<LeagueMembershipGraphQLDto, DepartureReason> membershipDepartureReason(
            List<LeagueMembershipGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return departedVisible(sources, principal, LeagueMembershipGraphQLDto::getDepartureReason);
    }

    private <V> Map<LeagueMembershipGraphQLDto, V> departedVisible(
            List<LeagueMembershipGraphQLDto> sources,
            PlaygroundPrincipal principal,
            Function<LeagueMembershipGraphQLDto, V> getter) {
        Set<Long> visibleLeagueIds = departedVisibleLeagueIds(sources, principal);
        Map<LeagueMembershipGraphQLDto, V> result = new HashMap<>();
        for (LeagueMembershipGraphQLDto membership : sources) {
            result.put(
                    membership, visibleLeagueIds.contains(membership.getLeagueId()) ? getter.apply(membership) : null);
        }
        return result;
    }

    @SchemaMapping(typeName = "Organization", field = "leagues")
    public Window<LeagueGraphQLDto> organizationLeagues(
            OrganizationGraphQLDto source,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        PlaygroundPrincipal effective = principal != null ? principal : SecurityUtil.getAnonymousUser();
        return leagueService
                .findByOrganization(source.getId(), effective, new Scrollable(position, limit, sort))
                .map(this::toLeagueDto);
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private LeagueGraphQLDto toLeagueDto(League league) {
        return conversionService.convert(league, LeagueGraphQLDto.class);
    }

    /** Stable (enum-declaration) ordering for the {@code [SportType!]!} fields on the new errors. */
    private static List<SportType> sortedSports(Set<SportType> sports) {
        return sports.stream().sorted().toList();
    }

    private Set<Long> departedVisibleLeagueIds(
            List<LeagueMembershipGraphQLDto> memberships, PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueMembershipGraphQLDto membership : memberships) {
            leagueIds.add(membership.getLeagueId());
        }
        return leagueMembershipService.departedVisibleLeagueIds(leagueIds, principal);
    }

    private LeagueMembershipGraphQLDto toMembershipDto(LeagueMembership membership) {
        return conversionService.convert(membership, LeagueMembershipGraphQLDto.class);
    }
}
