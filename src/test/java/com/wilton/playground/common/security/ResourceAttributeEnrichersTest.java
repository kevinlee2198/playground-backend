package com.wilton.playground.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ResourceAttributeEnrichersTest {

    @Test
    void gameOwnership_returnsMapWithGameOwnerIdAndEditorIdsKeys() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameOwnership("owner-123", List.of("editor-1", "editor-2"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertNotNull(attrs.get("game_owner_id"));
        assertNotNull(attrs.get("game_editor_ids"));
    }

    @Test
    void gameOwnership_emptyEditorIds_stillReturnsEditorIdsKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameOwnership("owner-123", List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
    }

    @Test
    void gameOwnership_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameOwnership("owner-123", List.of("editor-1"));

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void participantGameContext_returnsOwnerEditorVisibilityAndInviteeKeys() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.participantGameContext(
                "owner-id", List.of("editor-1"), GameVisibility.PUBLIC, List.of("invitee-1"), List.of("invitee-2"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(5, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("game_pending_invitee_ids"));
        assertTrue(attrs.containsKey("game_accepted_invitee_ids"));
    }

    @Test
    void individualParticipantContext_returnsAllKeysWhenUserIdPresent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.individualParticipantContext(
                "owner-id", List.of(), GameVisibility.PROTECTED, "user-p", List.of(), List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(6, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("participant_user_id"));
        assertTrue(attrs.containsKey("game_pending_invitee_ids"));
        assertTrue(attrs.containsKey("game_accepted_invitee_ids"));
    }

    @Test
    void individualParticipantContext_omitsParticipantUserIdWhenNull() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.individualParticipantContext(
                "owner-id", List.of(), GameVisibility.PUBLIC, null, List.of(), List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(5, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("game_pending_invitee_ids"));
        assertTrue(attrs.containsKey("game_accepted_invitee_ids"));
    }

    @Test
    void teamInstanceContext_returnsAllKeysWhenMemberIdsPresent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.teamInstanceContext(
                "owner-id",
                List.of("editor-1"),
                GameVisibility.PUBLIC,
                List.of("user-a", "user-b"),
                List.of(),
                List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(6, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("team_member_ids"));
        assertTrue(attrs.containsKey("game_pending_invitee_ids"));
        assertTrue(attrs.containsKey("game_accepted_invitee_ids"));
    }

    @Test
    void teamInstanceContext_omitsTeamMemberIdsWhenNull() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.teamInstanceContext(
                "owner-id", List.of(), GameVisibility.PROTECTED, null, List.of(), List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(5, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("game_pending_invitee_ids"));
        assertTrue(attrs.containsKey("game_accepted_invitee_ids"));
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
    void gameContext_returnsOwnerEditorAndParticipantKeys() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameContext("owner-id", List.of("editor-1"), List.of("user-a", "user-b"));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(3, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_participant_ids"));
    }

    @Test
    void gameContext_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameContext("owner-id", List.of("editor-1"), List.of("user-a", "user-b"));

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
    void gameMemberList_ownerAndEditors_setsCorrectAttributes() {
        record TestMember(String userId, GameRole role) {}
        List<TestMember> members = List.of(
                new TestMember("owner-1", GameRole.OWNER),
                new TestMember("editor-1", GameRole.EDITOR),
                new TestMember("editor-2", GameRole.EDITOR));

        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameMemberList(members, TestMember::userId, TestMember::role);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertNotNull(attrs.get("game_owner_id"));
        assertNotNull(attrs.get("game_editor_ids"));
    }

    @Test
    void gameMemberList_ownerOnly_returnsEmptyEditorIds() {
        record TestMember(String userId, GameRole role) {}
        List<TestMember> members = List.of(new TestMember("owner-1", GameRole.OWNER));

        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameMemberList(members, TestMember::userId, TestMember::role);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
    }

    @Test
    void gameMemberList_enrichIsIdempotent() {
        record TestMember(String userId, GameRole role) {}
        List<TestMember> members = List.of(new TestMember("owner-1", GameRole.OWNER));

        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameMemberList(members, TestMember::userId, TestMember::role);

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void gameMemberList_noOwner_throwsIllegalStateException() {
        record TestMember(String userId, GameRole role) {}
        List<TestMember> members =
                List.of(new TestMember("editor-1", GameRole.EDITOR), new TestMember("editor-2", GameRole.EDITOR));

        assertThrows(
                IllegalStateException.class,
                () -> ResourceAttributeEnrichers.gameMemberList(members, TestMember::userId, TestMember::role));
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
