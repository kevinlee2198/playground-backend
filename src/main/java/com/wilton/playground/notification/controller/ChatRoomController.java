package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.UserBlockedError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.controller.dto.AddChatRoomMemberInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.AddChatRoomMemberResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateDirectMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateDirectMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateGroupChatInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateGroupChatResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeaveChatRoomInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeaveChatRoomResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.RemoveChatRoomMemberInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.RemoveChatRoomMemberResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.RenameChatRoomInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.RenameChatRoomResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatRoomMemberRoleInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatRoomMemberRoleResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.error.CannotRemoveOwnerError;
import com.wilton.playground.notification.controller.dto.error.ChatRoomNotFoundError;
import com.wilton.playground.notification.controller.dto.error.DirectMessageNotAllowedError;
import com.wilton.playground.notification.controller.dto.error.EmptyChatRoomError;
import com.wilton.playground.notification.controller.dto.error.InsufficientRoleError;
import com.wilton.playground.notification.controller.dto.error.InvalidRoleTransitionError;
import com.wilton.playground.notification.controller.dto.error.ManagedChatRoomError;
import com.wilton.playground.notification.controller.dto.error.OwnerCannotLeaveError;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.exception.DirectMessageNotAllowedException;
import com.wilton.playground.notification.exception.InvalidRoleTransitionException;
import com.wilton.playground.notification.exception.ManagedChatRoomException;
import com.wilton.playground.notification.exception.OwnerCannotLeaveException;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.user.controller.dto.error.MutualFollowRequiredError;
import com.wilton.playground.user.exception.MutualFollowRequiredException;
import com.wilton.playground.user.service.FollowService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatRoomController {
    private final ChatRoomService chatRoomService;
    private final ConversionService conversionService;
    private final FollowService followService;
    private final ChatRoomMemberRepository chatRoomMemberRepository;

    @Autowired
    public ChatRoomController(
            ChatRoomService chatRoomService,
            ConversionService conversionService,
            FollowService followService,
            ChatRoomMemberRepository chatRoomMemberRepository) {
        this.chatRoomService = chatRoomService;
        this.conversionService = conversionService;
        this.followService = followService;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public ChatRoomGraphQLDto chatRoom(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return conversionService.convert(chatRoomService.getChatRoomStrict(id, principal), ChatRoomGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public ChatRoomGraphQLDto directMessageChatRoom(
            @Argument Long userId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return chatRoomService
                .getDirectMessageChatRoom(userId, principal)
                .map(chatRoom -> conversionService.convert(chatRoom, ChatRoomGraphQLDto.class))
                .orElse(null);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<ChatRoomGraphQLDto> chatRooms(
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);

        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Sort sort = Sort.by("lastModifiedDate").descending().and(Sort.by("id").descending());

        Window<ChatRoom> chatRooms =
                chatRoomService.getChatRooms(new Scrollable(position, limit, sort), principal, blockedUserContext);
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

        Scrollable scrollable = Scrollable.unbounded();

        Map<ChatMessageGraphQLDto, ChatRoomGraphQLDto> response = new HashMap<>();
        Map<Long, List<ChatMessageGraphQLDto>> chatMessageByChatRoom = new HashMap<>();
        for (ChatMessageGraphQLDto chatMessageGraphQLDto : chatMessages) {
            chatMessageByChatRoom
                    .computeIfAbsent(chatMessageGraphQLDto.getChatRoomId(), _ -> new ArrayList<>())
                    .add(chatMessageGraphQLDto);
        }

        boolean hasNext;
        do {
            Window<ChatRoom> window = chatRoomService.getChatRooms(roomIds, scrollable, principal);

            for (ChatRoom chatRoom : window) {
                ChatRoomGraphQLDto chatRoomGraphQLDto = conversionService.convert(chatRoom, ChatRoomGraphQLDto.class);
                List<ChatMessageGraphQLDto> messages = chatMessageByChatRoom.get(chatRoom.getId());
                if (messages != null) {
                    messages.forEach(chatEvent -> response.put(chatEvent, chatRoomGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createDirectMessage(
            @Argument CreateDirectMessageInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatRoom chatRoom = chatRoomService.createDirectMessage(
                    conversionService.convert(input, CreateDirectMessageRequest.class), principal);
            return new CreateDirectMessageResponseGraphQLDto(
                    conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
        } catch (AccessDeniedException e) {
            return new UserBlockedError(e.getMessage());
        } catch (MutualFollowRequiredException e) {
            return new MutualFollowRequiredError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGroupChat(
            @Argument CreateGroupChatInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatRoom chatRoom = chatRoomService.createGroupChat(
                    conversionService.convert(input, CreateGroupChatRequest.class), principal);
            return new CreateGroupChatResponseGraphQLDto(conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
        } catch (IllegalArgumentException e) {
            return new EmptyChatRoomError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addChatRoomMember(
            @Argument AddChatRoomMemberInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatRoomMember chatRoomMember =
                    chatRoomService.addChatRoomMember(input.chatRoomId(), input.userId(), principal);
            return new AddChatRoomMemberResponseGraphQLDto(
                    conversionService.convert(chatRoomMember, ChatRoomMemberGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (DirectMessageNotAllowedException e) {
            return new DirectMessageNotAllowedError(e.getMessage());
        } catch (ManagedChatRoomException e) {
            return new ManagedChatRoomError(e.getMessage());
        } catch (MutualFollowRequiredException e) {
            return new MutualFollowRequiredError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeChatRoomMember(
            @Argument RemoveChatRoomMemberInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Optional<ChatRoomMember> chatRoomMember =
                    chatRoomService.removeChatRoomMember(input.chatRoomId(), input.userId(), principal);
            return new RemoveChatRoomMemberResponseGraphQLDto(input.chatRoomId(), input.userId());
        } catch (ResourceNotFoundException e) {
            if ("chat-room".equals(e.getResourceName())) {
                return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            if ("chat-room-member".equals(e.getResourceName())) {
                return new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            throw e;
        } catch (DirectMessageNotAllowedException e) {
            return new DirectMessageNotAllowedError(e.getMessage());
        } catch (ManagedChatRoomException e) {
            return new ManagedChatRoomError(e.getMessage());
        } catch (AccessDeniedException e) {
            return new InsufficientRoleError(e.getMessage());
        } catch (IllegalArgumentException e) {
            return new CannotRemoveOwnerError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object renameChatRoom(
            @Argument RenameChatRoomInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatRoom chatRoom = chatRoomService.renameChatRoom(input.chatRoomId(), input.name(), principal);
            return new RenameChatRoomResponseGraphQLDto(conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (DirectMessageNotAllowedException e) {
            return new DirectMessageNotAllowedError(e.getMessage());
        } catch (ManagedChatRoomException e) {
            return new ManagedChatRoomError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object leaveChatRoom(
            @Argument LeaveChatRoomInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            chatRoomService.leaveChatRoom(input.chatRoomId(), principal);
            return new LeaveChatRoomResponseGraphQLDto(input.chatRoomId());
        } catch (ResourceNotFoundException e) {
            if ("chat-room".equals(e.getResourceName())) {
                return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            if ("chat-room-member".equals(e.getResourceName())) {
                return new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            throw e;
        } catch (DirectMessageNotAllowedException e) {
            return new DirectMessageNotAllowedError(e.getMessage());
        } catch (ManagedChatRoomException e) {
            return new ManagedChatRoomError(e.getMessage());
        } catch (OwnerCannotLeaveException e) {
            return new OwnerCannotLeaveError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateChatRoomMemberRole(
            @Argument UpdateChatRoomMemberRoleInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UpdateChatRoomMemberRoleResult result = chatRoomService.updateChatRoomMemberRole(
                    input.chatRoomId(), input.userId(), input.role(), principal);
            ChatRoomMemberGraphQLDto previousOwner = result.previousOwner() != null
                    ? conversionService.convert(result.previousOwner(), ChatRoomMemberGraphQLDto.class)
                    : null;
            return new UpdateChatRoomMemberRoleResponseGraphQLDto(
                    conversionService.convert(result.member(), ChatRoomMemberGraphQLDto.class), previousOwner);
        } catch (ResourceNotFoundException e) {
            if ("chat-room".equals(e.getResourceName())) {
                return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            if ("chat-room-member".equals(e.getResourceName())) {
                return new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            throw e;
        } catch (DirectMessageNotAllowedException e) {
            return new DirectMessageNotAllowedError(e.getMessage());
        } catch (ManagedChatRoomException e) {
            return new ManagedChatRoomError(e.getMessage());
        } catch (InvalidRoleTransitionException e) {
            return new InvalidRoleTransitionError(e.getMessage(), e.getCurrentRole(), e.getRequestedRole());
        } catch (AccessDeniedException e) {
            return new InsufficientRoleError(e.getMessage());
        }
    }

    @BatchMapping(typeName = "DirectMessageChatRoom", field = "canMessage")
    public Map<DirectMessageChatRoomGraphQLDto, Boolean> canMessage(
            List<DirectMessageChatRoomGraphQLDto> chatRooms, @ContextValue PlaygroundPrincipal principal) {
        // Phase 1: Resolve the "other user" for each DM room
        Map<DirectMessageChatRoomGraphQLDto, Long> roomToOtherUser = new HashMap<>();
        Set<Long> roomIdsNeedingMembers = new HashSet<>();

        for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
            Set<Long> memberIds = room.getMemberUserIds();
            if (memberIds != null && !memberIds.isEmpty()) {
                Long otherUserId = memberIds.stream()
                        .filter(id -> !id.equals(principal.id()))
                        .findFirst()
                        .orElse(null);
                roomToOtherUser.put(room, otherUserId);
            } else {
                roomIdsNeedingMembers.add(room.getId());
            }
        }

        // Phase 2: Batch-load members for rooms that didn't have them populated
        if (!roomIdsNeedingMembers.isEmpty()) {
            Map<Long, List<ChatRoomMember>> membersByRoom =
                    chatRoomMemberRepository.findByChatRoomIdIn(roomIdsNeedingMembers).stream()
                            .collect(Collectors.groupingBy(m -> m.getChatRoom().getId()));
            for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
                if (roomIdsNeedingMembers.contains(room.getId())) {
                    Long otherUserId = membersByRoom.getOrDefault(room.getId(), List.of()).stream()
                            .map(m -> m.getUser().getId())
                            .filter(id -> !id.equals(principal.id()))
                            .findFirst()
                            .orElse(null);
                    roomToOtherUser.put(room, otherUserId);
                }
            }
        }

        // Phase 3: Batch-check mutual follow status
        Set<Long> otherUserIds =
                roomToOtherUser.values().stream().filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> viewerFollows = followService.filterFollowing(principal.id(), otherUserIds);
        Set<Long> followViewer = followService.filterFollowers(principal.id(), otherUserIds);

        Map<DirectMessageChatRoomGraphQLDto, Boolean> result = new HashMap<>();
        for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
            Long otherUserId = roomToOtherUser.get(room);
            boolean canMsg =
                    otherUserId != null && viewerFollows.contains(otherUserId) && followViewer.contains(otherUserId);
            result.put(room, canMsg);
        }
        return result;
    }
}
