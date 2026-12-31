package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.competition.controller.dto.CreateDivisionInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateDivisionResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DeleteDivisionResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DivisionGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RenameDivisionInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RenameDivisionResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.Division;
import com.wilton.playground.league.competition.service.DivisionAction;
import com.wilton.playground.league.competition.service.DivisionQuestion;
import com.wilton.playground.league.competition.service.DivisionService;
import com.wilton.playground.league.competition.service.dto.CreateDivisionRequest;
import graphql.schema.DataFetchingEnvironment;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class DivisionController {

    private static final String DIVISION_ACTIONS_LOADER = "divisionActions";

    private final DivisionService divisionService;

    @Autowired
    DivisionController(DivisionService divisionService, BatchLoaderRegistry batchLoaderRegistry) {
        this.divisionService = divisionService;
        batchLoaderRegistry
                .<DivisionQuestion, Boolean>forName(DIVISION_ACTIONS_LOADER)
                .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                        () -> divisionService.can(questions, SecurityUtil.principalIn(environment.getContext()))));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createDivision(
            @Argument @Valid CreateDivisionInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Division division = divisionService.createDivision(
                new CreateDivisionRequest(input.requestId(), input.seasonId(), input.name()), principal);
        return new CreateDivisionResponseGraphQLDto(DivisionGraphQLDto.of(division));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object renameDivision(
            @Argument RenameDivisionInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Division division = divisionService.renameDivision(input.divisionId(), input.name(), principal);
        return new RenameDivisionResponseGraphQLDto(DivisionGraphQLDto.of(division));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteDivision(@Argument Long divisionId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        divisionService.deleteDivision(divisionId, principal);
        return new DeleteDivisionResponseGraphQLDto(divisionId);
    }

    @SchemaMapping(typeName = "Division", field = "can")
    public CompletableFuture<Boolean> can(
            DivisionGraphQLDto division, @Argument DivisionAction action, DataFetchingEnvironment environment) {
        DataLoader<DivisionQuestion, Boolean> loader = environment.getDataLoader(DIVISION_ACTIONS_LOADER);
        return loader.load(new DivisionQuestion(division.id(), action));
    }

    @BatchMapping(typeName = "Season", field = "divisions")
    public Map<SeasonGraphQLDto, List<DivisionGraphQLDto>> seasonDivisions(List<SeasonGraphQLDto> seasons) {
        Map<Long, List<Division>> divisions = divisionService.findBySeasonIds(
                seasons.stream().map(SeasonGraphQLDto::getId).collect(Collectors.toSet()));
        Map<SeasonGraphQLDto, List<DivisionGraphQLDto>> result = new HashMap<>();
        for (SeasonGraphQLDto season : seasons) {
            result.put(
                    season,
                    divisions.getOrDefault(season.getId(), List.of()).stream()
                            .map(DivisionGraphQLDto::of)
                            .toList());
        }
        return result;
    }

    @BatchMapping(typeName = "LeagueTeam", field = "division")
    public Map<LeagueTeamGraphQLDto, DivisionGraphQLDto> teamDivision(List<LeagueTeamGraphQLDto> teams) {
        Set<Long> divisionIds = teams.stream()
                .map(LeagueTeamGraphQLDto::getDivisionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, DivisionGraphQLDto> divisions = divisionService.findAllByIds(divisionIds).stream()
                .collect(Collectors.toMap(Division::getId, DivisionGraphQLDto::of));
        Map<LeagueTeamGraphQLDto, DivisionGraphQLDto> result = new HashMap<>();
        for (LeagueTeamGraphQLDto team : teams) {
            result.put(team, divisions.get(team.getDivisionId()));
        }
        return result;
    }
}
