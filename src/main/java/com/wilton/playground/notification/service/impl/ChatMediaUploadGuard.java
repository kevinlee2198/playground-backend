package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Both Cerbos checks stay even though today's policies resolve them to the same derived role: they keep the
 * C2 order and survive a policy change. The DM mutual-follow gate stays in {@code sendChatMessage}.
 */
@Component
public class ChatMediaUploadGuard implements UploadTargetGuard {
    private static final Logger log = LoggerFactory.getLogger(ChatMediaUploadGuard.class);

    private static final String CHAT_ROOM_RESOURCE_NAME = "chat-room";
    private static final String CHAT_MESSAGE_RESOURCE_NAME = "chat-message";
    private static final String TARGET_READ_ONLY = "TARGET_READ_ONLY";

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final PermissionService permissionService;

    @Autowired
    public ChatMediaUploadGuard(
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            PermissionService permissionService) {
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.permissionService = permissionService;
    }

    @Override
    public Set<UploadPurpose> purposes() {
        return Set.of(UploadPurpose.CHAT_MEDIA);
    }

    @Override
    public UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal) {
        Optional<ChatRoom> found = chatRoomRepository.findById(targetId);
        if (found.isEmpty()) {
            return new UploadTargetDecision.NotFound();
        }
        ChatRoom chatRoom = found.get();
        ResourceAttributeEnricher membership = loadMembership(chatRoom.getId());

        if (!SecurityUtil.canUserPerformAction(
                permissionService,
                principal,
                CHAT_ROOM_RESOURCE_NAME,
                chatRoom,
                PlaygroundResourceAction.READ,
                membership)) {
            logDenied(principal, targetId, PlaygroundResourceAction.READ, "NOT_FOUND");
            return new UploadTargetDecision.NotFound();
        }
        if (!SecurityUtil.canUserPerformAction(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                chatRoom,
                PlaygroundResourceAction.SEND,
                membership)) {
            logDenied(principal, targetId, PlaygroundResourceAction.SEND, "DENIED");
            return new UploadTargetDecision.Denied();
        }
        if (chatRoom.getReadOnlyAt() != null) {
            return new UploadTargetDecision.Unavailable(TARGET_READ_ONLY);
        }
        return new UploadTargetDecision.Allowed();
    }

    /** Loaded up front so that both checks share one query. */
    private ResourceAttributeEnricher loadMembership(Long chatRoomId) {
        var s = Scrollable.unbounded();
        var members = chatRoomMemberRepository
                .findByChatRoom_Id(chatRoomId, s.position(), s.limit(), s.sort())
                .getContent();
        return ResourceAttributeEnrichers.chatRoomMemberList(
                members, m -> m.getUser().getId(), ChatRoomMember::getRole);
    }

    private static void logDenied(
            PlaygroundPrincipal principal, Long chatRoomId, PlaygroundResourceAction action, String outcome) {
        log.warn(
                "authz_denied principalId={} kind={} id={} action={} outcome={}",
                principal.id(),
                CHAT_ROOM_RESOURCE_NAME,
                chatRoomId,
                action,
                outcome);
    }
}
