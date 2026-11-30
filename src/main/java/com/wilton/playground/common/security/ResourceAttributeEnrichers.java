package com.wilton.playground.common.security;

import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameVisibility;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Factory methods for common ResourceAttributeEnricher implementations.
 *
 * Use these instead of writing inline lambda maps for standard attribute patterns.
 */
public final class ResourceAttributeEnrichers {

    private ResourceAttributeEnrichers() {}

    private static PermissionAttribute toUserIdAttribute(Long id) {
        return PermissionAttribute.stringValue(id.toString());
    }

    private static ResourceAttributeEnricher singleUserId(String attributeName, Long userId) {
        return () -> Map.of(attributeName, toUserIdAttribute(userId));
    }

    private static ResourceAttributeEnricher singleList(String attributeName, List<Long> userIds) {
        PermissionAttribute converted = toUserIdList(userIds);
        return () -> Map.of(attributeName, converted);
    }

    public static PermissionAttribute toUserIdList(List<Long> userIds) {
        return PermissionAttribute.listValue(userIds.stream()
                .map(ResourceAttributeEnrichers::toUserIdAttribute)
                .toList());
    }

    static final String GAME_OWNER_ID = "game_owner_id";
    static final String GAME_EDITOR_IDS = "game_editor_ids";
    static final String GAME_VISIBILITY = "game_visibility";
    static final String GAME_PARTICIPANT_IDS = "game_participant_ids";
    static final String GAME_PENDING_INVITEE_IDS = "game_pending_invitee_ids";
    static final String GAME_ACCEPTED_INVITEE_IDS = "game_accepted_invitee_ids";
    static final String PARTICIPANT_USER_ID = "participant_user_id";
    static final String TEAM_MEMBER_IDS = "team_member_ids";
    static final String GAME_STATUS = "game_status";
    static final String STAT_ENTRY_MODE = "stat_entry_mode";
    static final String TARGET_USER_ID = "target_user_id";
    static final String GAME_GROUP_ID = "game_group_id";

    /**
     * Decorates a game-scoped enricher with {@code game_group_id} — the casual group a game was
     * materialized for — which the {@code game_group_member} / {@code game_group_admin} derived
     * roles match against the principal's group ids. Omitted for non-group games, so those roles
     * never match them.
     *
     * @param base    the enricher supplying the remaining game attributes
     * @param groupId the game's {@code group_id}, or null
     */
    public static ResourceAttributeEnricher withGameGroup(ResourceAttributeEnricher base, Long groupId) {
        if (groupId == null) {
            return base;
        }
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>(base.enrich());
            attrs.put(GAME_GROUP_ID, PermissionAttribute.stringValue(groupId.toString()));
            return attrs;
        };
    }

    public static final String GAME_LEAGUE_ID = "game_league_id";

    /**
     * Decorates a game-scoped enricher with {@code game_league_id} — the league a scheduled game
     * belongs to — which the {@code game_league_admin} derived role matches against the principal's
     * league-admin ids. Omitted for non-league games, so that role never matches them. The id must
     * come from the loaded {@code Game} row, never from request input.
     *
     * @param base     the enricher supplying the remaining game attributes
     * @param leagueId the game's {@code league_id}, or null
     */
    public static ResourceAttributeEnricher withGameLeague(ResourceAttributeEnricher base, Long leagueId) {
        if (leagueId == null) {
            return base;
        }
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>(base.enrich());
            attrs.put(GAME_LEAGUE_ID, PermissionAttribute.stringValue(leagueId.toString()));
            return attrs;
        };
    }

    /**
     * Decorates a game-scoped enricher with both {@code game_group_id} and {@code game_league_id}.
     * Both ids must come from the loaded {@code Game} row, never from request input.
     *
     * @param base     the enricher supplying the remaining game attributes
     * @param groupId the game's {@code group_id}, or null
     * @param leagueId the game's {@code league_id}, or null
     */
    public static ResourceAttributeEnricher withGameScope(ResourceAttributeEnricher base, Long groupId, Long leagueId) {
        return withGameLeague(withGameGroup(base, groupId), leagueId);
    }

    /**
     * Enricher that sets game_owner_id, game_editor_ids, game_visibility, game_participant_ids,
     * game_pending_invitee_ids, and game_accepted_invitee_ids attributes. Used for game READ checks
     * where Cerbos needs to evaluate PRIVATE visibility conditions and invitee-based access.
     *
     * @param ownerUserId             user ID of the game owner
     * @param editorUserIds           user IDs of game editors
     * @param visibility              the game's visibility setting
     * @param participantUserIds      user IDs of all participants in the game
     * @param pendingInviteeUserIds   user IDs of users with PENDING invitations
     * @param acceptedInviteeUserIds  user IDs of users with ACCEPTED invitations
     */
    public static ResourceAttributeEnricher gameReadContext(
            Long ownerUserId,
            List<Long> editorUserIds,
            GameVisibility visibility,
            List<Long> participantUserIds,
            List<Long> pendingInviteeUserIds,
            List<Long> acceptedInviteeUserIds) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        PermissionAttribute participants = toUserIdList(participantUserIds);
        PermissionAttribute pendingInvitees = toUserIdList(pendingInviteeUserIds);
        PermissionAttribute acceptedInvitees = toUserIdList(acceptedInviteeUserIds);
        return () -> Map.of(
                GAME_OWNER_ID, toUserIdAttribute(ownerUserId),
                GAME_EDITOR_IDS, editors,
                GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()),
                GAME_PARTICIPANT_IDS, participants,
                GAME_PENDING_INVITEE_IDS, pendingInvitees,
                GAME_ACCEPTED_INVITEE_IDS, acceptedInvitees);
    }

    /**
     * Enricher that sets game_owner_id and game_editor_ids attributes.
     * Use on the game resource itself for authorization checks.
     *
     * @param ownerUserId  user ID of the game owner
     * @param editorUserIds user IDs of game editors
     */
    public static ResourceAttributeEnricher gameOwnership(Long ownerUserId, List<Long> editorUserIds) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        return () -> Map.of(GAME_OWNER_ID, toUserIdAttribute(ownerUserId), GAME_EDITOR_IDS, editors);
    }

    /**
     * Enricher that sets game_owner_id, game_editor_ids, game_visibility,
     * game_pending_invitee_ids, and game_accepted_invitee_ids attributes.
     * Used for participant resources (IndividualParticipant, TeamInstance) where
     * authorization depends on who owns the game, its visibility setting, and
     * whether the acting user has an invitation.
     *
     * @param ownerUserId            user ID of the game owner
     * @param editorUserIds          user IDs of game editors
     * @param visibility             the game's visibility setting
     * @param pendingInviteeUserIds  user IDs of users with PENDING invitations
     * @param acceptedInviteeUserIds user IDs of users with ACCEPTED invitations
     */
    public static ResourceAttributeEnricher participantGameContext(
            Long ownerUserId,
            List<Long> editorUserIds,
            GameVisibility visibility,
            List<Long> pendingInviteeUserIds,
            List<Long> acceptedInviteeUserIds) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        PermissionAttribute pendingInvitees = toUserIdList(pendingInviteeUserIds);
        PermissionAttribute acceptedInvitees = toUserIdList(acceptedInviteeUserIds);
        return () -> Map.of(
                GAME_OWNER_ID, toUserIdAttribute(ownerUserId),
                GAME_EDITOR_IDS, editors,
                GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()),
                GAME_PENDING_INVITEE_IDS, pendingInvitees,
                GAME_ACCEPTED_INVITEE_IDS, acceptedInvitees);
    }

    /**
     * Enricher that sets game_owner_id, game_editor_ids, game_visibility, participant_user_id,
     * game_pending_invitee_ids, game_accepted_invitee_ids, and game_status attributes.
     * Used for individual participant resources where authorization may depend on whether
     * the acting user is the participant themselves or an invitee.
     *
     * @param ownerUserId            user ID of the game owner
     * @param editorUserIds          user IDs of game editors
     * @param visibility             the game's visibility setting
     * @param participantUserId      the user ID of the participant's user, or null
     * @param pendingInviteeUserIds  user IDs of users with PENDING invitations
     * @param acceptedInviteeUserIds user IDs of users with ACCEPTED invitations
     * @param gameStatus             the game's status name (e.g. "SCHEDULED", "IN_PROGRESS", "FINALIZED")
     */
    public static ResourceAttributeEnricher individualParticipantContext(
            Long ownerUserId,
            List<Long> editorUserIds,
            GameVisibility visibility,
            Long participantUserId,
            List<Long> pendingInviteeUserIds,
            List<Long> acceptedInviteeUserIds,
            String gameStatus) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        PermissionAttribute pendingInvitees = toUserIdList(pendingInviteeUserIds);
        PermissionAttribute acceptedInvitees = toUserIdList(acceptedInviteeUserIds);
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put(GAME_OWNER_ID, toUserIdAttribute(ownerUserId));
            attrs.put(GAME_EDITOR_IDS, editors);
            attrs.put(GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
            if (participantUserId != null) {
                attrs.put(PARTICIPANT_USER_ID, toUserIdAttribute(participantUserId));
            }
            attrs.put(GAME_PENDING_INVITEE_IDS, pendingInvitees);
            attrs.put(GAME_ACCEPTED_INVITEE_IDS, acceptedInvitees);
            attrs.put(GAME_STATUS, PermissionAttribute.stringValue(gameStatus));
            return attrs;
        };
    }

    /**
     * Enricher that sets game_owner_id, game_editor_ids, game_visibility, team_member_ids,
     * game_pending_invitee_ids, game_accepted_invitee_ids, game_status, and target_user_id attributes.
     * Used for team instance resources where authorization may depend on whether
     * the acting user is a member of the team or an invitee, and on whether the account being
     * added or removed is the acting user.
     *
     * @param ownerUserId            user ID of the game owner
     * @param editorUserIds          user IDs of game editors
     * @param visibility             the game's visibility setting
     * @param memberUserIds          user IDs of all members on the team, or null
     * @param pendingInviteeUserIds  user IDs of users with PENDING invitations
     * @param acceptedInviteeUserIds user IDs of users with ACCEPTED invitations
     * @param gameStatus             the game's status name (e.g. "SCHEDULED", "IN_PROGRESS", "FINALIZED")
     * @param targetUserId           the account being added or removed, or null
     */
    public static ResourceAttributeEnricher teamInstanceContext(
            Long ownerUserId,
            List<Long> editorUserIds,
            GameVisibility visibility,
            List<Long> memberUserIds,
            List<Long> pendingInviteeUserIds,
            List<Long> acceptedInviteeUserIds,
            String gameStatus,
            Long targetUserId) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        PermissionAttribute pendingInvitees = toUserIdList(pendingInviteeUserIds);
        PermissionAttribute acceptedInvitees = toUserIdList(acceptedInviteeUserIds);
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put(GAME_OWNER_ID, toUserIdAttribute(ownerUserId));
            attrs.put(GAME_EDITOR_IDS, editors);
            attrs.put(GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
            if (memberUserIds != null) {
                attrs.put(TEAM_MEMBER_IDS, toUserIdList(memberUserIds));
            }
            attrs.put(GAME_PENDING_INVITEE_IDS, pendingInvitees);
            attrs.put(GAME_ACCEPTED_INVITEE_IDS, acceptedInvitees);
            attrs.put(GAME_STATUS, PermissionAttribute.stringValue(gameStatus));
            if (targetUserId != null) {
                attrs.put(TARGET_USER_ID, toUserIdAttribute(targetUserId));
            }
            return attrs;
        };
    }

    /**
     * Enricher that sets the game_participant_ids attribute.
     * userIds must be PlaygroundUser IDs (Long).
     *
     * @param userIds user IDs of all participants in the game
     */
    public static ResourceAttributeEnricher gameParticipants(List<Long> userIds) {
        return singleList("game_participant_ids", userIds);
    }

    /**
     * Enricher that sets game_owner_id, game_editor_ids, and game_participant_ids together.
     * This is the most common enrichment needed for game-scoped resources.
     *
     * @param ownerUserId        user ID of the game owner
     * @param editorUserIds      user IDs of game editors
     * @param participantUserIds user IDs of all participants in the game
     */
    public static ResourceAttributeEnricher gameContext(
            Long ownerUserId, List<Long> editorUserIds, List<Long> participantUserIds) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        PermissionAttribute participantList = toUserIdList(participantUserIds);
        return () -> Map.of(
                GAME_OWNER_ID, toUserIdAttribute(ownerUserId),
                GAME_EDITOR_IDS, editors,
                GAME_PARTICIPANT_IDS, participantList);
    }

    /**
     * Enricher that sets the team_member_ids attribute.
     * userIds must be PlaygroundUser IDs (Long).
     *
     * @param userIds user IDs of members on a specific TeamInstance
     */
    public static ResourceAttributeEnricher teamMembers(List<Long> userIds) {
        return singleList(TEAM_MEMBER_IDS, userIds);
    }

    /**
     * Enricher that sets chat room role membership attributes.
     *
     * @param ownerUserIds  user IDs of members with role OWNER
     * @param adminUserIds  user IDs of members with role ADMIN
     * @param memberUserIds user IDs of all members (any role, including OWNER and ADMIN)
     */
    public static ResourceAttributeEnricher chatRoomMembership(
            List<Long> ownerUserIds, List<Long> adminUserIds, List<Long> memberUserIds) {
        PermissionAttribute owners = toUserIdList(ownerUserIds);
        PermissionAttribute admins = toUserIdList(adminUserIds);
        PermissionAttribute members = toUserIdList(memberUserIds);
        return () -> Map.of(
                "chat_room_owner_ids", owners,
                "chat_room_admin_ids", admins,
                "chat_room_member_ids", members);
    }

    /**
     * Classifies an already-loaded list of chat room members by role and delegates to
     * {@link #chatRoomMembership(List, List, List)}. Use this overload when you have already
     * fetched the member list from the repository, to avoid duplicating the classification logic.
     *
     * @param members the full list of {@link com.wilton.playground.common.shared.ChatRoomRole}-bearing
     *                members, each exposing a user ID and a role
     * @param userIdExtractor   function that returns the user ID (Long) from a member
     * @param roleExtractor     function that returns the {@link ChatRoomRole} from a member
     * @param <M>               the member type
     * @return a {@link ResourceAttributeEnricher} with the computed role-membership attributes
     */
    public static <M> ResourceAttributeEnricher chatRoomMemberList(
            List<M> members, Function<M, Long> userIdExtractor, Function<M, ChatRoomRole> roleExtractor) {
        List<Long> ownerIds = new ArrayList<>();
        List<Long> adminIds = new ArrayList<>();
        List<Long> allMemberIds = new ArrayList<>();
        for (M m : members) {
            Long uid = userIdExtractor.apply(m);
            allMemberIds.add(uid);
            switch (roleExtractor.apply(m)) {
                case OWNER -> ownerIds.add(uid);
                case ADMIN -> adminIds.add(uid);
                case MEMBER -> {
                    // already in allMemberIds
                }
            }
        }
        return chatRoomMembership(ownerIds, adminIds, allMemberIds);
    }

    /**
     * Classifies a list of game members by role and delegates to
     * {@link #gameOwnership(Long, List)}.
     *
     * @param members          the full list of game members
     * @param userIdExtractor  function that returns the user ID from a member
     * @param roleExtractor    function that returns the GameRole from a member
     * @param <M>              the member type
     * @return a ResourceAttributeEnricher with game_owner_id and game_editor_ids
     */
    public static <M> ResourceAttributeEnricher gameMemberList(
            List<M> members, Function<M, Long> userIdExtractor, Function<M, GameRole> roleExtractor) {
        Long ownerId = null;
        List<Long> editorIds = new ArrayList<>();
        for (M m : members) {
            Long uid = userIdExtractor.apply(m);
            switch (roleExtractor.apply(m)) {
                case OWNER -> ownerId = uid;
                case EDITOR -> editorIds.add(uid);
            }
        }
        if (ownerId == null) {
            throw new IllegalStateException("gameMemberList: no OWNER found in member list");
        }
        return gameOwnership(ownerId, editorIds);
    }

    /**
     * Enricher that sets the subject_user_id attribute.
     * Used for resources that are owned by a specific user (e.g., user profile).
     *
     * @param subjectUserId the user ID of the resource's primary user
     */
    public static ResourceAttributeEnricher subjectUser(Long subjectUserId) {
        return singleUserId("subject_user_id", subjectUserId);
    }

    /**
     * Enricher that sets the message_author_id attribute.
     * Used for chat message resources to identify who authored the message.
     *
     * @param authorUserId the createdBy user ID of the chat message entity
     */
    public static ResourceAttributeEnricher messageAuthor(Long authorUserId) {
        return singleUserId("message_author_id", authorUserId);
    }

    /**
     * Enricher that sets game_media_creator_id, game_owner_id, game_editor_ids, and
     * game_participant_ids attributes. Used for game media resources where authorization
     * depends on who created the media and the game context.
     *
     * @param creatorUserId      the createdBy user ID of the game media entity
     * @param ownerUserId        user ID of the game owner
     * @param editorUserIds      user IDs of game editors
     * @param participantUserIds user IDs of all participants in the game
     */
    public static ResourceAttributeEnricher gameMediaContext(
            Long creatorUserId, Long ownerUserId, List<Long> editorUserIds, List<Long> participantUserIds) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        PermissionAttribute participants = toUserIdList(participantUserIds);
        return () -> Map.of(
                "game_media_creator_id",
                toUserIdAttribute(creatorUserId),
                GAME_OWNER_ID,
                toUserIdAttribute(ownerUserId),
                GAME_EDITOR_IDS,
                editors,
                GAME_PARTICIPANT_IDS,
                participants);
    }

    /**
     * Enricher for statistic resources (box scores, etc.) that sets all attributes needed
     * by Cerbos to evaluate create/update/delete policies: game ownership, participant list,
     * game status, stat-entry-mode, and target user identity.
     *
     * @param ownerUserId        user ID of the game owner
     * @param editorUserIds      user IDs of game editors
     * @param participantUserIds user IDs of all participants in the game
     * @param gameStatus         the game's status name (e.g. "SCHEDULED", "IN_PROGRESS", "FINALIZED")
     * @param statEntryMode      the game's stat entry mode name (e.g. "OPEN", "SELF_REPORT", "MANAGER_ONLY")
     * @param targetUserId       the user ID of the user whose stats are being acted on, or null if unknown
     */
    public static ResourceAttributeEnricher statisticContext(
            Long ownerUserId,
            List<Long> editorUserIds,
            List<Long> participantUserIds,
            String gameStatus,
            String statEntryMode,
            Long targetUserId) {
        PermissionAttribute editors = toUserIdList(editorUserIds);
        PermissionAttribute participants = toUserIdList(participantUserIds);
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put(GAME_OWNER_ID, toUserIdAttribute(ownerUserId));
            attrs.put(GAME_EDITOR_IDS, editors);
            attrs.put(GAME_PARTICIPANT_IDS, participants);
            attrs.put(GAME_STATUS, PermissionAttribute.stringValue(gameStatus));
            attrs.put(STAT_ENTRY_MODE, PermissionAttribute.stringValue(statEntryMode));
            if (targetUserId != null) {
                attrs.put(TARGET_USER_ID, toUserIdAttribute(targetUserId));
            }
            return attrs;
        };
    }
}
