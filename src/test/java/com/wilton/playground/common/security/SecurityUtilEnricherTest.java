package com.wilton.playground.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class SecurityUtilEnricherTest {

    @Mock
    private PermissionService permissionService;

    private PlaygroundPrincipal principal;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        principal = new PlaygroundPrincipal(
                "user-sub-123",
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Collections.singleton(new SimpleGrantedAuthority("ROLE_user")),
                Locale.US);
    }

    // ---------------------------------------------------------------------------
    // Stub entity for testing
    // ---------------------------------------------------------------------------

    private static class TestEntity extends AbstractAuditingEntity<Long> {
        private final Long id;

        TestEntity(Long id, String createdBy) {
            this.id = id;
            setCreatedBy(createdBy);
        }

        @Override
        public Long getId() {
            return id;
        }
    }

    // ---------------------------------------------------------------------------
    // buildPermissionActionsOnResource with enricher
    // ---------------------------------------------------------------------------

    @Test
    void buildWithEnricher_enricherAttributesArePresentOnResource() {
        TestEntity entity = new TestEntity(42L, "original-creator");
        ResourceAttributeEnricher enricher =
                () -> Map.of("game_owner_id", PermissionAttribute.stringValue("organizer-user"));

        PermissionActionsOnResource result =
                SecurityUtil.buildPermissionActionsOnResource("game", entity, PlaygroundResourceAction.READ, enricher);

        assertNotNull(result);
        PermissionResource resource = result.getResource();
        assertTrue(resource.getAttributes().containsKey("game_owner_id"));
    }

    @Test
    void buildWithEnricher_doesNotAutoSetOwnerAttribute() {
        TestEntity entity = new TestEntity(42L, "some-creator");
        ResourceAttributeEnricher enricher =
                () -> Map.of("game_owner_id", PermissionAttribute.stringValue("organizer-user"));

        PermissionActionsOnResource result =
                SecurityUtil.buildPermissionActionsOnResource("game", entity, PlaygroundResourceAction.READ, enricher);

        assertFalse(
                result.getResource().getAttributes().containsKey("owner"),
                "Enriched overload must NOT automatically set the 'owner' attribute");
    }

    @Test
    void buildWithEnricher_entityIdIsPreservedOnResource() {
        TestEntity entity = new TestEntity(99L, "creator");
        ResourceAttributeEnricher enricher = () -> Map.of("subject_user_id", PermissionAttribute.stringValue("u"));

        PermissionActionsOnResource result = SecurityUtil.buildPermissionActionsOnResource(
                "player", entity, PlaygroundResourceAction.READ, enricher);

        assertEquals("99", result.getResource().getId());
    }

    @Test
    void buildWithEnricher_nullEntityResultsInNullResourceId() {
        ResourceAttributeEnricher enricher =
                () -> Map.of("game_owner_id", PermissionAttribute.stringValue("organizer-user"));

        PermissionActionsOnResource result =
                SecurityUtil.buildPermissionActionsOnResource("game", null, PlaygroundResourceAction.CREATE, enricher);

        assertNotNull(result);
        // id is null since no entity was provided
        assertTrue(result.getResource().getAttributes().containsKey("game_owner_id"));
    }

    @Test
    void buildWithEnricher_emptyEnricherResultsInEmptyAttributeMap() {
        TestEntity entity = new TestEntity(1L, "creator");
        ResourceAttributeEnricher enricher = Map::of;

        PermissionActionsOnResource result =
                SecurityUtil.buildPermissionActionsOnResource("game", entity, PlaygroundResourceAction.READ, enricher);

        assertTrue(result.getResource().getAttributes().isEmpty());
    }

    // ---------------------------------------------------------------------------
    // canUserPerformActionStrict with enricher — allowed case
    // ---------------------------------------------------------------------------

    @Test
    void canUserPerformActionStrict_withEnricher_doesNotThrowWhenAllowed() {
        TestEntity entity = new TestEntity(1L, "creator");
        ResourceAttributeEnricher enricher =
                () -> Map.of("game_owner_id", PermissionAttribute.stringValue("user-sub-123"));

        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, true));

        // Should not throw
        SecurityUtil.canUserPerformActionStrict(
                permissionService, principal, "game", entity, PlaygroundResourceAction.UPDATE, enricher);
    }

    // ---------------------------------------------------------------------------
    // canUserPerformActionStrict with enricher — denied case
    // ---------------------------------------------------------------------------

    @Test
    void canUserPerformActionStrict_withEnricher_throwsAccessDeniedWhenNotAllowed() {
        TestEntity entity = new TestEntity(1L, "creator");
        ResourceAttributeEnricher enricher =
                () -> Map.of("game_owner_id", PermissionAttribute.stringValue("other-user"));

        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.DELETE, false));

        assertThrows(
                AccessDeniedException.class,
                () -> SecurityUtil.canUserPerformActionStrict(
                        permissionService, principal, "game", entity, PlaygroundResourceAction.DELETE, enricher));
    }

    // ---------------------------------------------------------------------------
    // canUserPerformAction with enricher — boolean return
    // ---------------------------------------------------------------------------

    @Test
    void canUserPerformAction_withEnricher_returnsTrueWhenAllowed() {
        TestEntity entity = new TestEntity(1L, "creator");
        ResourceAttributeEnricher enricher =
                () -> Map.of("game_owner_id", PermissionAttribute.stringValue("user-sub-123"));

        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.READ, true));

        boolean result = SecurityUtil.canUserPerformAction(
                permissionService, principal, "game", entity, PlaygroundResourceAction.READ, enricher);

        assertTrue(result);
    }

    // ---------------------------------------------------------------------------
    // buildPrincipalWithBlockedIds
    // ---------------------------------------------------------------------------

    @Test
    void buildPrincipalWithBlockedIds_emptySet_omitsAttribute() {
        PermissionPrincipal result = SecurityUtil.buildPrincipalWithBlockedIds(principal, Set.of());
        assertFalse(result.getAttributes().containsKey("blocked_user_ids"));
    }

    @Test
    void buildPrincipalWithBlockedIds_nonEmptySet_includesAttribute() {
        PermissionPrincipal result = SecurityUtil.buildPrincipalWithBlockedIds(principal, Set.of("user-x"));
        assertTrue(result.getAttributes().containsKey("blocked_user_ids"));
    }

    @Test
    void buildPrincipalWithBlockedIds_nullContext_omitsAttribute() {
        PermissionPrincipal result = SecurityUtil.buildPrincipalWithBlockedIds(principal, (BlockedUserContext) null);
        assertFalse(result.getAttributes().containsKey("blocked_user_ids"));
    }

    @Test
    void canUserPerformAction_withEnricher_returnsFalseWhenDenied() {
        TestEntity entity = new TestEntity(1L, "creator");
        ResourceAttributeEnricher enricher =
                () -> Map.of("game_owner_id", PermissionAttribute.stringValue("other-user"));

        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.READ, false));

        boolean result = SecurityUtil.canUserPerformAction(
                permissionService, principal, "game", entity, PlaygroundResourceAction.READ, enricher);

        assertFalse(result);
    }
}
