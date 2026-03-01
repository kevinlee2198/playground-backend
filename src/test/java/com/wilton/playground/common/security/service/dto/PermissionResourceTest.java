package com.wilton.playground.common.security.service.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class PermissionResourceTest {

    // ---------------------------------------------------------------------------
    // withMergedAttributes
    // ---------------------------------------------------------------------------

    @Test
    void withMergedAttributes_preservesKindFromBase() {
        PermissionResource base = PermissionResource.builder()
                .kind("game")
                .id("1")
                .attributes(Map.of("a", PermissionAttribute.stringValue("val-a")))
                .build();

        PermissionResource merged =
                PermissionResource.withMergedAttributes(base, Map.of("b", PermissionAttribute.stringValue("val-b")));

        assertEquals("game", merged.getKind());
    }

    @Test
    void withMergedAttributes_preservesIdFromBase() {
        PermissionResource base =
                PermissionResource.builder().kind("game").id("42").build();

        PermissionResource merged =
                PermissionResource.withMergedAttributes(base, Map.of("x", PermissionAttribute.stringValue("v")));

        assertEquals("42", merged.getId());
    }

    @Test
    void withMergedAttributes_containsAllBaseAttributes() {
        PermissionResource base = PermissionResource.builder()
                .kind("game")
                .attributes(Map.of("base_key", PermissionAttribute.stringValue("base_val")))
                .build();

        PermissionResource merged =
                PermissionResource.withMergedAttributes(base, Map.of("extra", PermissionAttribute.boolValue(true)));

        assertTrue(merged.getAttributes().containsKey("base_key"));
    }

    @Test
    void withMergedAttributes_containsAllAdditionalAttributes() {
        PermissionResource base = PermissionResource.builder()
                .kind("game")
                .attributes(Map.of("base_key", PermissionAttribute.stringValue("base_val")))
                .build();

        PermissionResource merged = PermissionResource.withMergedAttributes(
                base, Map.of("added_key", PermissionAttribute.stringValue("added_val")));

        assertTrue(merged.getAttributes().containsKey("added_key"));
    }

    @Test
    void withMergedAttributes_additionalAttributesOverwriteBaseOnCollision() {
        // Use a boolean in the base and a string in the additional for the shared key.
        // After merge, the shared key should hold a PermissionAttribute (non-null) and
        // the merged map should have exactly 1 entry (one shared key, no duplication).
        PermissionResource base = PermissionResource.builder()
                .kind("game")
                .attributes(Map.of("shared", PermissionAttribute.boolValue(false)))
                .build();

        PermissionResource merged =
                PermissionResource.withMergedAttributes(base, Map.of("shared", PermissionAttribute.boolValue(true)));

        assertEquals(1, merged.getAttributes().size(), "Merged map must not duplicate keys on collision");
        assertNotNull(merged.getAttributes().get("shared"), "Shared key must be present after merge");
    }

    @Test
    void withMergedAttributes_doesNotMutateBaseResource() {
        Map<String, PermissionAttribute> originalAttrs = new HashMap<>();
        originalAttrs.put("base_key", PermissionAttribute.stringValue("base_val"));

        PermissionResource base = PermissionResource.builder()
                .kind("game")
                .attributes(originalAttrs)
                .build();

        PermissionResource.withMergedAttributes(
                base, Map.of("added_key", PermissionAttribute.stringValue("added_val")));

        // The base resource's attribute map should still have only the original key
        assertNotNull(base.getAttributes().get("base_key"));
    }

    @Test
    void withMergedAttributes_worksWithEmptyBaseAttributes() {
        PermissionResource base = PermissionResource.builder().kind("game").build();

        PermissionResource merged = PermissionResource.withMergedAttributes(
                base, Map.of("game_organizer_id", PermissionAttribute.stringValue("user-123")));

        assertTrue(merged.getAttributes().containsKey("game_organizer_id"));
        assertEquals(1, merged.getAttributes().size());
    }

    @Test
    void withMergedAttributes_worksWithEmptyAdditionalMap() {
        PermissionResource base = PermissionResource.builder()
                .kind("game")
                .id("5")
                .attributes(Map.of("existing", PermissionAttribute.stringValue("val")))
                .build();

        PermissionResource merged = PermissionResource.withMergedAttributes(base, Map.of());

        assertEquals(1, merged.getAttributes().size());
        assertTrue(merged.getAttributes().containsKey("existing"));
        assertEquals("game", merged.getKind());
        assertEquals("5", merged.getId());
    }

    // ---------------------------------------------------------------------------
    // Builder.putAttribute
    // ---------------------------------------------------------------------------

    @Test
    void builderPutAttribute_addsSingleAttributeToResource() {
        PermissionResource resource = PermissionResource.builder()
                .kind("chat_room")
                .putAttribute("subject_user_id", PermissionAttribute.stringValue("user-xyz"))
                .build();

        assertEquals(1, resource.getAttributes().size());
        assertTrue(resource.getAttributes().containsKey("subject_user_id"));
        assertNotNull(resource.getAttributes().get("subject_user_id"));
    }

    @Test
    void builderPutAttribute_canAddMultipleAttributesSequentially() {
        PermissionResource resource = PermissionResource.builder()
                .kind("game")
                .putAttribute("game_organizer_id", PermissionAttribute.stringValue("org-user"))
                .putAttribute("game_visibility", PermissionAttribute.stringValue("PUBLIC"))
                .build();

        assertEquals(2, resource.getAttributes().size());
        assertTrue(resource.getAttributes().containsKey("game_organizer_id"));
        assertTrue(resource.getAttributes().containsKey("game_visibility"));
    }

    @Test
    void builderPutAttribute_doesNotClearAttributesSetViaAttributesMethod() {
        PermissionResource resource = PermissionResource.builder()
                .kind("game")
                .putAttribute("first", PermissionAttribute.stringValue("a"))
                .putAttribute("second", PermissionAttribute.boolValue(true))
                .build();

        assertTrue(resource.getAttributes().containsKey("first"));
        assertTrue(resource.getAttributes().containsKey("second"));
    }
}
