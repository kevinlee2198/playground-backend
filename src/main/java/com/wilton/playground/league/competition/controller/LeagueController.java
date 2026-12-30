package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.util.Ids;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.competition.controller.dto.ArchiveLeagueResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueArchivePreviewGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueFilterInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueResponseGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.ArchivedLeague;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueArchivePreview;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LeagueController {

    private final LeagueService leagueService;
    private final OrganizationService organizationService;
    private final ChatRoomService chatRoomService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;
    private final GameMetadataResponseFactory gameMetadataResponseFactory;

    @Autowired
    LeagueController(
            LeagueService leagueService,
            OrganizationService organizationService,
            ChatRoomService chatRoomService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            GameMetadataResponseFactory gameMetadataResponseFactory) {
        this.leagueService = leagueService;
        this.organizationService = organizationService;
        this.chatRoomService = chatRoomService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.gameMetadataResponseFactory = gameMetadataResponseFactory;
    }

    @QueryMapping
    public LeagueGraphQLDto league(@Argument String idOrSlug, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return Ids.parse(idOrSlug)
                .flatMap(leagueId -> leagueService.findReadable(leagueId, principal))
                .map(this::toLeagueDto)
                .orElse(null);
    }

    @QueryMapping
    public Window<LeagueGraphQLDto> leagues(@Argument LeagueFilterInputGraphQLDto filter, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        String nameContains = filter == null ? null : filter.nameContains();
        SportType sportType = filter == null ? null : filter.sportType();
        Long organizationId = filter == null ? null : filter.organizationId();
        return leagueService
                .searchPublicLeagues(nameContains, sportType, organizationId, new Scrollable(position, limit, sort))
                .map(this::toLeagueDto);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<LeagueGraphQLDto> myLeagues(
            @Argument MembershipRole role,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        return leagueService
                .findMyLeagues(principal, role, new Scrollable(position, limit, sort))
                .map(this::toLeagueDto);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createLeague(
            @Argument @Valid CreateLeagueInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateLeagueRequest request = conversionService.convert(input, CreateLeagueRequest.class);
        League league;
        try {
            league = leagueService.createLeague(request, principal);
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(Communities.REQUEST_INDEX, e)) {
                throw e;
            }
            league = leagueService.findCreatedLeague(request, principal).orElseThrow(() -> e);
        }
        return new CreateLeagueResponseGraphQLDto(toLeagueDto(league));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLeague(
            @Argument UpdateLeagueInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        League league =
                leagueService.updateLeague(conversionService.convert(input, UpdateLeagueRequest.class), principal);
        return new UpdateLeagueResponseGraphQLDto(toLeagueDto(league));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object archiveLeague(@Argument Long leagueId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ArchivedLeague archived = leagueService.archiveLeague(leagueId, principal);
        return new ArchiveLeagueResponseGraphQLDto(toLeagueDto(archived.league()), archived.cancelledGameCount());
    }

    @SchemaMapping(typeName = "League", field = "gameDefaults")
    public Object gameDefaults(LeagueGraphQLDto source) {
        GameMetadataRequest defaults = source.getGameDefaults();
        return defaults == null ? null : gameMetadataResponseFactory.create(defaults);
    }

    @BatchMapping(typeName = "League", field = "organization")
    public Map<LeagueGraphQLDto, OrganizationGraphQLDto> leagueOrganization(List<LeagueGraphQLDto> sources) {
        Set<Long> organizationIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            if (league.getOrganizationId() != null) {
                organizationIds.add(league.getOrganizationId());
            }
        }
        Map<Long, OrganizationGraphQLDto> organizationsById = new HashMap<>();
        for (Organization organization : organizationService.findAllByIds(organizationIds)) {
            organizationsById.put(
                    organization.getId(), conversionService.convert(organization, OrganizationGraphQLDto.class));
        }
        Map<LeagueGraphQLDto, OrganizationGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            result.put(league, organizationsById.get(league.getOrganizationId()));
        }
        return result;
    }

    @BatchMapping(typeName = "League", field = "chatRoom")
    public Map<LeagueGraphQLDto, ChatRoomGraphQLDto> leagueChatRoom(
            List<LeagueGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            leagueIds.add(league.getId());
        }
        Map<Long, ChatRoom> roomsByLeagueId =
                chatRoomService.findCommunityRoomsWhereMember(leagueIds, SecurityUtil.signedInId(principal));
        Map<LeagueGraphQLDto, ChatRoomGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            ChatRoom chatRoom = roomsByLeagueId.get(league.getId());
            result.put(league, chatRoom != null ? conversionService.convert(chatRoom, ChatRoomGraphQLDto.class) : null);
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

    @BatchMapping(typeName = "League", field = "createdBy")
    public Map<LeagueGraphQLDto, UserGraphQLDto> leagueCreatedBy(
            List<LeagueGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, LeagueGraphQLDto::getCreatedByUserId, principal, playgroundUserService, conversionService);
    }

    @SchemaMapping(typeName = "Organization", field = "leagues")
    public Window<LeagueGraphQLDto> organizationLeagues(
            OrganizationGraphQLDto source,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        return leagueService
                .findByOrganization(source.getId(), principal, new Scrollable(position, limit, sort))
                .map(this::toLeagueDto);
    }

    private LeagueGraphQLDto toLeagueDto(League league) {
        return conversionService.convert(league, LeagueGraphQLDto.class);
    }
}
