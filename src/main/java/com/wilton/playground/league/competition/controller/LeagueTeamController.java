package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.competition.controller.dto.ArchivedLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CopyTeamsResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.HardDeletedLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueTeamAction;
import com.wilton.playground.league.competition.service.LeagueTeamQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import graphql.schema.DataFetchingEnvironment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class LeagueTeamController {

    private static final String TEAM_ACTIONS_LOADER = "leagueTeamActions";

    private final LeagueTeamService leagueTeamService;
    private final SeasonRepository seasonRepository;
    private final ConversionService conversionService;

    @Autowired
    LeagueTeamController(
            LeagueTeamService leagueTeamService,
            SeasonRepository seasonRepository,
            ConversionService conversionService,
            BatchLoaderRegistry batchLoaderRegistry) {
        this.leagueTeamService = leagueTeamService;
        this.seasonRepository = seasonRepository;
        this.conversionService = conversionService;
        batchLoaderRegistry
                .<LeagueTeamQuestion, Boolean>forName(TEAM_ACTIONS_LOADER)
                .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                        () -> leagueTeamService.can(questions, SecurityUtil.principalIn(environment.getContext()))));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createLeagueTeam(
            @Argument CreateLeagueTeamInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        LeagueTeam team = leagueTeamService.createTeam(
                new CreateLeagueTeamRequest(
                        input.requestId(), input.seasonId(), input.name(), input.color(), input.divisionId()),
                principal);
        return new CreateLeagueTeamResponseGraphQLDto(toTeamDto(team));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLeagueTeam(
            @Argument UpdateLeagueTeamInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        LeagueTeam team = leagueTeamService.updateTeam(
                new UpdateLeagueTeamRequest(input.teamId(), input.name(), input.color(), input.divisionId()),
                principal);
        return new UpdateLeagueTeamResponseGraphQLDto(toTeamDto(team));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteLeagueTeam(@Argument Long teamId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return switch (leagueTeamService.deleteTeam(teamId, principal)) {
            case DeleteLeagueTeamResult.HardDeleted deleted ->
                new HardDeletedLeagueTeamResponseGraphQLDto(deleted.teamId());
            case DeleteLeagueTeamResult.Archived archived ->
                new ArchivedLeagueTeamResponseGraphQLDto(toTeamDto(archived.team()));
        };
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object copyTeams(
            @Argument Long fromSeasonId,
            @Argument Long toSeasonId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new CopyTeamsResponseGraphQLDto(leagueTeamService.copyTeams(fromSeasonId, toSeasonId, principal).stream()
                .map(this::toTeamDto)
                .toList());
    }

    @SchemaMapping(typeName = "LeagueTeam", field = "can")
    public CompletableFuture<Boolean> can(
            LeagueTeamGraphQLDto team, @Argument LeagueTeamAction action, DataFetchingEnvironment environment) {
        DataLoader<LeagueTeamQuestion, Boolean> loader = environment.getDataLoader(TEAM_ACTIONS_LOADER);
        return loader.load(new LeagueTeamQuestion(team.getId(), action));
    }

    @SchemaMapping(typeName = "Season", field = "teams")
    public Window<LeagueTeamGraphQLDto> seasonTeams(SeasonGraphQLDto source, ScrollSubrange subrange) {
        return teamsOf(source.getId(), subrange);
    }

    @SchemaMapping(typeName = "League", field = "teams")
    public Window<LeagueTeamGraphQLDto> leagueTeams(
            LeagueGraphQLDto source, @Argument Long seasonId, ScrollSubrange subrange) {
        Optional<Season> season = seasonRepository.findById(seasonId);
        if (season.isEmpty() || !season.get().getLeagueId().equals(source.getId())) {
            return Window.from(List.of(), ScrollPosition::offset, false);
        }
        return teamsOf(seasonId, subrange);
    }

    private Window<LeagueTeamGraphQLDto> teamsOf(Long seasonId, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        return leagueTeamService
                .findBySeason(seasonId, new Scrollable(position, limit, sort))
                .map(this::toTeamDto);
    }

    @SchemaMapping(typeName = "League", field = "team")
    public LeagueTeamGraphQLDto leagueTeam(LeagueGraphQLDto source, @Argument Long id) {
        return leagueTeamService
                .findInLeague(id, source.getId())
                .map(this::toTeamDto)
                .orElse(null);
    }

    @BatchMapping(typeName = "LeagueTeam", field = "season")
    public Map<LeagueTeamGraphQLDto, SeasonGraphQLDto> leagueTeamSeason(List<LeagueTeamGraphQLDto> sources) {
        Map<Long, List<LeagueTeamGraphQLDto>> sourcesBySeasonId = new HashMap<>();
        for (LeagueTeamGraphQLDto team : sources) {
            sourcesBySeasonId
                    .computeIfAbsent(team.getSeasonId(), _ -> new ArrayList<>())
                    .add(team);
        }
        Map<LeagueTeamGraphQLDto, SeasonGraphQLDto> result = new HashMap<>();
        for (Season season : seasonRepository.findAllById(sourcesBySeasonId.keySet())) {
            SeasonGraphQLDto dto = conversionService.convert(season, SeasonGraphQLDto.class);
            for (LeagueTeamGraphQLDto src : sourcesBySeasonId.get(season.getId())) {
                result.put(src, dto);
            }
        }
        for (LeagueTeamGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    private LeagueTeamGraphQLDto toTeamDto(LeagueTeam team) {
        return conversionService.convert(team, LeagueTeamGraphQLDto.class);
    }
}
