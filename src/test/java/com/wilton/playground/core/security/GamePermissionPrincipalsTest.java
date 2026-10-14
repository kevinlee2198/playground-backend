package com.wilton.playground.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.service.GameGroupAccessLookup;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GamePermissionPrincipalsTest {

    @Mock
    private GameGroupAccessLookup groupAccessLookup;

    private GamePermissionPrincipals principals;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        principals = new GamePermissionPrincipals(groupAccessLookup);
    }

    private static List<String> stringList(PermissionAttribute attribute) {
        return attribute.getAttributeValue().toValue().getListValue().getValuesList().stream()
                .map(Value::getStringValue)
                .toList();
    }

    @Test
    void build_addsGroupMemberAndAdminIdsAsStringLists() {
        PlaygroundPrincipal principal = TestConstants.principal(7L);
        when(groupAccessLookup.load(7L)).thenReturn(new GroupAccess(Set.of(10L, 11L), Set.of(11L)));

        PermissionPrincipal result = principals.build(principal);

        assertThat(result.getId()).isEqualTo("7");
        assertThat(result.getRoles())
                .isEqualTo(SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal)
                        .getRoles());
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.GROUP_MEMBER_IDS)))
                .containsExactlyInAnyOrder("10", "11");
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.GROUP_ADMIN_IDS)))
                .containsExactly("11");
    }

    @Test
    void build_memoizesLookupOnThePrincipal() {
        PlaygroundPrincipal principal = TestConstants.principal(7L);
        when(groupAccessLookup.load(7L)).thenReturn(new GroupAccess(Set.of(10L), Set.of()));

        principals.build(principal);
        principals.build(principal, Set.of(99L));

        verify(groupAccessLookup, times(1)).load(7L);
    }

    @Test
    void build_preservesBlockedUserIds() {
        PlaygroundPrincipal principal = TestConstants.principal(7L);
        when(groupAccessLookup.load(7L)).thenReturn(new GroupAccess(Set.of(), Set.of()));

        PermissionPrincipal result = principals.build(principal, Set.of(99L));

        assertThat(stringList(result.getAttributes().get("blocked_user_ids"))).containsExactly("99");
        assertThat(result.getAttributes()).containsKey(GamePermissionPrincipals.GROUP_MEMBER_IDS);
    }

    @Test
    void build_anonymousPrincipal_skipsLookupAndOmitsGroupAttributes() {
        PermissionPrincipal result = principals.build(SecurityUtil.getAnonymousUser());

        verify(groupAccessLookup, never()).load(any());
        assertThat(result.getAttributes())
                .doesNotContainKeys(
                        GamePermissionPrincipals.GROUP_MEMBER_IDS, GamePermissionPrincipals.GROUP_ADMIN_IDS);
    }
}
