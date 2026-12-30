package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.AnswerGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AnswerGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameAnswersGraphQLDto;
import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.GameAnswerService;
import com.wilton.playground.core.service.dto.AnswerCount;
import com.wilton.playground.core.service.dto.AnswersOfGame;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameAnswerController {

    private final GameAnswerService gameAnswerService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final AthletesAsShown athletesAsShown;

    @Autowired
    GameAnswerController(
            GameAnswerService gameAnswerService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            AthletesAsShown athletesAsShown) {
        this.gameAnswerService = gameAnswerService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.athletesAsShown = athletesAsShown;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object answerGame(
            @Argument AnswerGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameAnswerService.answer(input.gameId(), input.answer(), input.sideId(), principal);
        return new AnswerGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @BatchMapping(typeName = "Game", field = "viewerAthlete")
    public Map<GameGraphQLDto, GameAthleteGraphQLDto> viewerAthlete(
            List<GameGraphQLDto> games,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<Long, List<GameAthlete>> own = new HashMap<>();
        gameAnswerService
                .ownPlacesByGameId(idsOf(games, GameGraphQLDto::getId), principal)
                .forEach((gameId, athlete) -> own.put(gameId, List.of(athlete)));
        Map<Long, List<GameAthleteGraphQLDto>> shown = athletesAsShown.toViewer(own, principal, blockedUserContext);
        Map<GameGraphQLDto, GameAthleteGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            List<GameAthleteGraphQLDto> athlete = shown.get(game.getId());
            result.put(game, athlete == null ? null : athlete.getFirst());
        }
        return result;
    }

    @BatchMapping(typeName = "Game", field = "answers")
    public Map<GameGraphQLDto, GameAnswersGraphQLDto> answers(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, AnswersOfGame> answers =
                gameAnswerService.answersByGameId(idsOf(games, GameGraphQLDto::getId), principal);
        Map<GameGraphQLDto, GameAnswersGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            AnswersOfGame ofGame = answers.get(game.getId());
            result.put(game, ofGame == null ? null : new GameAnswersGraphQLDto(ofGame));
        }
        return result;
    }

    @BatchMapping(typeName = "GameAnswers", field = "withoutSide")
    public Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> withoutSide(
            List<GameAnswersGraphQLDto> answers,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletes(answers, AnswersOfGame::withoutSide, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameAnswers", field = "waiting")
    public Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> waiting(
            List<GameAnswersGraphQLDto> answers,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletes(answers, AnswersOfGame::waiting, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameAnswers", field = "cannot")
    public Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> cannot(
            List<GameAnswersGraphQLDto> answers,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletes(answers, AnswersOfGame::cannot, principal, blockedUserContext);
    }

    private Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> athletes(
            List<GameAnswersGraphQLDto> answers,
            Function<AnswersOfGame, List<GameAthlete>> list,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        Map<Long, List<GameAthlete>> known = new HashMap<>();
        for (GameAnswersGraphQLDto each : answers) {
            List<GameAthlete> athletes = list.apply(each.answers());
            if (athletes != null) {
                known.put(each.answers().gameId(), athletes);
            }
        }
        Map<Long, List<GameAthleteGraphQLDto>> shown = athletesAsShown.toViewer(known, principal, blockedUserContext);
        Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> result = new HashMap<>();
        for (GameAnswersGraphQLDto each : answers) {
            result.put(each, shown.get(each.answers().gameId()));
        }
        return result;
    }

    @BatchMapping(typeName = "GameSide", field = "answers")
    public Map<GameSideGraphQLDto, AnswerCount> sideAnswers(
            List<GameSideGraphQLDto> sides, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, AnswersOfGame> answers =
                gameAnswerService.answersByGameId(idsOf(sides, GameSideGraphQLDto::gameId), principal);
        Map<GameSideGraphQLDto, AnswerCount> result = new HashMap<>();
        for (GameSideGraphQLDto side : sides) {
            AnswersOfGame ofGame = answers.get(side.gameId());
            result.put(side, ofGame == null ? null : ofGame.countOf(side.id()));
        }
        return result;
    }

    @BatchMapping(typeName = "GameAthlete", field = "answer")
    public Map<GameAthleteGraphQLDto, GameAnswer> answer(
            List<GameAthleteGraphQLDto> athletes, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> gameIds = athletes.stream()
                .filter(athlete -> athlete.givenAnswer() != null && !isViewer(athlete, principal))
                .map(GameAthleteGraphQLDto::gameId)
                .collect(Collectors.toSet());
        Set<Long> known =
                gameIds.isEmpty() ? Set.of() : gameAnswerService.findGamesWithKnownAnswers(gameIds, principal);
        Map<GameAthleteGraphQLDto, GameAnswer> result = new HashMap<>();
        for (GameAthleteGraphQLDto athlete : athletes) {
            boolean shown = isViewer(athlete, principal) || known.contains(athlete.gameId());
            result.put(athlete, shown ? athlete.givenAnswer() : null);
        }
        return result;
    }

    @BatchMapping(typeName = "GameAthlete", field = "waitingPosition")
    public Map<GameAthleteGraphQLDto, Integer> waitingPosition(List<GameAthleteGraphQLDto> athletes) {
        Set<Long> gameIds = athletes.stream()
                .filter(athlete -> athlete.givenAnswer() == GameAnswer.WAITING)
                .map(GameAthleteGraphQLDto::gameId)
                .collect(Collectors.toSet());
        Map<Long, Integer> positions = gameIds.isEmpty() ? Map.of() : gameAnswerService.waitingPositions(gameIds);
        Map<GameAthleteGraphQLDto, Integer> result = new HashMap<>();
        for (GameAthleteGraphQLDto athlete : athletes) {
            result.put(athlete, positions.get(athlete.id()));
        }
        return result;
    }

    private static boolean isViewer(GameAthleteGraphQLDto athlete, PlaygroundPrincipal principal) {
        return principal != null && principal.id().equals(athlete.userId());
    }

    private static <T> Set<Long> idsOf(Collection<T> things, Function<T, Long> id) {
        return things.stream().map(id).collect(Collectors.toSet());
    }
}
