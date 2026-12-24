package com.wilton.playground.common.security.service.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PermissionResourceTest {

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
                .putAttribute("game_owner_id", PermissionAttribute.stringValue("org-user"))
                .putAttribute("game_visibility", PermissionAttribute.stringValue("PUBLIC"))
                .build();

        assertEquals(2, resource.getAttributes().size());
        assertTrue(resource.getAttributes().containsKey("game_owner_id"));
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
