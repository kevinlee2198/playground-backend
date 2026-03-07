package com.wilton.playground.common.security;

import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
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

    private static ResourceAttributeEnricher singleString(String attributeName, String value) {
        return () -> Map.of(attributeName, PermissionAttribute.stringValue(value));
    }

    private static ResourceAttributeEnricher singleList(String attributeName, List<String> userIds) {
        PermissionAttribute converted = toUserIdList(userIds);
        return () -> Map.of(attributeName, converted);
    }

    private static PermissionAttribute toUserIdList(List<String> userIds) {
        return PermissionAttribute.listValue(
                userIds.stream().map(PermissionAttribute::stringValue).toList());
    }

    static final String PLAYER_USER_ID = "player_user_id";
    static final String GAME_ORGANIZER_ID = "game_organizer_id";
    static final String GAME_VISIBILITY = "game_visibility";
    static final String PARTICIPANT_USER_ID = "participant_user_id";
    static final String TEAM_MEMBER_IDS = "team_member_ids";

    /**
     * Enricher that sets the game_organizer_id attribute.
     * Use this on child resources (Livestream, TeamInstance, BasketballBoxScore, etc.)
     * to tell Cerbos who organized the parent game.
     *
     * @param gameOrganizerUserId the createdBy user ID of the Game entity
     */
    /**
     * Enricher that sets the player_user_id attribute.
     * Used for the player resource to tell Cerbos which user owns the player,
     * enabling blocking-condition evaluation on READ checks.
     *
     * @param playerUserId the PlaygroundUser ID that owns this player
     */
    public static ResourceAttributeEnricher playerUser(String playerUserId) {
        return singleString(PLAYER_USER_ID, playerUserId);
    }

    public static ResourceAttributeEnricher gameOrganizer(String gameOrganizerUserId) {
        return singleString(GAME_ORGANIZER_ID, gameOrganizerUserId);
    }

    /**
     * Enricher that sets game_organizer_id and game_visibility attributes.
     * Used for participant resources (IndividualParticipant, TeamInstance) where
     * authorization depends on who organized the game and its visibility setting.
     *
     * @param gameOrganizerUserId createdBy user ID of the Game entity
     * @param visibility          the game's visibility setting
     */
    public static ResourceAttributeEnricher participantGameContext(
            String gameOrganizerUserId, GameVisibility visibility) {
        return () -> Map.of(
                GAME_ORGANIZER_ID, PermissionAttribute.stringValue(gameOrganizerUserId),
                GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
    }

    /**
     * Enricher that sets game_organizer_id, game_visibility, and participant_user_id attributes.
     * Used for individual participant resources where authorization may depend on whether
     * the acting user is the participant themselves.
     *
     * @param gameOrganizerUserId  createdBy user ID of the Game entity
     * @param visibility           the game's visibility setting
     * @param participantUserId    the Keycloak subject ID of the participant's user, or null
     */
    public static ResourceAttributeEnricher individualParticipantContext(
            String gameOrganizerUserId, GameVisibility visibility, String participantUserId) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put(GAME_ORGANIZER_ID, PermissionAttribute.stringValue(gameOrganizerUserId));
            attrs.put(GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
            if (participantUserId != null) {
                attrs.put(PARTICIPANT_USER_ID, PermissionAttribute.stringValue(participantUserId));
            }
            return attrs;
        };
    }

    /**
     * Enricher that sets game_organizer_id, game_visibility, and team_member_ids attributes.
     * Used for team instance resources where authorization may depend on whether
     * the acting user is a member of the team.
     *
     * @param gameOrganizerUserId createdBy user ID of the Game entity
     * @param visibility          the game's visibility setting
     * @param memberUserIds       Keycloak subject IDs of all players on the team, or null
     */
    public static ResourceAttributeEnricher teamInstanceContext(
            String gameOrganizerUserId, GameVisibility visibility, List<String> memberUserIds) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put(GAME_ORGANIZER_ID, PermissionAttribute.stringValue(gameOrganizerUserId));
            attrs.put(GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
            if (memberUserIds != null) {
                attrs.put(TEAM_MEMBER_IDS, toUserIdList(memberUserIds));
            }
            return attrs;
        };
    }

    /**
     * Enricher that sets the game_participant_ids attribute.
     * userIds must be Keycloak subject strings (not Player.id longs).
     *
     * @param userIds user IDs of all participants in the game
     */
    public static ResourceAttributeEnricher gameParticipants(List<String> userIds) {
        return singleList("game_participant_ids", userIds);
    }

    /**
     * Enricher that sets both game_organizer_id and game_participant_ids together.
     * This is the most common enrichment needed for game-scoped resources.
     *
     * @param gameOrganizerUserId createdBy user ID of the Game entity
     * @param participantUserIds  user IDs of all participants in the game
     */
    public static ResourceAttributeEnricher gameContext(String gameOrganizerUserId, List<String> participantUserIds) {
        PermissionAttribute participantList = toUserIdList(participantUserIds);
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put(GAME_ORGANIZER_ID, PermissionAttribute.stringValue(gameOrganizerUserId));
            attrs.put("game_participant_ids", participantList);
            return attrs;
        };
    }

    /**
     * Enricher that sets the team_member_ids attribute.
     * userIds must be Keycloak subject strings.
     *
     * @param userIds user IDs of players on a specific TeamInstance
     */
    public static ResourceAttributeEnricher teamMembers(List<String> userIds) {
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
            List<String> ownerUserIds, List<String> adminUserIds, List<String> memberUserIds) {
        PermissionAttribute owners = toUserIdList(ownerUserIds);
        PermissionAttribute admins = toUserIdList(adminUserIds);
        PermissionAttribute members = toUserIdList(memberUserIds);
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("chat_room_owner_ids", owners);
            attrs.put("chat_room_admin_ids", admins);
            attrs.put("chat_room_member_ids", members);
            return attrs;
        };
    }

    /**
     * Classifies an already-loaded list of chat room members by role and delegates to
     * {@link #chatRoomMembership(List, List, List)}. Use this overload when you have already
     * fetched the member list from the repository, to avoid duplicating the classification logic.
     *
     * @param members the full list of {@link com.wilton.playground.common.notification.ChatRoomRole}-bearing
     *                members, each exposing a user ID string and a role
     * @param userIdExtractor   function that returns the user ID string from a member
     * @param roleExtractor     function that returns the {@link ChatRoomRole} from a member
     * @param <M>               the member type
     * @return a {@link ResourceAttributeEnricher} with the computed role-membership attributes
     */
    public static <M> ResourceAttributeEnricher chatRoomMemberList(
            List<M> members, Function<M, String> userIdExtractor, Function<M, ChatRoomRole> roleExtractor) {
        List<String> ownerIds = new ArrayList<>();
        List<String> adminIds = new ArrayList<>();
        List<String> allMemberIds = new ArrayList<>();
        for (M m : members) {
            String uid = userIdExtractor.apply(m);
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
     * Enricher that sets the subject_user_id attribute.
     * Used for resources that are owned by a specific user (e.g., Player profile).
     *
     * @param subjectUserId the Keycloak subject ID of the resource's primary user
     */
    public static ResourceAttributeEnricher subjectUser(String subjectUserId) {
        return singleString("subject_user_id", subjectUserId);
    }

    /**
     * Enricher that sets the message_author_id attribute.
     * Used for chat message resources to identify who authored the message.
     *
     * @param authorUserId the createdBy user ID of the chat message entity
     */
    public static ResourceAttributeEnricher messageAuthor(String authorUserId) {
        return singleString("message_author_id", authorUserId);
    }

    /**
     * Enricher that sets the livestream_creator_id attribute.
     * Used for livestream resources to identify who created the livestream.
     *
     * @param creatorUserId the createdBy user ID of the livestream entity
     */
    public static ResourceAttributeEnricher livestreamCreator(String creatorUserId) {
        return singleString("livestream_creator_id", creatorUserId);
    }
}
