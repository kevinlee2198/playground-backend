package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.AddTeamPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ChangeTeamPlayerNumberResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.EndLeagueTeamCaptaincyResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamPlayerGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.MoveTeamPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveTeamPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SetLeagueTeamCaptainResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.TeamPlayerRefInputGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerAction;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerQuestion;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.AddTeamPlayerRequest;
import com.wilton.playground.league.competition.service.dto.NumberInLeague;
import com.wilton.playground.league.competition.service.dto.PersonOnSide;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.ShownPerson;
import graphql.schema.DataFetchingEnvironment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class LeagueTeamPlayerController {

    private static final String PLAYER_ACTIONS_LOADER = "leagueTeamPlayerActions";

    private final LeagueTeamPlayerService playerService;
    private final LeagueTeamService leagueTeamService;
    private final LeagueService leagueService;
    private final MembershipService membershipService;
    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;
    private final ConversionService conversionService;

    @Autowired
    LeagueTeamPlayerController(
            LeagueTeamPlayerService playerService,
            LeagueTeamService leagueTeamService,
            LeagueService leagueService,
            MembershipService membershipService,
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay,
            ConversionService conversionService,
            BatchLoaderRegistry batchLoaderRegistry) {
        this.playerService = playerService;
        this.leagueTeamService = leagueTeamService;
        this.leagueService = leagueService;
        this.membershipService = membershipService;
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
        this.conversionService = conversionService;
        batchLoaderRegistry
                .<LeagueTeamPlayerQuestion, Boolean>forName(PLAYER_ACTIONS_LOADER)
                .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                        () -> playerService.can(questions, SecurityUtil.principalIn(environment.getContext()))));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addTeamPlayer(
            @Argument Long teamId,
            @Argument TeamPlayerRefInputGraphQLDto player,
            @Argument String number,
            @Argument UUID requestId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        LeagueTeamPlayer added = playerService.addPlayer(
                new AddTeamPlayerRequest(teamId, player.memberId(), player.name(), number, requestId), principal);
        return new AddTeamPlayerResponseGraphQLDto(LeagueTeamPlayerGraphQLDto.of(added));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeTeamPlayer(
            @Argument Long teamPlayerId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        playerService.removePlayer(teamPlayerId, principal);
        return new RemoveTeamPlayerResponseGraphQLDto(teamPlayerId);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object moveTeamPlayer(
            @Argument Long teamPlayerId,
            @Argument Long teamId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        LeagueTeamPlayer moved = playerService.movePlayer(teamPlayerId, teamId, principal);
        return new MoveTeamPlayerResponseGraphQLDto(LeagueTeamPlayerGraphQLDto.of(moved));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object setLeagueTeamCaptain(
            @Argument Long teamPlayerId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new SetLeagueTeamCaptainResponseGraphQLDto(conversionService.convert(
                playerService.makeCaptain(teamPlayerId, principal), LeagueTeamGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endLeagueTeamCaptaincy(
            @Argument Long teamPlayerId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new EndLeagueTeamCaptaincyResponseGraphQLDto(conversionService.convert(
                playerService.endCaptaincy(teamPlayerId, principal), LeagueTeamGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object changeTeamPlayerNumber(
            @Argument Long teamPlayerId,
            @Argument String number,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new ChangeTeamPlayerNumberResponseGraphQLDto(
                LeagueTeamPlayerGraphQLDto.of(playerService.changeNumber(teamPlayerId, number, principal)));
    }

    @SchemaMapping(typeName = "LeagueTeamPlayer", field = "can")
    public CompletableFuture<Boolean> can(
            LeagueTeamPlayerGraphQLDto player,
            @Argument LeagueTeamPlayerAction action,
            DataFetchingEnvironment environment) {
        DataLoader<LeagueTeamPlayerQuestion, Boolean> loader = environment.getDataLoader(PLAYER_ACTIONS_LOADER);
        return loader.load(new LeagueTeamPlayerQuestion(player.id(), action));
    }

    @BatchMapping(typeName = "LeagueTeam", field = "players")
    public Map<LeagueTeamGraphQLDto, List<LeagueTeamPlayerGraphQLDto>> players(List<LeagueTeamGraphQLDto> teams) {
        Map<Long, List<LeagueTeamPlayer>> players = playerService.findPlayers(idsOf(teams));
        Map<LeagueTeamGraphQLDto, List<LeagueTeamPlayerGraphQLDto>> result = new HashMap<>();
        for (LeagueTeamGraphQLDto team : teams) {
            result.put(
                    team,
                    players.getOrDefault(team.getId(), List.of()).stream()
                            .map(LeagueTeamPlayerGraphQLDto::of)
                            .toList());
        }
        return result;
    }

    @BatchMapping(typeName = "LeagueTeam", field = "captain")
    public Map<LeagueTeamGraphQLDto, LeagueTeamPlayerGraphQLDto> captain(List<LeagueTeamGraphQLDto> teams) {
        Map<Long, LeagueTeamPlayer> captains = playerService.findCaptains(idsOf(teams));
        Map<LeagueTeamGraphQLDto, LeagueTeamPlayerGraphQLDto> result = new HashMap<>();
        for (LeagueTeamGraphQLDto team : teams) {
            LeagueTeamPlayer captain = captains.get(team.getId());
            result.put(team, captain == null ? null : LeagueTeamPlayerGraphQLDto.of(captain));
        }
        return result;
    }

    @BatchMapping(typeName = "LeagueTeamPlayer", field = "person")
    public Map<LeagueTeamPlayerGraphQLDto, PersonGraphQLDto> person(
            List<LeagueTeamPlayerGraphQLDto> players,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<Long, Long> leagueByTeam = leagueByTeam(players);
        Set<Long> readable = membershipService.findReadableLists(leagueByTeam.values(), principal);
        Set<Long> publicLeagues = publicOnes(leagueByTeam.values().stream()
                .filter(leagueId -> !readable.contains(leagueId))
                .collect(Collectors.toSet()));
        Map<LeagueTeamPlayerGraphQLDto, UserGraphQLDto> accounts = BatchUserResolver.resolveBatch(
                players, LeagueTeamPlayerGraphQLDto::userId, principal, playgroundUserService, conversionService);
        Map<LeagueTeamPlayerGraphQLDto, PersonGraphQLDto> result = new HashMap<>();
        for (LeagueTeamPlayerGraphQLDto player : players) {
            UserGraphQLDto account = accounts.get(player);
            PersonToShow person = toShow(player.typedName(), player.userId(), account);
            Long leagueId = leagueByTeam.get(player.teamId());
            ShownPerson shown = readable.contains(leagueId)
                    ? personDisplay.toFellowMember(person, blockedUserContext)
                    : personDisplay.toOutsider(person, publicLeagues.contains(leagueId), blockedUserContext);
            result.put(player, PersonGraphQLDto.of(shown, account));
        }
        return result;
    }

    @BatchMapping(typeName = "LeagueTeamPlayer", field = "number")
    public Map<LeagueTeamPlayerGraphQLDto, String> number(
            List<LeagueTeamPlayerGraphQLDto> players,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<Long, Long> leagueByTeam = leagueByTeam(players);
        Set<Long> readable = membershipService.findReadableLists(leagueByTeam.values(), principal);
        List<LeagueTeamPlayerGraphQLDto> toOutsiders = players.stream()
                .filter(player -> player.givenNumber() != null && !readable.contains(leagueByTeam.get(player.teamId())))
                .toList();
        Map<LeagueTeamPlayerGraphQLDto, PersonGraphQLDto> persons =
                toOutsiders.isEmpty() ? Map.of() : person(toOutsiders, principal, blockedUserContext);
        Map<LeagueTeamPlayerGraphQLDto, String> result = new HashMap<>();
        for (LeagueTeamPlayerGraphQLDto player : players) {
            PersonGraphQLDto toOutsider = persons.get(player);
            boolean shown = toOutsider == null || toOutsider.name() != null;
            result.put(player, shown ? player.givenNumber() : null);
        }
        return result;
    }

    @BatchMapping(typeName = "GameAthlete", field = "number")
    public Map<GameAthleteGraphQLDto, String> numberInGame(
            List<GameAthleteGraphQLDto> athletes,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<PersonOnSide, NumberInLeague> numbers = playerService.findNumbers(
                athletes.stream().map(LeagueTeamPlayerController::onSide).collect(Collectors.toSet()));
        Set<Long> readable = membershipService.findReadableLists(
                numbers.values().stream().map(NumberInLeague::leagueId).collect(Collectors.toSet()), principal);
        List<GameAthleteGraphQLDto> toOutsiders = athletes.stream()
                .filter(athlete -> {
                    NumberInLeague number = numbers.get(onSide(athlete));
                    return number != null && !readable.contains(number.leagueId());
                })
                .toList();
        Map<GameAthleteGraphQLDto, UserGraphQLDto> accounts = BatchUserResolver.resolveBatch(
                toOutsiders, GameAthleteGraphQLDto::accountId, principal, playgroundUserService, conversionService);
        Map<GameAthleteGraphQLDto, String> result = new HashMap<>();
        for (GameAthleteGraphQLDto athlete : athletes) {
            NumberInLeague number = numbers.get(onSide(athlete));
            PersonToShow person = toShow(athlete.typedName(), athlete.accountId(), accounts.get(athlete));
            boolean named = personDisplay.inGame(person, blockedUserContext).name() != null;
            boolean shown = number != null && (named || readable.contains(number.leagueId()));
            result.put(athlete, shown ? number.number() : null);
        }
        return result;
    }

    private static PersonOnSide onSide(GameAthleteGraphQLDto athlete) {
        return new PersonOnSide(athlete.givenAnswer().sideId(), athlete.accountId(), athlete.personId());
    }

    private static PersonToShow toShow(String typedName, Long accountId, UserGraphQLDto account) {
        return new PersonToShow(typedName, accountId, account == null ? null : account.getDisplayName());
    }

    @BatchMapping(typeName = "LeagueTeamPlayer", field = "member")
    public Map<LeagueTeamPlayerGraphQLDto, MemberGraphQLDto> member(
            List<LeagueTeamPlayerGraphQLDto> players, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, Long> leagueByTeam = leagueByTeam(players);
        List<Membership> members = membershipService.findActive(
                membershipService.findReadableLists(leagueByTeam.values(), principal),
                players.stream().map(LeagueTeamPlayerGraphQLDto::personId).collect(Collectors.toSet()));
        Map<PersonInLeague, MemberGraphQLDto> memberByPerson = new HashMap<>();
        for (Membership member : members) {
            memberByPerson.put(
                    PersonInLeague.of(member.getUserId(), member.getPerson().getId(), member.getCommunityId()),
                    MemberGraphQLDto.of(member));
        }
        Map<LeagueTeamPlayerGraphQLDto, MemberGraphQLDto> result = new HashMap<>();
        for (LeagueTeamPlayerGraphQLDto player : players) {
            result.put(
                    player,
                    memberByPerson.get(
                            PersonInLeague.of(player.userId(), player.personId(), leagueByTeam.get(player.teamId()))));
        }
        return result;
    }

    private Set<Long> publicOnes(Set<Long> leagueIds) {
        return leagueService.findAllByIds(leagueIds).stream()
                .filter(league -> league.getVisibility() == LeagueVisibility.PUBLIC)
                .map(League::getId)
                .collect(Collectors.toSet());
    }

    private Map<Long, Long> leagueByTeam(List<LeagueTeamPlayerGraphQLDto> players) {
        return leagueTeamService.findLeagueIdByTeamId(
                players.stream().map(LeagueTeamPlayerGraphQLDto::teamId).collect(Collectors.toSet()));
    }

    private static Set<Long> idsOf(List<LeagueTeamGraphQLDto> teams) {
        return teams.stream().map(LeagueTeamGraphQLDto::getId).collect(Collectors.toSet());
    }

    private record PersonInLeague(Long userId, Long typedNameId, Long leagueId) {

        private static PersonInLeague of(Long userId, Long personId, Long leagueId) {
            return new PersonInLeague(userId, userId == null ? personId : null, leagueId);
        }
    }
}
