package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Window;

/**
 * Shared User batch-resolution helper for league-module controllers. Stateless — each league
 * controller injects {@code PlaygroundUserService} + {@code ConversionService} and hands them to
 * this static helper from its {@code @BatchMapping} methods.
 */
public final class BatchUserResolver {

    private BatchUserResolver() {}

    public static <S> Map<S, UserGraphQLDto> resolveBatch(
            List<S> sources,
            Function<S, Long> userIdExtractor,
            PlaygroundPrincipal principal,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        Map<S, UserGraphQLDto> result = new HashMap<>();
        Set<Long> userIds = new HashSet<>();
        Map<Long, List<S>> sourcesByUserId = new HashMap<>();
        for (S source : sources) {
            Long userId = userIdExtractor.apply(source);
            if (userId == null) {
                result.put(source, null);
                continue;
            }
            userIds.add(userId);
            sourcesByUserId.computeIfAbsent(userId, _ -> new ArrayList<>()).add(source);
        }
        if (userIds.isEmpty()) {
            return result;
        }

        Window<PlaygroundUser> window = playgroundUserService.getUsers(userIds, Scrollable.unbounded(), principal);
        for (PlaygroundUser user : window) {
            UserGraphQLDto dto = conversionService.convert(user, UserGraphQLDto.class);
            List<S> matching = sourcesByUserId.get(user.getId());
            if (matching != null) {
                for (S src : matching) {
                    result.put(src, dto);
                }
            }
        }
        for (S source : sources) {
            result.putIfAbsent(source, null);
        }
        return result;
    }
}
