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
import com.wilton.playground.core.service.dto.GivenAnswer;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        Game game = gameAnswerService.answer(input.gameId(), input.answer(), input.sideId(), input.token(), principal);
        return new AnswerGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @BatchMapping(typeName = "Game", field = "viewerAthlete")
    public Map<GameGraphQLDto, GameAthleteGraphQLDto> viewerAthlete(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, GameAthlete> own =
                gameAnswerService.ownPlacesByGameId(idsOf(games, GameGraphQLDto::getId), principal);
        Map<GameGraphQLDto, GameAthleteGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            GameAthlete athlete = own.get(game.getId());
            result.put(game, athlete == null ? null : GameAthleteGraphQLDto.of(athlete));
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
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletes(answers, AnswersOfGame::withoutSide, blockedUserContext);
    }

    @BatchMapping(typeName = "GameAnswers", field = "waiting")
    public Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> waiting(
            List<GameAnswersGraphQLDto> answers,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletes(answers, AnswersOfGame::waiting, blockedUserContext);
    }

    @BatchMapping(typeName = "GameAnswers", field = "cannot")
    public Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> cannot(
            List<GameAnswersGraphQLDto> answers,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletes(answers, AnswersOfGame::cannot, blockedUserContext);
    }

    @BatchMapping(typeName = "GameAnswers", field = "asked")
    public Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> asked(
            List<GameAnswersGraphQLDto> answers,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletes(answers, AnswersOfGame::asked, blockedUserContext);
    }

    private Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> athletes(
            List<GameAnswersGraphQLDto> answers,
            Function<AnswersOfGame, List<GameAthlete>> list,
            BlockedUserContext blockedUserContext) {
        Map<GameAnswersGraphQLDto, List<GameAthleteGraphQLDto>> known = new HashMap<>();
        for (GameAnswersGraphQLDto each : answers) {
            List<GameAthlete> athletes = list.apply(each.answers());
            if (athletes != null) {
                known.put(each, athletesAsShown.inOrder(athletes, blockedUserContext));
            }
        }
        return known;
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

    @BatchMapping(typeName = "GameSide", field = "cannot")
    public Map<GameSideGraphQLDto, List<GameAthleteGraphQLDto>> sideCannot(
            List<GameSideGraphQLDto> sides,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<Long, AnswersOfGame> answers =
                gameAnswerService.answersByGameId(idsOf(sides, GameSideGraphQLDto::gameId), principal);
        Map<GameSideGraphQLDto, List<GameAthleteGraphQLDto>> known = new HashMap<>();
        for (GameSideGraphQLDto side : sides) {
            AnswersOfGame ofGame = answers.get(side.gameId());
            List<GameAthlete> cannot = ofGame == null ? null : ofGame.cannotOn(side.id());
            if (cannot != null) {
                known.put(side, athletesAsShown.inOrder(cannot, blockedUserContext));
            }
        }
        return known;
    }

    @BatchMapping(typeName = "GameAthlete", field = "broughtByViewer")
    public Map<GameAthleteGraphQLDto, Boolean> broughtByViewer(
            List<GameAthleteGraphQLDto> athletes, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> hostIds = athletes.stream()
                .map(GameAthleteGraphQLDto::broughtById)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> own = gameAnswerService.findOwnPlacesAmong(hostIds, principal);
        Map<GameAthleteGraphQLDto, Boolean> result = new HashMap<>();
        for (GameAthleteGraphQLDto athlete : athletes) {
            result.put(athlete, athlete.broughtById() != null && own.contains(athlete.broughtById()));
        }
        return result;
    }

    @BatchMapping(typeName = "GameAthlete", field = "invitedBy")
    public Map<GameAthleteGraphQLDto, PersonGraphQLDto> invitedBy(
            List<GameAthleteGraphQLDto> athletes,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletesAsShown.invitersOfTheViewer(athletes, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameAthlete", field = "answer")
    public Map<GameAthleteGraphQLDto, GameAnswer> answer(
            List<GameAthleteGraphQLDto> athletes, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<GivenAnswer> known = gameAnswerService.findKnownAnswers(givenAnswers(athletes), principal);
        Map<GameAthleteGraphQLDto, GameAnswer> result = new HashMap<>();
        for (GameAthleteGraphQLDto athlete : athletes) {
            GivenAnswer given = athlete.givenAnswer();
            result.put(athlete, known.contains(given) ? given.answer() : null);
        }
        return result;
    }

    @BatchMapping(typeName = "GameAthlete", field = "waitingPosition")
    public Map<GameAthleteGraphQLDto, Integer> waitingPosition(
            List<GameAthleteGraphQLDto> athletes, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, Integer> positions = gameAnswerService.waitingPositions(givenAnswers(athletes), principal);
        Map<GameAthleteGraphQLDto, Integer> result = new HashMap<>();
        for (GameAthleteGraphQLDto athlete : athletes) {
            result.put(athlete, positions.get(athlete.id()));
        }
        return result;
    }

    private static List<GivenAnswer> givenAnswers(List<GameAthleteGraphQLDto> athletes) {
        return athletes.stream().map(GameAthleteGraphQLDto::givenAnswer).toList();
    }

    private static <T> Set<Long> idsOf(Collection<T> things, Function<T, Long> id) {
        return things.stream().map(id).collect(Collectors.toSet());
    }
}
