package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.domain.UserChatMessage;
import com.wilton.playground.notification.exception.ChatRoomReadOnlyException;
import com.wilton.playground.notification.exception.MessageNotEditableException;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.MediaChatMessageRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.event.ChatMessageDeletedEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.exception.MutualFollowRequiredException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatMessageServiceImpl implements ChatMessageService {
    private static final Logger log = LoggerFactory.getLogger(ChatMessageServiceImpl.class);

    private final ChatMessageRepository chatMessageRepository;
    private final MediaChatMessageRepository mediaChatMessageRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final ChatEventPublisher chatEventPublisher;
    private final PermissionService permissionService;
    private final ResourceService resourceService;
    private final FollowService followService;

    private static final String CHAT_MESSAGE_RESOURCE_NAME = "chat-message";

    private static final Map<String, AttributeMapping<ChatMessage>> CHAT_MESSAGE_ATTR_MAP = Map.of(
            "request.resource.attr.chat_room_member_ids",
            new AttributeMapping.PredicateMapping<>((cb, root, operator, value) -> {
                Subquery<Long> subquery = cb.createQuery().subquery(Long.class);
                Root<ChatRoomMember> memberRoot = subquery.from(ChatRoomMember.class);
                subquery.select(cb.literal(1L));
                subquery.where(
                        cb.equal(
                                memberRoot.get("chatRoom").get("id"),
                                root.get("room").get("id")),
                        cb.equal(memberRoot.get("user").get("id"), value));
                return cb.exists(subquery);
            }));

    @Autowired
    public ChatMessageServiceImpl(
            ChatMessageRepository chatMessageRepository,
            MediaChatMessageRepository mediaChatMessageRepository,
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService,
            ResourceService resourceService,
            FollowService followService) {
        this.chatMessageRepository = chatMessageRepository;
        this.mediaChatMessageRepository = mediaChatMessageRepository;
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
        this.resourceService = resourceService;
        this.followService = followService;
    }

    private ResourceAttributeEnricher chatRoomEnricher(Long chatRoomId) {
        return () -> {
            var s = Scrollable.unbounded();
            var members = chatRoomMemberRepository
                    .findByChatRoom_Id(chatRoomId, s.position(), s.limit(), s.sort())
                    .getContent();
            return ResourceAttributeEnrichers.chatRoomMemberList(
                            members, m -> m.getUser().getId(), ChatRoomMember::getRole)
                    .enrich();
        };
    }

    private ResourceAttributeEnricher chatMessageEnricher(UserChatMessage message, Long chatRoomId) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.putAll(ResourceAttributeEnrichers.messageAuthor(message.getCreatedBy())
                    .enrich());
            attrs.putAll(chatRoomEnricher(chatRoomId).enrich());
            return attrs;
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatMessage> getMessages(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomRepository
                .findById(chatRoomId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", chatRoomId));

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                chatRoom,
                PlaygroundResourceAction.READ,
                chatRoomEnricher(chatRoom.getId()));

        return chatMessageRepository.findByRoom_Id(
                chatRoom.getId(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    public Window<ChatMessage> getChatMessages(
            Set<Long> ids,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, CHAT_MESSAGE_RESOURCE_NAME, "read");
        QueryPlanResult<ChatMessage> result = JpaQueryPlanAdapter.toSpecification(plan, CHAT_MESSAGE_ATTR_MAP);

        Specification<ChatMessage> baseSpec =
                (root, query, cb) -> root.get("id").in(ids);

        Specification<ChatMessage> finalSpec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> denied -> null;
                    case QueryPlanResult.AlwaysAllowed<?> allowed -> baseSpec;
                    case QueryPlanResult.Conditional<ChatMessage> c -> baseSpec.and(c.specification());
                };

        if (finalSpec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.keyset(), false);
        }

        return chatMessageRepository.findBy(
                finalSpec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> getDeletedMediaMessageIds(Set<Long> ids) {
        return mediaChatMessageRepository.findByIdInAndDeletedDateIsNotNull(ids).stream()
                .map(MediaChatMessage::getId)
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional
    public ChatMessage sendChatMessage(SendChatMessageRequest request, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomRepository
                .findById(request.getChatRoomId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", request.getChatRoomId()));

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                chatRoom,
                PlaygroundResourceAction.SEND,
                chatRoomEnricher(chatRoom.getId()));

        if (chatRoom.getReadOnlyAt() != null) {
            throw new ChatRoomReadOnlyException(chatRoom.getId());
        }

        if (chatRoom instanceof DirectMessageChatRoom) {
            var s = Scrollable.unbounded();
            Long otherUserId =
                    chatRoomMemberRepository
                            .findByChatRoom_Id(chatRoom.getId(), s.position(), s.limit(), s.sort())
                            .getContent()
                            .stream()
                            .map(m -> m.getUser().getId())
                            .filter(id -> !id.equals(principal.id()))
                            .findFirst()
                            .orElseThrow(() ->
                                    new ResourceNotFoundException("chat-room-member", "chatRoomId", chatRoom.getId()));
            if (!followService.areMutualFollows(principal.id(), otherUserId)) {
                throw new MutualFollowRequiredException("You can no longer send messages to this person");
            }
        }

        ResourceMetadata pendingResource = null;
        if (request instanceof SendMediaChatMessageRequest mediaRequest) {
            pendingResource = resourceService.lockPendingUpload(
                    mediaRequest.getResourceId(), UploadPurpose.CHAT_MEDIA, chatRoom.getId(), principal);
        }

        ChatMessage chatMessageToSave = convertSendMessageRequestToChatMessage(request, principal);
        ChatMessage savedMessage = chatMessageRepository.save(chatMessageToSave);

        if (pendingResource != null) {
            resourceService.verifyAndPromote(pendingResource, savedMessage.getId());
        }

        chatRoom.setLastModifiedDate(Instant.now());
        chatRoomRepository.save(chatRoom);

        ChatMessageSentEvent event = new ChatMessageSentEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(event);

        log.debug("Message sent in room {}", chatRoom.getId());
        return savedMessage;
    }

    @Override
    @Transactional
    public ChatMessage updateChatMessage(UpdateChatMessageRequest request, PlaygroundPrincipal principal) {
        ChatMessage chatMessage = chatMessageRepository
                .findWithLockById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-message", "id", request.getId()));

        if (!(chatMessage instanceof TextChatMessage textChatMessage)
                || !(request instanceof UpdateTextChatMessageRequest textRequest)) {
            throw new MessageNotEditableException("Only text messages can be updated");
        }

        ChatRoom chatRoom = chatMessage.getRoom();

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                textChatMessage,
                PlaygroundResourceAction.UPDATE,
                chatMessageEnricher(textChatMessage, chatRoom.getId()));

        if (textChatMessage.getDeletedDate() != null) {
            throw new MessageNotEditableException("Deleted messages cannot be updated");
        }

        TextChatMessage savedMessage = updateTextMessage(textChatMessage, textRequest);

        chatRoom.setLastModifiedDate(Instant.now());
        chatRoomRepository.save(chatRoom);

        ChatMessageUpdatedEvent event = new ChatMessageUpdatedEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(event);

        return savedMessage;
    }

    private TextChatMessage updateTextMessage(TextChatMessage message, UpdateTextChatMessageRequest request) {
        message.setContent(request.getMessage());
        return chatMessageRepository.save(message);
    }

    @Override
    @Transactional
    public Optional<ChatMessage> deleteMessage(Long id, PlaygroundPrincipal principal) {
        Optional<ChatMessage> chatMessageOptional = chatMessageRepository.findWithLockById(id);
        if (chatMessageOptional.isEmpty()) {
            return chatMessageOptional;
        }
        ChatMessage chatMessage = chatMessageOptional.get();

        if (!(chatMessage instanceof UserChatMessage userChatMessage)) {
            return Optional.empty();
        }

        ChatRoom chatRoom = chatMessage.getRoom();

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                userChatMessage,
                PlaygroundResourceAction.DELETE,
                chatMessageEnricher(userChatMessage, chatRoom.getId()));

        if (userChatMessage.getDeletedDate() != null) {
            return Optional.of(userChatMessage);
        }

        userChatMessage.setDeletedDate(Instant.now());
        if (userChatMessage instanceof TextChatMessage textChatMessage) {
            textChatMessage.setContent(null);
        } else if (userChatMessage instanceof MediaChatMessage mediaChatMessage) {
            mediaChatMessage.setCaption(null);
            resourceService
                    .getResourcesByOwner(UploadPurpose.CHAT_MEDIA, mediaChatMessage.getId(), Scrollable.unbounded())
                    .forEach(resource -> resourceService.deleteForOwningModule(resource.getId()));
        }

        ChatMessage savedMessage = chatMessageRepository.save(chatMessage);
        chatRoom.setLastModifiedDate(Instant.now());
        chatRoomRepository.save(chatRoom);

        ChatMessageDeletedEvent event = new ChatMessageDeletedEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(event);

        return Optional.of(savedMessage);
    }

    private ChatMessage convertSendMessageRequestToChatMessage(
            SendChatMessageRequest request, PlaygroundPrincipal principal) {
        if (request instanceof SendTextChatMessageRequest textRequest) {
            return convertToTextChatMessage(textRequest, principal);
        } else if (request instanceof SendMediaChatMessageRequest mediaRequest) {
            return convertToMediaChatMessage(mediaRequest, principal);
        }
        return null;
    }

    private TextChatMessage convertToTextChatMessage(
            SendTextChatMessageRequest request, PlaygroundPrincipal principal) {
        TextChatMessage message = new TextChatMessage();
        addCommonAttributes(request, message, principal);
        message.setContent(request.getMessage());
        return message;
    }

    private MediaChatMessage convertToMediaChatMessage(
            SendMediaChatMessageRequest request, PlaygroundPrincipal principal) {
        MediaChatMessage message = new MediaChatMessage();
        addCommonAttributes(request, message, principal);
        message.setCaption(request.getCaption());
        return message;
    }

    private void addCommonAttributes(
            SendChatMessageRequest request, UserChatMessage chatMessage, PlaygroundPrincipal principal) {
        chatMessage.setRoom(chatRoomRepository.getReferenceById(request.getChatRoomId()));
        chatMessage.setSender(playgroundUserRepository.getReferenceById(principal.id()));
        if (request.getReplyToId() != null) {
            chatMessage.setReplyTo(chatMessageRepository.getReferenceById(request.getReplyToId()));
        }
    }
}
