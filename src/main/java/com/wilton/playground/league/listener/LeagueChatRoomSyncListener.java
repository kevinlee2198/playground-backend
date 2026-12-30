package com.wilton.playground.league.listener;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.league.casual.event.GroupArchivedEvent;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.MembershipChanged;
import com.wilton.playground.notification.service.ChatRoomService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
class LeagueChatRoomSyncListener {
    private static final Logger log = LoggerFactory.getLogger(LeagueChatRoomSyncListener.class);

    private final ChatRoomService chatRoomService;

    @Autowired
    LeagueChatRoomSyncListener(ChatRoomService chatRoomService) {
        this.chatRoomService = chatRoomService;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void on(MembershipChanged event) {
        if (event.kind() == CommunityKind.ORGANIZATION) {
            return;
        }
        Long chatRoomId =
                chatRoomService.findCommunityRoomId(event.communityId()).orElse(null);
        if (chatRoomId == null) {
            log.warn("{} {} has no chat room; skipping membership sync", event.kind(), event.communityId());
            return;
        }
        if (event.ended()) {
            chatRoomService.removeSyncedMember(chatRoomId, event.userId());
        } else {
            chatRoomService.syncMember(chatRoomId, event.userId(), toChatRole(event.roleNow()));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void on(LeagueArchivedEvent event) {
        Long chatRoomId = chatRoomService.findCommunityRoomId(event.leagueId()).orElse(null);
        if (chatRoomId == null) {
            log.warn("League {} has no chat room; skipping read-only marking", event.leagueId());
            return;
        }
        chatRoomService.markReadOnly(chatRoomId);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void on(GroupArchivedEvent event) {
        Long chatRoomId = chatRoomService.findCommunityRoomId(event.groupId()).orElse(null);
        if (chatRoomId == null) {
            log.warn("Group {} has no chat room; skipping read-only marking", event.groupId());
            return;
        }
        chatRoomService.markReadOnly(chatRoomId);
    }

    private static ChatRoomRole toChatRole(MembershipRole role) {
        return switch (role) {
            case ADMIN -> ChatRoomRole.ADMIN;
            case SCOREKEEPER, MEMBER -> ChatRoomRole.MEMBER;
        };
    }
}
