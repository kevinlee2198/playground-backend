package com.wilton.playground.common.security;

import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

    /**
     * Enricher that sets the game_organizer_id attribute.
     * Use this on child resources (Livestream, TeamInstance, BasketballBoxScore, etc.)
     * to tell Cerbos who organized the parent game.
     *
     * @param gameOrganizerUserId the createdBy user ID of the Game entity
     */
    public static ResourceAttributeEnricher gameOrganizer(String gameOrganizerUserId) {
        return singleString("game_organizer_id", gameOrganizerUserId);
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
            attrs.put("game_organizer_id", PermissionAttribute.stringValue(gameOrganizerUserId));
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
        return singleList("team_member_ids", userIds);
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
