package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.ShownPerson;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.stereotype.Component;

@Component
class AthletesAsShown {

    private final GameService gameService;
    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;
    private final ConversionService conversionService;

    @Autowired
    AthletesAsShown(
            GameService gameService,
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay,
            ConversionService conversionService) {
        this.gameService = gameService;
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
        this.conversionService = conversionService;
    }

    List<GameAthleteGraphQLDto> inOrder(List<GameAthlete> athletes, BlockedUserContext blockedUserContext) {
        List<GameAthleteGraphQLDto> asGiven =
                athletes.stream().map(GameAthleteGraphQLDto::of).toList();
        return personDisplay.inOrder(asGiven, athlete -> toShow(athlete, null), blockedUserContext);
    }

    Map<GameAthleteGraphQLDto, PersonGraphQLDto> persons(
            List<GameAthleteGraphQLDto> athletes, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext) {
        Set<Long> withoutNames = gameService.findGamesWithoutNamesAmong(
                athletes.stream().map(AthletesAsShown::gameIdOf).collect(Collectors.toSet()), viewer);
        List<Long> accountIds = athletes.stream()
                .filter(athlete -> !withoutNames.contains(gameIdOf(athlete)))
                .map(GameAthleteGraphQLDto::accountId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, UserGraphQLDto> accountsById = accounts(accountIds, viewer, blockedUserContext);
        Map<GameAthleteGraphQLDto, PersonGraphQLDto> persons = new HashMap<>();
        for (GameAthleteGraphQLDto athlete : athletes) {
            if (withoutNames.contains(gameIdOf(athlete))) {
                persons.put(athlete, new PersonGraphQLDto(null, null));
                continue;
            }
            UserGraphQLDto account = accountsById.get(athlete.accountId());
            ShownPerson shown = personDisplay.inGame(toShow(athlete, account), blockedUserContext);
            persons.put(athlete, PersonGraphQLDto.of(shown, account));
        }
        return persons;
    }

    Map<GameAthleteGraphQLDto, PersonGraphQLDto> invitersOfTheViewer(
            List<GameAthleteGraphQLDto> athletes, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext) {
        List<GameAthleteGraphQLDto> invited = athletes.stream()
                .filter(athlete -> viewer != null
                        && athlete.invitedById() != null
                        && viewer.id().equals(athlete.accountId()))
                .toList();
        return personsWithAccounts(invited, GameAthleteGraphQLDto::invitedById, viewer, blockedUserContext);
    }

    <S> Map<S, PersonGraphQLDto> personsWithAccounts(
            List<S> sources,
            Function<S, Long> accountId,
            PlaygroundPrincipal viewer,
            BlockedUserContext blockedUserContext) {
        Map<Long, UserGraphQLDto> accountsById =
                accounts(sources.stream().map(accountId).toList(), viewer, blockedUserContext);
        Map<S, PersonGraphQLDto> persons = new HashMap<>();
        for (S source : sources) {
            UserGraphQLDto account = accountsById.get(accountId.apply(source));
            ShownPerson shown =
                    personDisplay.inGame(toShow(null, accountId.apply(source), account), blockedUserContext);
            persons.put(source, PersonGraphQLDto.of(shown, account));
        }
        return persons;
    }

    Map<Long, UserGraphQLDto> accounts(
            Collection<Long> userIds, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext) {
        Set<Long> shown = PersonDisplay.shown(userIds, blockedUserContext);
        Map<Long, UserGraphQLDto> usersById = new HashMap<>();
        if (shown.isEmpty()) {
            return usersById;
        }
        for (PlaygroundUser user : playgroundUserService.getUsers(shown, Scrollable.ofSize(shown.size()), viewer)) {
            usersById.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
        }
        return usersById;
    }

    private static Long gameIdOf(GameAthleteGraphQLDto athlete) {
        return athlete.givenAnswer().gameId();
    }

    private static PersonToShow toShow(GameAthleteGraphQLDto athlete, UserGraphQLDto account) {
        return toShow(athlete.typedName(), athlete.accountId(), account);
    }

    private static PersonToShow toShow(String typedName, Long accountId, UserGraphQLDto account) {
        return new PersonToShow(typedName, accountId, account == null ? null : account.getDisplayName());
    }
}
