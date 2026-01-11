package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.AddChatRoomMemberInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.AddChatRoomMemberResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateChatRoomInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateChatRoomResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.RemoveChatRoomMemberInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.RemoveChatRoomMemberResponseGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateChatRoomRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatRoomController {
    private final ChatRoomService chatRoomService;
    private final ConversionService conversionService;

    @Autowired
    public ChatRoomController(ChatRoomService chatRoomService, ConversionService conversionService) {
        this.chatRoomService = chatRoomService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public ChatRoomGraphQLDto chatRoom(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return conversionService.convert(chatRoomService.getChatRoomStrict(id, principal), ChatRoomGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<ChatRoomGraphQLDto> chatRooms(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);

        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Sort sort = Sort.by("lastModifiedDate").ascending().and(Sort.by("id").ascending());

        Window<ChatRoom> chatRooms = chatRoomService.getChatRooms(new Scrollable(position, limit, sort), principal);
        return chatRooms.map(chatRoom -> conversionService.convert(chatRooms, ChatRoomGraphQLDto.class));
    }

    @SchemaMapping(typeName = "ChatRoom", field = "members")
    public Window<ChatRoomMemberGraphQLDto> members(
            ChatRoomGraphQLDto chatRoom,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return getChatRoomMembers(chatRoom.getId(), subrange, principal);
    }

    private Window<ChatRoomMemberGraphQLDto> getChatRoomMembers(
            Long roomId, ScrollSubrange subrange, PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);

        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Sort sort = Sort.by("createdDate").ascending().and(Sort.by("id").ascending());

        Window<ChatRoomMember> chatRoomMembers =
                chatRoomService.getChatRoomMembers(roomId, new Scrollable(position, limit, sort), principal);
        return chatRoomMembers.map(
                chatRoomMember -> conversionService.convert(chatRoomMember, ChatRoomMemberGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CreateChatRoomResponseGraphQLDto createChatRoom(
            @Argument CreateChatRoomInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomService.createChatRoom(
                conversionService.convert(input, CreateChatRoomRequest.class), principal);
        CreateChatRoomResponseGraphQLDto response = new CreateChatRoomResponseGraphQLDto();
        response.setChatRoom(conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public AddChatRoomMemberResponseGraphQLDto addChatRoomMember(
            @Argument AddChatRoomMemberInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatRoomMember chatRoomMember =
                chatRoomService.addChatRoomMember(input.chatRoomId(), input.userId(), principal);
        AddChatRoomMemberResponseGraphQLDto response = new AddChatRoomMemberResponseGraphQLDto();
        response.setMember(conversionService.convert(chatRoomMember, ChatRoomMemberGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public RemoveChatRoomMemberResponseGraphQLDto removeChatRoomMember(
            @Argument RemoveChatRoomMemberInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Optional<ChatRoomMember> chatRoomMember =
                chatRoomService.removeChatRoomMember(input.chatRoomId(), input.userId(), principal);
        RemoveChatRoomMemberResponseGraphQLDto response = new RemoveChatRoomMemberResponseGraphQLDto();
        response.setChatRoomId(input.chatRoomId());
        response.setUserId(input.userId());
        return response;
    }
}
