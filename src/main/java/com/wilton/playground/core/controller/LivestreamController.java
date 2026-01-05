package com.wilton.playground.core.controller;

import com.wilton.playground.core.controller.dto.EndLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.EndLivestreamResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.LivestreamGraphQLDto;
import com.wilton.playground.core.controller.dto.StartLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartLivestreamResponseGraphQLDto;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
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
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LivestreamController {
    private final LivestreamService livestreamService;
    private final PlaygroundUserService userService;
    private final ConversionService conversionService;

    @Autowired
    public LivestreamController(
            LivestreamService livestreamService,
            PlaygroundUserService userService,
            ConversionService conversionService) {
        this.livestreamService = livestreamService;
        this.userService = userService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public StartLivestreamResponseGraphQLDto startLivestream(
            @Argument StartLivestreamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Livestream livestream = livestreamService.startLivestream(
                conversionService.convert(input, StartLivestreamRequest.class), playgroundPrincipal);
        StartLivestreamResponseGraphQLDto response = new StartLivestreamResponseGraphQLDto();
        response.setLivestream(conversionService.convert(livestream, LivestreamGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public EndLivestreamResponseGraphQLDto endLivestream(
            @Argument EndLivestreamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Livestream livestream = livestreamService.endLivestream(
                conversionService.convert(input, EndLivestreamRequest.class), playgroundPrincipal);
        EndLivestreamResponseGraphQLDto response = new EndLivestreamResponseGraphQLDto();
        response.setLivestream(conversionService.convert(livestream, LivestreamGraphQLDto.class));
        return response;
    }

    @BatchMapping(typeName = "Livestream")
    public Map<LivestreamGraphQLDto, UserGraphQLDto> user(
            List<LivestreamGraphQLDto> livestreams, @ContextValue PlaygroundPrincipal principal) {
        Set<String> userIds =
                livestreams.stream().map(LivestreamGraphQLDto::getUserId).collect(Collectors.toSet());
        List<PlaygroundUser> users = userService.getUsers(userIds);
        Map<String, PlaygroundUser> usersByUserId =
                users.stream().collect(Collectors.toMap(PlaygroundUser::getId, Function.identity()));

        // Map DTOs back to converted results
        return livestreams.stream()
                .collect(Collectors.toMap(
                        Function.identity(),
                        livestream -> conversionService.convert(
                                usersByUserId.get(livestream.getUserId()), UserGraphQLDto.class)));
    }
}
