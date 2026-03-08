package com.wilton.playground.common.file.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.repository.ResourceMetadataRepository;
import com.wilton.playground.common.file.service.S3StorageClient;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.configuration.PlaygroundConfigurationProperties;
import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

@ExtendWith(MockitoExtension.class)
class ResourceServiceImplGameMediaTest {

    private ResourceServiceImpl service;

    @Mock
    private ResourceMetadataRepository resourceMetadataRepository;

    @Mock
    private S3StorageClient s3StorageClient;

    @Mock
    private PlaygroundConfigurationProperties configProperties;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        ResourceStorageProperties storageProperties = new ResourceStorageProperties();
        when(configProperties.getStorage()).thenReturn(storageProperties);
        service = new ResourceServiceImpl(
                resourceMetadataRepository,
                s3StorageClient,
                configProperties,
                playgroundUserRepository,
                permissionService,
                blockedUserContext);
    }

    @Test
    void alwaysAllowed_returnsAllGameMedia() {
        PlanResourcesResult plan = mock(PlanResourcesResult.class);
        when(plan.isAlwaysAllowed()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

        ResourceMetadata resource = new ResourceMetadata();
        resource.setId(1L);
        Window<ResourceMetadata> expectedWindow = Window.from(List.of(resource), i -> ScrollPosition.offset(), false);
        when(resourceMetadataRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        Window<ResourceMetadata> result = service.getGameMedia(1L, scrollable, principal);

        assertEquals(1, result.getContent().size());
    }

    @Test
    void alwaysDenied_returnsEmptyWindow() {
        PlanResourcesResult plan = mock(PlanResourcesResult.class);
        when(plan.isAlwaysAllowed()).thenReturn(false);
        when(plan.isAlwaysDenied()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        Window<ResourceMetadata> result = service.getGameMedia(1L, scrollable, principal);

        assertTrue(result.isEmpty());
        verify(resourceMetadataRepository, never()).findBy(any(Specification.class), any());
    }

    @Test
    void anonymousUser_returnsAllGameMedia() {
        PlanResourcesResult plan = mock(PlanResourcesResult.class);
        when(plan.isAlwaysAllowed()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds("anonymous")).thenReturn(Set.of());

        ResourceMetadata resource = new ResourceMetadata();
        resource.setId(1L);
        Window<ResourceMetadata> expectedWindow = Window.from(List.of(resource), i -> ScrollPosition.offset(), false);
        when(resourceMetadataRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        Window<ResourceMetadata> result = service.getGameMedia(1L, scrollable, null);

        assertEquals(1, result.getContent().size());
    }

    @Test
    void blockedUserContext_isCalledWithPrincipalId() {
        PlanResourcesResult plan = mock(PlanResourcesResult.class);
        when(plan.isAlwaysAllowed()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds("viewer1")).thenReturn(Set.of("blocked1"));

        Window<ResourceMetadata> emptyWindow =
                Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
        when(resourceMetadataRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        service.getGameMedia(1L, scrollable, principal);

        verify(blockedUserContext).getBlockedUserIds("viewer1");
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }
}
