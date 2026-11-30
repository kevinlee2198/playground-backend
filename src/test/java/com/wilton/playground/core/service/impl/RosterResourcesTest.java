package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;

/** {@link RosterResources#assertAllPermitted}'s branches, against a mocked permission service. */
class RosterResourcesTest {

    private static final String KIND = "individual-participant";
    private static final PlaygroundResourceAction ACTION = PlaygroundResourceAction.CREATE;
    private static final String DENIED = "User cannot CREATE on individual-participant";

    @Mock
    private PermissionService permissionService;

    private final PermissionPrincipal principal =
            PermissionPrincipal.builder().id("7").build();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    /** Guard. */
    @Test
    void emptyChecks_throwIllegalArgument_withoutCallingCerbos() {
        assertThatThrownBy(() -> assertAllPermitted(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("checks must not be empty");
        verifyNoInteractions(permissionService);
    }

    /** Guard. */
    @Test
    void oneCheckWithANullEntityId_isSentAloneWithoutAResourceId() {
        List<PermissionActionsOnResource> sent = new ArrayList<>();
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    sent.add(invocation.getArgument(1));
                    return Map.of(ACTION, true);
                });

        assertAllPermitted(List.of(check(null)));

        assertThat(sent).singleElement().satisfies(request -> {
            assertThat(request.getResource().getKind()).isEqualTo(KIND);
            assertThat(request.getResource().getId()).isNull();
            assertThat(request.getResourceActions()).containsExactly(ACTION);
        });
    }

    /** Guard. */
    @Test
    void severalChecksWithNullEntityIds_areOneBatch_withNewHashIndexIds() {
        List<PermissionActionsOnResource> sent = stubBatch(-1);

        assertAllPermitted(List.of(check(null), check(null), check(null)));

        assertThat(sent)
                .extracting(request -> request.getResource().getId())
                .containsExactly("new#0", "new#1", "new#2");
    }

    /** Guard. */
    @Test
    void aBatchResultMissingOneResource_isADenial() {
        stubBatch(1);

        assertThatThrownBy(() -> assertAllPermitted(List.of(check(10L), check(10L))))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage(DENIED);
    }

    private void assertAllPermitted(List<RosterCheck> checks) {
        RosterResources.assertAllPermitted(permissionService, principal, KIND, ACTION, checks, DENIED);
    }

    private static RosterCheck check(Long entityId) {
        return new RosterCheck(entityId, Map::of);
    }

    /**
     * Allows every resource of a batch except the one at {@code omittedIndex} (none when negative), which is left out
     * of the result, and records what was sent.
     */
    private List<PermissionActionsOnResource> stubBatch(int omittedIndex) {
        List<PermissionActionsOnResource> sent = new ArrayList<>();
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> requests = invocation.getArgument(1);
                    sent.addAll(requests);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> results = new HashMap<>();
                    for (int index = 0; index < requests.size(); index++) {
                        if (index != omittedIndex) {
                            results.put(requests.get(index).getResource(), Map.of(ACTION, true));
                        }
                    }
                    return results;
                });
        return sent;
    }
}
