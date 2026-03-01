package com.wilton.playground.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class ResourceAttributeEnrichersTest {

    @Test
    void gameOrganizer_returnsMapWithGameOrganizerIdKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameOrganizer("user-123");

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(1, attrs.size());
        assertTrue(attrs.containsKey("game_organizer_id"));
        assertNotNull(attrs.get("game_organizer_id"));
    }

    @Test
    void gameOrganizer_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameOrganizer("user-123");

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void participantGameContext_returnsOrganizerAndVisibilityKeys() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.participantGameContext("user-org", GameVisibility.PUBLIC);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_organizer_id"));
        assertTrue(attrs.containsKey("game_visibility"));
    }

    @Test
    void individualParticipantContext_returnsAllThreeKeysWhenUserIdPresent() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.individualParticipantContext("user-org", GameVisibility.PRIVATE, "user-p");

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(3, attrs.size());
        assertTrue(attrs.containsKey("game_organizer_id"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("participant_user_id"));
    }

    @Test
    void individualParticipantContext_omitsParticipantUserIdWhenNull() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.individualParticipantContext("user-org", GameVisibility.PUBLIC, null);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_organizer_id"));
        assertTrue(attrs.containsKey("game_visibility"));
    }

    @Test
    void teamInstanceContext_returnsAllThreeKeysWhenMemberIdsPresent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.teamInstanceContext(
                "user-org", GameVisibility.PUBLIC, List.of("user-a", "user-b"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(3, attrs.size());
        assertTrue(attrs.containsKey("game_organizer_id"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("team_member_ids"));
    }

    @Test
    void teamInstanceContext_omitsTeamMemberIdsWhenNull() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.teamInstanceContext("user-org", GameVisibility.PRIVATE, null);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_organizer_id"));
        assertTrue(attrs.containsKey("game_visibility"));
    }

    @Test
    void gameParticipants_returnsMapWithGameParticipantIdsKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameParticipants(List.of("user-a", "user-b"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(1, attrs.size());
        assertTrue(attrs.containsKey("game_participant_ids"));
        assertNotNull(attrs.get("game_participant_ids"));
    }

    @Test
    void gameParticipants_emptyListProducesNonNullAttribute() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameParticipants(List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertTrue(attrs.containsKey("game_participant_ids"));
        assertNotNull(attrs.get("game_participant_ids"));
    }

    @Test
    void gameContext_returnsBothOrganizerAndParticipantKeys() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameContext("user-org", List.of("user-a", "user-b"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_organizer_id"));
        assertTrue(attrs.containsKey("game_participant_ids"));
    }

    @Test
    void gameContext_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameContext("user-org", List.of("user-a", "user-b"));

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void teamMembers_returnsMapWithTeamMemberIdsKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.teamMembers(List.of("user-x"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(1, attrs.size());
        assertTrue(attrs.containsKey("team_member_ids"));
        assertNotNull(attrs.get("team_member_ids"));
    }

    @Test
    void teamMembers_emptyListProducesNonNullAttribute() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.teamMembers(List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertTrue(attrs.containsKey("team_member_ids"));
        assertNotNull(attrs.get("team_member_ids"));
    }

    @Test
    void chatRoomMembership_returnsAllThreeChatRoomKeys() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.chatRoomMembership(
                List.of("owner"), List.of("admin"), List.of("owner", "admin", "member"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(3, attrs.size());
        assertTrue(attrs.containsKey("chat_room_owner_ids"));
        assertTrue(attrs.containsKey("chat_room_admin_ids"));
        assertTrue(attrs.containsKey("chat_room_member_ids"));
    }

    @Test
    void chatRoomMembership_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.chatRoomMembership(
                List.of("owner"), List.of("admin"), List.of("owner", "admin", "member"));

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void subjectUser_returnsMapWithSubjectUserIdKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.subjectUser("user-456");

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(1, attrs.size());
        assertTrue(attrs.containsKey("subject_user_id"));
        assertNotNull(attrs.get("subject_user_id"));
    }

    @Test
    void messageAuthor_returnsMapWithMessageAuthorIdKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.messageAuthor("user-789");

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(1, attrs.size());
        assertTrue(attrs.containsKey("message_author_id"));
        assertNotNull(attrs.get("message_author_id"));
    }

    @Test
    void messageAuthor_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.messageAuthor("user-789");

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void livestreamCreator_returnsMapWithLivestreamCreatorIdKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.livestreamCreator("user-abc");

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(1, attrs.size());
        assertTrue(attrs.containsKey("livestream_creator_id"));
        assertNotNull(attrs.get("livestream_creator_id"));
    }

    @Test
    void livestreamCreator_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.livestreamCreator("user-abc");

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }
}
