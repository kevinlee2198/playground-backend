package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserController {
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public UserController(PlaygroundUserService playgroundUserService, ConversionService conversionService) {
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "HasUser")
    public Map<HasUserGraphQLDto, UserGraphQLDto> user(
            List<HasUserGraphQLDto> hasUserSources, @ContextValue PlaygroundPrincipal principal) {
        Set<String> userIds =
                hasUserSources.stream().map(HasUserGraphQLDto::getUserId).collect(Collectors.toSet());
        List<PlaygroundUser> users = playgroundUserService.getUsers(userIds);
        Map<String, PlaygroundUser> usersByUserId =
                users.stream().collect(Collectors.toMap(PlaygroundUser::getId, Function.identity()));

        // Map DTOs back to converted results
        return hasUserSources.stream()
                .collect(Collectors.toMap(
                        Function.identity(),
                        source -> conversionService.convert(
                                usersByUserId.get(source.getUserId()), UserGraphQLDto.class)));
    }
}
