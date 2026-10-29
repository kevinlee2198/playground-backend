package com.wilton.playground.league.listener;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.event.GroupArchivedEvent;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.shared.api.GroupChatRoomLookup;
import com.wilton.playground.league.shared.api.LeagueChatRoomLookup;
import com.wilton.playground.notification.service.ChatRoomService;
import java.util.LinkedHashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Mirrors league / group membership onto the aggregate's chat room, and marks the room read-only
 * when the league or group is archived. The event only says which users were touched; each one's
 * chat row is set from their <em>current</em> membership (active → synced with the mapped role,
 * departed → removed), so async deliveries that land out of order still converge on the final
 * state. Role mapping: {@code ADMIN → ADMIN}, {@code MEMBER → MEMBER}; league-owned rooms never
 * use {@link ChatRoomRole#OWNER}.
 */
@Component
public class LeagueChatRoomSyncListener {
    private static final Logger log = LoggerFactory.getLogger(LeagueChatRoomSyncListener.class);

    private final LeagueChatRoomLookup leagueChatRoomLookup;
    private final GroupChatRoomLookup groupChatRoomLookup;
    private final LeagueMembershipRepository leagueMembershipRepository;
    private final GroupMembershipRepository groupMembershipRepository;
    private final ChatRoomService chatRoomService;

    @Autowired
    public LeagueChatRoomSyncListener(
            LeagueChatRoomLookup leagueChatRoomLookup,
            GroupChatRoomLookup groupChatRoomLookup,
            LeagueMembershipRepository leagueMembershipRepository,
            GroupMembershipRepository groupMembershipRepository,
            ChatRoomService chatRoomService) {
        this.leagueChatRoomLookup = leagueChatRoomLookup;
        this.groupChatRoomLookup = groupChatRoomLookup;
        this.leagueMembershipRepository = leagueMembershipRepository;
        this.groupMembershipRepository = groupMembershipRepository;
        this.chatRoomService = chatRoomService;
    }

    @ApplicationModuleListener
    public void on(LeagueMembershipChangedEvent event) {
        Long chatRoomId = leagueChatRoomLookup.getChatRoomId(event.leagueId());
        if (chatRoomId == null) {
            log.warn("League {} has no chat room; skipping membership sync", event.leagueId());
            return;
        }
        Set<Long> userIds = new LinkedHashSet<>();
        event.added().forEach(added -> userIds.add(added.userId()));
        userIds.addAll(event.removedUserIds());
        event.roleChanges().forEach(change -> userIds.add(change.userId()));

        for (Long userId : userIds) {
            leagueMembershipRepository
                    .findByLeagueIdAndUserIdAndDepartedAtIsNull(event.leagueId(), userId)
                    .ifPresentOrElse(
                            membership ->
                                    chatRoomService.syncMember(chatRoomId, userId, toChatRole(membership.getRole())),
                            () -> chatRoomService.removeSyncedMember(chatRoomId, userId));
        }
    }

    @ApplicationModuleListener
    public void on(GroupMembershipChangedEvent event) {
        Long chatRoomId = groupChatRoomLookup.getChatRoomId(event.groupId());
        if (chatRoomId == null) {
            log.warn("Group {} has no chat room; skipping membership sync", event.groupId());
            return;
        }
        Set<Long> userIds = new LinkedHashSet<>();
        event.added().forEach(added -> userIds.add(added.userId()));
        userIds.addAll(event.removedUserIds());
        event.roleChanges().forEach(change -> userIds.add(change.userId()));

        for (Long userId : userIds) {
            groupMembershipRepository
                    .findByGroupIdAndUserIdAndDepartedAtIsNull(event.groupId(), userId)
                    .ifPresentOrElse(
                            membership ->
                                    chatRoomService.syncMember(chatRoomId, userId, toChatRole(membership.getRole())),
                            () -> chatRoomService.removeSyncedMember(chatRoomId, userId));
        }
    }

    @ApplicationModuleListener
    public void on(LeagueArchivedEvent event) {
        Long chatRoomId = leagueChatRoomLookup.getChatRoomId(event.leagueId());
        if (chatRoomId == null) {
            log.warn("League {} has no chat room; skipping read-only marking", event.leagueId());
            return;
        }
        chatRoomService.markReadOnly(chatRoomId);
    }

    @ApplicationModuleListener
    public void on(GroupArchivedEvent event) {
        Long chatRoomId = groupChatRoomLookup.getChatRoomId(event.groupId());
        if (chatRoomId == null) {
            log.warn("Group {} has no chat room; skipping read-only marking", event.groupId());
            return;
        }
        chatRoomService.markReadOnly(chatRoomId);
    }

    private static ChatRoomRole toChatRole(LeagueRole role) {
        return switch (role) {
            case ADMIN -> ChatRoomRole.ADMIN;
            case MEMBER -> ChatRoomRole.MEMBER;
        };
    }

    private static ChatRoomRole toChatRole(GroupRole role) {
        return switch (role) {
            case ADMIN -> ChatRoomRole.ADMIN;
            case MEMBER -> ChatRoomRole.MEMBER;
        };
    }
}
