package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.dto.GivenAnswer;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.stereotype.Component;

@Component
class AthletesAsShown {

    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;
    private final ConversionService conversionService;

    @Autowired
    AthletesAsShown(
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay,
            ConversionService conversionService) {
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
        this.conversionService = conversionService;
    }

    <K> Map<K, List<GameAthleteGraphQLDto>> toViewer(
            Map<K, List<GameAthlete>> athletesOfOneGame,
            PlaygroundPrincipal viewer,
            BlockedUserContext blockedUserContext) {
        List<Long> accountIds = athletesOfOneGame.values().stream()
                .flatMap(List::stream)
                .map(athlete -> athlete.getPerson().getUserId())
                .filter(Objects::nonNull)
                .toList();
        Map<Long, UserGraphQLDto> accountsById = accounts(accountIds, viewer, blockedUserContext);
        Map<K, List<GameAthleteGraphQLDto>> result = new HashMap<>();
        athletesOfOneGame.forEach(
                (key, athletes) -> result.put(key, asShown(athletes, accountsById, blockedUserContext)));
        return result;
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

    private List<GameAthleteGraphQLDto> asShown(
            List<GameAthlete> athletes, Map<Long, UserGraphQLDto> accountsById, BlockedUserContext blockedUserContext) {
        List<GameAthleteGraphQLDto> asShown = new ArrayList<>(athletes.size());
        personDisplay
                .inGame(athletes, athlete -> toShow(athlete.getPerson(), accountsById), blockedUserContext)
                .forEach((athlete, shown) -> asShown.add(new GameAthleteGraphQLDto(
                        athlete.getId(),
                        new PersonGraphQLDto(shown.name(), accountsById.get(shown.accountId())),
                        new GivenAnswer(
                                athlete.getId(),
                                athlete.getGame().getId(),
                                athlete.getPerson().getUserId(),
                                athlete.getAnswer()))));
        return asShown;
    }

    private static PersonToShow toShow(Person person, Map<Long, UserGraphQLDto> accountsById) {
        UserGraphQLDto account = accountsById.get(person.getUserId());
        return new PersonToShow(
                person.getName(), person.getUserId(), account == null ? null : account.getDisplayName());
    }
}
