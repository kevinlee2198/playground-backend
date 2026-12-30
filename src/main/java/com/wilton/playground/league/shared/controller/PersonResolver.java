package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.ShownPerson;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.stereotype.Component;

@Component
class PersonResolver {

    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;
    private final ConversionService conversionService;

    @Autowired
    PersonResolver(
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay,
            ConversionService conversionService) {
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
        this.conversionService = conversionService;
    }

    <S> Map<S, PersonGraphQLDto> accounts(
            List<S> sources,
            Function<S, Long> userId,
            PlaygroundPrincipal principal,
            BlockedUserContext viewersBlocks) {
        return fellowMembers(sources, userId, _ -> null, principal, viewersBlocks);
    }

    <S> Map<S, PersonGraphQLDto> fellowMembers(
            List<S> sources,
            Function<S, Long> userId,
            Function<S, String> typedName,
            PlaygroundPrincipal principal,
            BlockedUserContext viewersBlocks) {
        Map<S, UserGraphQLDto> accounts =
                BatchUserResolver.resolveBatch(sources, userId, principal, playgroundUserService, conversionService);
        Map<S, PersonGraphQLDto> result = new HashMap<>();
        for (S source : sources) {
            UserGraphQLDto account = accounts.get(source);
            ShownPerson shown = personDisplay.toFellowMember(
                    new PersonToShow(
                            typedName.apply(source),
                            userId.apply(source),
                            account == null ? null : account.getDisplayName()),
                    viewersBlocks);
            result.put(source, PersonGraphQLDto.of(shown, account));
        }
        return result;
    }
}
