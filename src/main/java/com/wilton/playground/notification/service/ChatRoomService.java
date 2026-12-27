package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import com.wilton.playground.notification.service.dto.ChatRoomCapabilities;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface ChatRoomService {
    ChatRoom getChatRoomStrict(Long id, PlaygroundPrincipal principal);

    /**
     * Batched membership lookup: the subset of {@code chatRoomIds} in which {@code userId} is a
     * member, keyed by room id. No permission check — membership is the gate. A {@code null} or
     * anonymous user, or empty ids, yields an empty map without querying.
     */
    Map<Long, ChatRoom> findRoomsWhereMember(Set<Long> chatRoomIds, Long userId);

    /**
     * Those of the rooms with a message the person has not read. A room they are not in is never among them, so
     * somebody removed a moment ago still gets an answer.
     */
    Set<Long> findUnreadRoomIds(Set<Long> chatRoomIds, Long userId);

    int countUnreadRooms(PlaygroundPrincipal principal);

    Map<Long, ChatRoomCapabilities> capabilitiesFor(Collection<Long> chatRoomIds, PlaygroundPrincipal principal);

    Window<ChatRoom> getChatRooms(Scrollable scrollable, PlaygroundPrincipal principal);

    DirectMessageChatRoom createDirectMessage(CreateDirectMessageRequest request, PlaygroundPrincipal principal);

    ChatRoom createGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal);

    Optional<ChatRoom> findCreatedGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal);

    /**
     * Provisions a LeagueChatRoom for a newly created League. Called from within
     * LeagueService.createLeague — authorization is enforced at the league layer, so no Cerbos check
     * here. The creator is added as ChatRoomRole.ADMIN (League-owned chats never assign OWNER).
     */
    LeagueChatRoom createLeagueChatRoom(Long leagueId, Long creatorUserId);

    /**
     * Provisions a CasualGroupChatRoom for a newly created Group. Called from within
     * GroupService.createGroup — authorization is enforced at the group layer, so no Cerbos check
     * here. The creator is added as ChatRoomRole.ADMIN (Group-owned chats never assign OWNER).
     */
    CasualGroupChatRoom createCasualGroupChatRoom(Long groupId, Long creatorUserId);

    /**
     * Mirrors a league / casual-group membership onto its backing chat room. Internal: called by the
     * league module's membership-sync listener after the aggregate has already authorized the change,
     * so no Cerbos check and no mutual-follow requirement here. Upsert semantics: creates the member
     * (with a MEMBER_JOINED system message and the usual chat events) when absent, updates the role
     * silently when it differs, and is a no-op when the row already matches. Only
     * {@link LeagueChatRoom} / {@link CasualGroupChatRoom} rooms may be synced.
     */
    ChatRoomMember syncMember(Long chatRoomId, Long userId, ChatRoomRole role);

    /**
     * Removes a league / casual-group member from its backing chat room. Internal counterpart of
     * {@link #syncMember}: no Cerbos, no caller-membership requirement, no-op when the user is not a
     * member. Emits a MEMBER_LEFT system message and the usual chat events when a row is removed.
     */
    void removeSyncedMember(Long chatRoomId, Long userId);

    /**
     * Marks a league / casual-group backing room read-only because its aggregate was archived.
     * Internal: called by the league module's archive listener, so no Cerbos check. Idempotent — a room
     * already read-only keeps its first {@code readOnlyAt}.
     */
    void markReadOnly(Long chatRoomId);

    Window<ChatRoomMember> getChatRoomMembers(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal);

    ChatRoomMember addChatRoomMember(Long chatRoomId, Long userId, PlaygroundPrincipal principal);

    /**
     * Adds all of them or nobody. Somebody who is in the room already is no reason to refuse.
     *
     * @return the members the people are now, also those who were before
     */
    List<ChatRoomMember> addChatRoomMembers(Long chatRoomId, Set<Long> userIds, PlaygroundPrincipal principal);

    void removeChatRoomMember(Long chatRoomId, Long userId, PlaygroundPrincipal principal);

    ChatRoom renameChatRoom(Long chatRoomId, String name, PlaygroundPrincipal principal);

    UpdateChatRoomMemberRoleResult updateChatRoomMemberRole(
            Long chatRoomId, Long userId, ChatRoomRole newRole, PlaygroundPrincipal principal);

    void leaveChatRoom(Long chatRoomId, PlaygroundPrincipal principal);

    /**
     * Moves the person's position forward to the message. No permission check: membership is the gate, and somebody who
     * is not in the room is refused as if the room or the message did not exist.
     */
    void readChatRoom(Long chatRoomId, Long messageId, PlaygroundPrincipal principal);
}
