package com.wilton.playground.common.security.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import dev.cerbos.sdk.CerbosBlockingClient;
import dev.cerbos.sdk.CheckResourcesRequestBuilder;
import dev.cerbos.sdk.CheckResourcesResult;
import dev.cerbos.sdk.CheckResult;
import dev.cerbos.sdk.builders.Principal;
import dev.cerbos.sdk.builders.ResourceAction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class PermissionServiceImplHasPermissionTest {

    private PermissionService permissionService;

    @Mock
    private CerbosBlockingClient cerbosBlockingClient;

    @Mock
    private CheckResourcesRequestBuilder requestBuilder;

    @Mock
    private CheckResourcesResult checkResult;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        permissionService = new PermissionServiceImpl(cerbosBlockingClient);
    }

    @Nested
    class BatchHasPermission {

        @Test
        void batchCheck_sendsPrincipalAttributes() {
            // Derived roles such as game_group_admin read request.principal.attr; a batch check that
            // drops the attributes silently denies every caller whose access comes from them.
            ArgumentCaptor<Principal> principalCaptor = ArgumentCaptor.forClass(Principal.class);
            when(cerbosBlockingClient.batch(principalCaptor.capture())).thenReturn(requestBuilder);
            when(requestBuilder.addResources(any(ResourceAction[].class))).thenReturn(requestBuilder);
            when(requestBuilder.check()).thenReturn(checkResult);
            when(checkResult.results()).thenReturn(Stream.empty());

            PermissionPrincipal principal = PermissionPrincipal.builder()
                    .id("user-1")
                    .roles(Set.of("user"))
                    .attributes(Map.of(
                            "groupAdminIds", PermissionAttribute.listValue(PermissionAttribute.stringValue("42"))))
                    .build();
            PermissionResource resource = PermissionResource.builder()
                    .kind("team-instance")
                    .id("7")
                    .attributes(Map.of())
                    .build();

            permissionService.hasPermission(
                    principal, List.of(new PermissionActionsOnResource(resource, PlaygroundResourceAction.DELETE)));

            assertThat(principalCaptor.getValue().toPrincipal().getAttrMap()).containsKey("groupAdminIds");
        }

        @Test
        void batchCheck_splitsIntoChunksOfAtMostFiftyResourcesAndMergesResults() {
            List<Integer> chunkSizes = new ArrayList<>();
            when(cerbosBlockingClient.batch(any(Principal.class))).thenReturn(requestBuilder);
            when(requestBuilder.addResources(any(ResourceAction[].class))).thenAnswer(invocation -> {
                chunkSizes.add(invocation.getArguments().length);
                return requestBuilder;
            });
            when(requestBuilder.check()).thenReturn(checkResult);
            when(checkResult.results()).thenAnswer(invocation -> {
                Stream.Builder<CheckResult> entries = Stream.builder();
                for (int i = 0; i < chunkSizes.get(chunkSizes.size() - 1); i++) {
                    CheckResult entry = mock(CheckResult.class);
                    when(entry.getAll()).thenReturn(Map.of("delete", true));
                    entries.add(entry);
                }
                return entries.build();
            });

            PermissionPrincipal principal = PermissionPrincipal.builder()
                    .id("user-1")
                    .roles(Set.of("user"))
                    .attributes(Map.of())
                    .build();
            List<PermissionActionsOnResource> requests = new ArrayList<>();
            for (int i = 0; i < 120; i++) {
                PermissionResource resource = PermissionResource.builder()
                        .kind("team-instance")
                        .id(String.valueOf(i))
                        .attributes(Map.of())
                        .build();
                requests.add(new PermissionActionsOnResource(resource, PlaygroundResourceAction.DELETE));
            }

            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result =
                    permissionService.hasPermission(principal, requests);

            assertThat(chunkSizes).containsExactly(50, 50, 20);
            assertThat(result).hasSize(120);
            assertThat(requests)
                    .allSatisfy(request -> assertThat(result.get(request.getResource()))
                            .containsEntry(PlaygroundResourceAction.DELETE, true));
        }
    }
}
