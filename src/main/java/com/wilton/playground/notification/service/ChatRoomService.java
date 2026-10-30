package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import com.wilton.playground.notification.service.dto.ChatRoomCapabilities;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import java.util.Collection;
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
     * What {@code principal} may do in each of the given rooms, keyed by room id; every requested id is
     * present. One room load, one member load, one mutual-follow batch for DMs and one Cerbos batch for
     * all rooms. A {@code null} (anonymous) principal, a non-member, or an unknown id yields
     * {@link ChatRoomCapabilities#NONE}. Direct-message, league and casual-group rooms never grant
     * management flags.
     */
    Map<Long, ChatRoomCapabilities> capabilitiesFor(Collection<Long> chatRoomIds, PlaygroundPrincipal principal);

    Window<ChatRoom> getChatRooms(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<ChatRoom> getChatRooms(
            Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    DirectMessageChatRoom createDirectMessage(CreateDirectMessageRequest request, PlaygroundPrincipal principal);

    GroupChatRoom createGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal);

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
     *
     * <p>Runs a bulk update with {@code flushAutomatically} and {@code clearAutomatically}: the caller's
     * pending changes are flushed first, then <b>every entity loaded before the call is detached</b>.
     * Later changes to those entities are not persisted and their lazy associations can no longer be
     * loaded, so re-load them. Call it only from a transaction of its own (today the
     * {@code REQUIRES_NEW} listener transaction in {@code LeagueChatRoomSyncListener}).
     */
    void markReadOnly(Long chatRoomId);

    Window<ChatRoomMember> getChatRoomMembers(
            Set<Long> memberIds, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<ChatRoomMember> getChatRoomMembers(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal);

    ChatRoomMember addChatRoomMember(Long chatRoomId, Long userId, PlaygroundPrincipal principal);

    Optional<ChatRoomMember> removeChatRoomMember(Long chatRoomId, Long userId, PlaygroundPrincipal principal);

    Optional<DirectMessageChatRoom> getDirectMessageChatRoom(Long otherUserId, PlaygroundPrincipal principal);

    ChatRoom renameChatRoom(Long chatRoomId, String name, PlaygroundPrincipal principal);

    /**
     * Unified role update operation. Covers promote (MEMBER→ADMIN), demote (ADMIN→MEMBER), and
     * ownership transfer (X→OWNER, which also demotes the current Owner to MEMBER). Only the Owner
     * can change roles. Not applicable to direct message chat rooms.
     */
    UpdateChatRoomMemberRoleResult updateChatRoomMemberRole(
            Long chatRoomId, Long userId, ChatRoomRole newRole, PlaygroundPrincipal principal);

    void leaveChatRoom(Long chatRoomId, PlaygroundPrincipal principal);
}
