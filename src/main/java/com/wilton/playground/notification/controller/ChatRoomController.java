package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.controller.dto.AddChatRoomMemberInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.AddChatRoomMemberResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.AddChatRoomMembersInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.AddChatRoomMembersResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomViewerCanGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateDirectMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateDirectMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateGroupChatInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateGroupChatResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeaveChatRoomInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeaveChatRoomResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadChatRoomInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadChatRoomResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.RemoveChatRoomMemberInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.RemoveChatRoomMemberResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.RenameChatRoomInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.RenameChatRoomResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatRoomMemberRoleInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatRoomMemberRoleResponseGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.ChatRoomCapabilities;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ChatRoomController {
    private static final String ROOM_REQUEST_INDEX = "chat_room_request_uidx";

    private final ChatRoomService chatRoomService;
    private final ConversionService conversionService;

    @Autowired
    ChatRoomController(ChatRoomService chatRoomService, ConversionService conversionService) {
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
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);

        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Sort sort = Sort.by("lastMessageDate").descending().and(Sort.by("id").descending());

        Window<ChatRoom> chatRooms = chatRoomService.getChatRooms(new Scrollable(position, limit, sort), principal);
        return chatRooms.map(chatRoom -> conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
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
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);

        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Sort sort = Sort.by("createdDate").ascending().and(Sort.by("id").ascending());

        Window<ChatRoomMember> chatRoomMembers =
                chatRoomService.getChatRoomMembers(roomId, new Scrollable(position, limit, sort), principal);
        return chatRoomMembers.map(
                chatRoomMember -> conversionService.convert(chatRoomMember, ChatRoomMemberGraphQLDto.class));
    }

    @BatchMapping(typeName = "ChatMessage", field = "chatRoom")
    public Map<ChatMessageGraphQLDto, ChatRoomGraphQLDto> chatRoom(
            List<ChatMessageGraphQLDto> chatMessages, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> roomIds = chatMessages.stream()
                .map(ChatMessageGraphQLDto::getChatRoomId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ChatRoom> roomsById = chatRoomService.findRoomsWhereMember(roomIds, principal.id());
        Map<ChatMessageGraphQLDto, ChatRoomGraphQLDto> response = new HashMap<>();
        for (ChatMessageGraphQLDto chatMessage : chatMessages) {
            ChatRoom chatRoom = roomsById.get(chatMessage.getChatRoomId());
            if (chatRoom != null) {
                response.put(chatMessage, conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
            }
        }
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createDirectMessage(
            @Argument CreateDirectMessageInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomService.createDirectMessage(
                conversionService.convert(input, CreateDirectMessageRequest.class), principal);
        return new CreateDirectMessageResponseGraphQLDto(conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGroupChat(
            @Argument @Valid CreateGroupChatInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateGroupChatRequest request = conversionService.convert(input, CreateGroupChatRequest.class);
        try {
            return response(chatRoomService.createGroupChat(request, principal));
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(ROOM_REQUEST_INDEX, e)) {
                throw e;
            }
            return chatRoomService
                    .findCreatedGroupChat(request, principal)
                    .map(this::response)
                    .orElseThrow(() -> e);
        }
    }

    private CreateGroupChatResponseGraphQLDto response(ChatRoom chatRoom) {
        return new CreateGroupChatResponseGraphQLDto(conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addChatRoomMembers(
            @Argument @Valid AddChatRoomMembersInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<ChatRoomMember> members =
                chatRoomService.addChatRoomMembers(input.chatRoomId(), input.userIds(), principal);
        return new AddChatRoomMembersResponseGraphQLDto(members.stream()
                .map(member -> conversionService.convert(member, ChatRoomMemberGraphQLDto.class))
                .toList());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addChatRoomMember(
            @Argument AddChatRoomMemberInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatRoomMember chatRoomMember =
                chatRoomService.addChatRoomMember(input.chatRoomId(), input.userId(), principal);
        return new AddChatRoomMemberResponseGraphQLDto(
                conversionService.convert(chatRoomMember, ChatRoomMemberGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeChatRoomMember(
            @Argument RemoveChatRoomMemberInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        chatRoomService.removeChatRoomMember(input.chatRoomId(), input.userId(), principal);
        return new RemoveChatRoomMemberResponseGraphQLDto(input.chatRoomId(), input.userId());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object renameChatRoom(
            @Argument @Valid RenameChatRoomInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomService.renameChatRoom(input.chatRoomId(), input.name(), principal);
        return new RenameChatRoomResponseGraphQLDto(conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object leaveChatRoom(
            @Argument LeaveChatRoomInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        chatRoomService.leaveChatRoom(input.chatRoomId(), principal);
        return new LeaveChatRoomResponseGraphQLDto(input.chatRoomId());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateChatRoomMemberRole(
            @Argument UpdateChatRoomMemberRoleInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UpdateChatRoomMemberRoleResult result =
                chatRoomService.updateChatRoomMemberRole(input.chatRoomId(), input.userId(), input.role(), principal);
        ChatRoomMemberGraphQLDto previousOwner = result.previousOwner() != null
                ? conversionService.convert(result.previousOwner(), ChatRoomMemberGraphQLDto.class)
                : null;
        return new UpdateChatRoomMemberRoleResponseGraphQLDto(
                conversionService.convert(result.member(), ChatRoomMemberGraphQLDto.class), previousOwner);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object readChatRoom(
            @Argument ReadChatRoomInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        chatRoomService.readChatRoom(input.chatRoomId(), input.messageId(), principal);
        return new ReadChatRoomResponseGraphQLDto(input.chatRoomId());
    }

    @BatchMapping(typeName = "ChatRoom", field = "isRead")
    public Map<ChatRoomGraphQLDto, Boolean> isRead(
            List<ChatRoomGraphQLDto> chatRooms, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> roomIds = chatRooms.stream().map(ChatRoomGraphQLDto::getId).collect(Collectors.toSet());
        Set<Long> unreadRoomIds = chatRoomService.findUnreadRoomIds(roomIds, principal.id());
        return chatRooms.stream()
                .collect(Collectors.toMap(Function.identity(), room -> !unreadRoomIds.contains(room.getId())));
    }

    @BatchMapping(typeName = "ChatRoom", field = "viewerCan")
    public Map<ChatRoomGraphQLDto, ChatRoomViewerCanGraphQLDto> viewerCan(
            List<ChatRoomGraphQLDto> chatRooms, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, ChatRoomCapabilities> capabilities = chatRoomService.capabilitiesFor(
                chatRooms.stream().map(ChatRoomGraphQLDto::getId).toList(), principal);
        Map<ChatRoomGraphQLDto, ChatRoomViewerCanGraphQLDto> result = new HashMap<>();
        for (ChatRoomGraphQLDto room : chatRooms) {
            ChatRoomCapabilities c = capabilities.getOrDefault(room.getId(), ChatRoomCapabilities.NONE);
            result.put(
                    room,
                    new ChatRoomViewerCanGraphQLDto(
                            c.sendMessage(),
                            c.addMember(),
                            c.removeMember(),
                            c.rename(),
                            c.leave(),
                            c.updateMemberRole()));
        }
        return result;
    }
}
