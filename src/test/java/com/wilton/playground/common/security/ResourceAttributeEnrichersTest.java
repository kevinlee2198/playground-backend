package com.wilton.playground.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameVisibility;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ResourceAttributeEnrichersTest {

    @Test
    void gameOwnership_returnsMapWithGameOwnerIdAndEditorIdsKeys() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameOwnership(1L, List.of(2L, 3L));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertNotNull(attrs.get("game_owner_id"));
        assertNotNull(attrs.get("game_editor_ids"));
    }

    @Test
    void gameOwnership_emptyEditorIds_stillReturnsEditorIdsKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameOwnership(1L, List.of());

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
    }

    @Test
    void gameReadContext_carriesOriginAndLinkAccess() {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.gameReadContext(
                        1L, List.of(), GameVisibility.PUBLIC, List.of(), List.of(), List.of(), "LOGGED", true)
                .enrich();

        assertEquals(
                "LOGGED", attrs.get("game_origin").getAttributeValue().toValue().getStringValue());
        assertTrue(attrs.get("link_access").getAttributeValue().toValue().getBoolValue());
    }

    @Test
    void gameReadContext_withoutTheLink_sendsLinkAccessFalse() {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.gameReadContext(
                        1L, List.of(), GameVisibility.PUBLIC, List.of(), List.of(), List.of(), "PLANNED", false)
                .enrich();

        assertEquals(
                "PLANNED",
                attrs.get("game_origin").getAttributeValue().toValue().getStringValue());
        assertNotNull(attrs.get("link_access"));
        assertTrue(!attrs.get("link_access").getAttributeValue().toValue().getBoolValue());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void statisticContext_saysWhetherAResultIsReported(boolean resultReported) {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.statisticContext(
                        1L, List.of(), List.of(2L), "SCHEDULED", resultReported, "OPEN", 2L)
                .enrich();

        assertEquals(
                resultReported,
                attrs.get("game_result_reported").getAttributeValue().toValue().getBoolValue());
        assertTrue(
                attrs.get("game_result_reported").getAttributeValue().toValue().hasBoolValue());
    }

    @Test
    void withGameGroup_addsGameGroupIdWhenGameBelongsToAGroup() {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.withGameGroup(
                        ResourceAttributeEnrichers.gameOwnership(1L, List.of()), 42L)
                .enrich();

        assertEquals(
                "42", attrs.get("game_group_id").getAttributeValue().toValue().getStringValue());
        assertTrue(attrs.containsKey("game_owner_id"));
    }

    @Test
    void withGameGroup_omitsGameGroupIdForNonGroupGames() {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.withGameGroup(
                        ResourceAttributeEnrichers.gameOwnership(1L, List.of()), null)
                .enrich();

        assertTrue(!attrs.containsKey("game_group_id"));
        assertTrue(attrs.containsKey("game_owner_id"));
    }

    @Test
    void withGameScope_addsGroupAndLeagueWhenBothSet() {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.withGameScope(
                        ResourceAttributeEnrichers.gameOwnership(1L, List.of()), 42L, 7L)
                .enrich();

        assertEquals(
                "42", attrs.get("game_group_id").getAttributeValue().toValue().getStringValue());
        assertEquals(
                "7", attrs.get("game_league_id").getAttributeValue().toValue().getStringValue());
        assertTrue(attrs.containsKey("game_owner_id"));
    }

    @ParameterizedTest
    @CsvSource({", , NOTHING", "42, , GROUP", ", 7, SEASON"})
    void withGameScope_alwaysSaysWhatTheGameBelongsTo(Long groupId, Long leagueId, String expected) {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.withGameScope(
                        ResourceAttributeEnrichers.gameOwnership(1L, List.of()), groupId, leagueId)
                .enrich();

        assertEquals(
                expected,
                attrs.get("game_belongs_to").getAttributeValue().toValue().getStringValue());
    }

    @Test
    void withGameScope_nullGroup_omitsGroupKeepsLeague() {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.withGameScope(
                        ResourceAttributeEnrichers.gameOwnership(1L, List.of()), null, 7L)
                .enrich();

        assertTrue(!attrs.containsKey("game_group_id"));
        assertTrue(attrs.containsKey("game_league_id"));
    }

    @Test
    void withGameScope_nullLeague_omitsLeagueKeepsGroup() {
        Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.withGameScope(
                        ResourceAttributeEnrichers.gameOwnership(1L, List.of()), 42L, null)
                .enrich();

        assertTrue(attrs.containsKey("game_group_id"));
        assertTrue(!attrs.containsKey("game_league_id"));
    }

    @Test
    void gameOwnership_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameOwnership(1L, List.of(2L));

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void gameSideContext_returnsAllKeysWhenMemberIdsPresent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameSideContext(
                1L,
                List.of(2L),
                GameVisibility.PUBLIC,
                List.of(10L, 11L),
                List.of(),
                List.of(),
                "COMPLETE",
                null,
                false);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(8, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("side_member_ids"));
        assertTrue(attrs.containsKey("game_pending_invitee_ids"));
        assertTrue(attrs.containsKey("game_accepted_invitee_ids"));
        assertTrue(attrs.containsKey("game_status"));
    }

    @Test
    void gameSideContext_omitsMemberIdsWhenNull() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameSideContext(
                1L, List.of(), GameVisibility.PROTECTED, null, List.of(), List.of(), "FINALIZED", null, false);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(7, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_visibility"));
        assertTrue(attrs.containsKey("game_pending_invitee_ids"));
        assertTrue(attrs.containsKey("game_accepted_invitee_ids"));
        assertTrue(attrs.containsKey("game_status"));
    }

    @Test
    void gameSideContext_includesTargetUserIdWhenGiven() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameSideContext(
                1L,
                List.of(2L),
                GameVisibility.PUBLIC,
                List.of(10L, 11L),
                List.of(),
                List.of(),
                "SCHEDULED",
                42L,
                false);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(9, attrs.size());
        assertTrue(attrs.containsKey("target_user_id"));
        assertEquals(
                "42", attrs.get("target_user_id").getAttributeValue().toValue().getStringValue());
    }

    @Test
    void gameSideContext_writesGameRecorded() {
        for (boolean recorded : new boolean[] {true, false}) {
            Map<String, PermissionAttribute> attrs = ResourceAttributeEnrichers.gameSideContext(
                            1L, List.of(), GameVisibility.PRIVATE, null, List.of(), List.of(), "COMPLETE", 7L, recorded)
                    .enrich();

            assertEquals(
                    recorded,
                    attrs.get("game_recorded").getAttributeValue().toValue().getBoolValue());
        }
    }

    @Test
    void gameContext_returnsOwnerEditorAndParticipantKeys() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameContext(1L, List.of(2L), List.of(10L, 11L));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(3, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
        assertTrue(attrs.containsKey("game_participant_ids"));
    }

    @Test
    void gameContext_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.gameContext(1L, List.of(2L), List.of(10L, 11L));

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void chatRoomMembership_returnsAllThreeChatRoomKeys() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.chatRoomMembership(List.of(1L), List.of(2L), List.of(1L, 2L, 3L));

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(3, attrs.size());
        assertTrue(attrs.containsKey("chat_room_owner_ids"));
        assertTrue(attrs.containsKey("chat_room_admin_ids"));
        assertTrue(attrs.containsKey("chat_room_member_ids"));
    }

    @Test
    void chatRoomMembership_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.chatRoomMembership(List.of(1L), List.of(2L), List.of(1L, 2L, 3L));

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void gameMemberList_ownerAndEditors_setsCorrectAttributes() {
        record TestMember(Long userId, GameRole role) {}
        List<TestMember> members = List.of(
                new TestMember(1L, GameRole.OWNER),
                new TestMember(2L, GameRole.EDITOR),
                new TestMember(3L, GameRole.EDITOR));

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
        record TestMember(Long userId, GameRole role) {}
        List<TestMember> members = List.of(new TestMember(1L, GameRole.OWNER));

        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameMemberList(members, TestMember::userId, TestMember::role);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(2, attrs.size());
        assertTrue(attrs.containsKey("game_owner_id"));
        assertTrue(attrs.containsKey("game_editor_ids"));
    }

    @Test
    void gameMemberList_enrichIsIdempotent() {
        record TestMember(Long userId, GameRole role) {}
        List<TestMember> members = List.of(new TestMember(1L, GameRole.OWNER));

        ResourceAttributeEnricher enricher =
                ResourceAttributeEnrichers.gameMemberList(members, TestMember::userId, TestMember::role);

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }

    @Test
    void aGameWithoutAnOwner_leavesTheOwnerOut_whateverIsAsked() {
        record TestMember(Long userId, GameRole role) {}
        List<Long> none = List.of();
        List<ResourceAttributeEnricher> enrichers = List.of(
                ResourceAttributeEnrichers.gameOwnership(null, none),
                ResourceAttributeEnrichers.gameContext(null, none, none),
                ResourceAttributeEnrichers.gameReadContext(
                        null, none, GameVisibility.PRIVATE, none, none, none, "PLANNED", false),
                ResourceAttributeEnrichers.gameAnswerContext(null, none, GameVisibility.PRIVATE, none, none, none),
                ResourceAttributeEnrichers.gameSideContext(
                        null, none, GameVisibility.PRIVATE, none, none, none, "SCHEDULED", null, false),
                ResourceAttributeEnrichers.gameMediaContext(1L, null, none, none),
                ResourceAttributeEnrichers.statisticContext(null, none, none, "SCHEDULED", false, "OPEN", null),
                ResourceAttributeEnrichers.gameMemberList(
                        List.of(new TestMember(2L, GameRole.EDITOR)), TestMember::userId, TestMember::role));

        for (ResourceAttributeEnricher enricher : enrichers) {
            Map<String, PermissionAttribute> attrs = enricher.enrich();
            assertTrue(attrs.containsKey("game_editor_ids"));
            assertFalse(attrs.containsKey("game_owner_id"));
        }
    }

    @Test
    void messageAuthor_returnsMapWithMessageAuthorIdKey() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.messageAuthor(789L);

        Map<String, PermissionAttribute> attrs = enricher.enrich();

        assertEquals(1, attrs.size());
        assertTrue(attrs.containsKey("message_author_id"));
        assertNotNull(attrs.get("message_author_id"));
    }

    @Test
    void messageAuthor_enrichIsIdempotent() {
        ResourceAttributeEnricher enricher = ResourceAttributeEnrichers.messageAuthor(789L);

        Map<String, PermissionAttribute> first = enricher.enrich();
        Map<String, PermissionAttribute> second = enricher.enrich();

        assertEquals(first.keySet(), second.keySet());
    }
}
