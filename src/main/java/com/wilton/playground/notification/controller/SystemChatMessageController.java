package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.MemberJoinedChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberLeftChatMessageGraphQLDto;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SystemChatMessageController {
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public SystemChatMessageController(
            PlaygroundUserService playgroundUserService, ConversionService conversionService) {
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "MemberJoinedChatMessage", field = "member")
    public Map<MemberJoinedChatMessageGraphQLDto, UserGraphQLDto> memberJoinedMember(
            List<MemberJoinedChatMessageGraphQLDto> messages, @ContextValue PlaygroundPrincipal principal) {
        Set<String> memberIds = messages.stream()
                .map(MemberJoinedChatMessageGraphQLDto::getMemberId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<String, List<MemberJoinedChatMessageGraphQLDto>> messagesByMemberId = new HashMap<>();
        for (MemberJoinedChatMessageGraphQLDto message : messages) {
            if (message.getMemberId() != null) {
                messagesByMemberId
                        .computeIfAbsent(message.getMemberId(), id -> new ArrayList<>())
                        .add(message);
            }
        }

        Map<MemberJoinedChatMessageGraphQLDto, UserGraphQLDto> response = new HashMap<>();

        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(memberIds, new Scrollable(position, limit, sort), principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<MemberJoinedChatMessageGraphQLDto> matchingMessages = messagesByMemberId.get(user.getId());
                if (matchingMessages != null) {
                    matchingMessages.forEach(message -> response.put(message, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "MemberLeftChatMessage", field = "member")
    public Map<MemberLeftChatMessageGraphQLDto, UserGraphQLDto> memberLeftMember(
            List<MemberLeftChatMessageGraphQLDto> messages, @ContextValue PlaygroundPrincipal principal) {
        Set<String> memberIds = messages.stream()
                .map(MemberLeftChatMessageGraphQLDto::getMemberId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<String, List<MemberLeftChatMessageGraphQLDto>> messagesByMemberId = new HashMap<>();
        for (MemberLeftChatMessageGraphQLDto message : messages) {
            if (message.getMemberId() != null) {
                messagesByMemberId
                        .computeIfAbsent(message.getMemberId(), id -> new ArrayList<>())
                        .add(message);
            }
        }

        Map<MemberLeftChatMessageGraphQLDto, UserGraphQLDto> response = new HashMap<>();

        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(memberIds, new Scrollable(position, limit, sort), principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<MemberLeftChatMessageGraphQLDto> matchingMessages = messagesByMemberId.get(user.getId());
                if (matchingMessages != null) {
                    matchingMessages.forEach(message -> response.put(message, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }
}
