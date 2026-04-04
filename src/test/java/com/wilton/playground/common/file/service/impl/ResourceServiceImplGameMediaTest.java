package com.wilton.playground.common.file.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.repository.ResourceMetadataRepository;
import com.wilton.playground.common.file.service.S3StorageClient;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ResourceServiceImplGameMediaTest {

    private ResourceServiceImpl service;

    @Mock
    private ResourceMetadataRepository resourceMetadataRepository;

    @Mock
    private PlanResourcesResult plan;

    @Mock
    private S3StorageClient s3StorageClient;

    @Mock
    private PlaygroundConfigurationProperties configProperties;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameMediaRepository gameMediaRepository;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ResourceStorageProperties storageProperties = new ResourceStorageProperties();
        when(configProperties.getStorage()).thenReturn(storageProperties);
        service = new ResourceServiceImpl(
                resourceMetadataRepository,
                s3StorageClient,
                configProperties,
                playgroundUserRepository,
                permissionService,
                gameMediaRepository);
    }

    @Test
    void alwaysAllowed_returnsAllGameMedia() {

        when(plan.isAlwaysAllowed()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

        ResourceMetadata resource = new ResourceMetadata();
        resource.setId(1L);
        Window<ResourceMetadata> expectedWindow = Window.from(List.of(resource), i -> ScrollPosition.offset(), false);
        when(resourceMetadataRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        Window<ResourceMetadata> result = service.getGameMedia(1L, scrollable, principal, blockedUserContext);

        assertEquals(1, result.getContent().size());
    }

    @Test
    void alwaysDenied_returnsEmptyWindow() {

        when(plan.isAlwaysAllowed()).thenReturn(false);
        when(plan.isAlwaysDenied()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        Window<ResourceMetadata> result = service.getGameMedia(1L, scrollable, principal, blockedUserContext);

        assertTrue(result.isEmpty());
        verify(resourceMetadataRepository, never()).findBy(any(Specification.class), any());
    }

    @Test
    void anonymousUser_returnsAllGameMedia() {

        when(plan.isAlwaysAllowed()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

        ResourceMetadata resource = new ResourceMetadata();
        resource.setId(1L);
        Window<ResourceMetadata> expectedWindow = Window.from(List.of(resource), i -> ScrollPosition.offset(), false);
        when(resourceMetadataRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        Window<ResourceMetadata> result = service.getGameMedia(1L, scrollable, null, blockedUserContext);

        assertEquals(1, result.getContent().size());
    }

    @Test
    void blockedUserContext_isCalledWithPrincipalId() {

        when(plan.isAlwaysAllowed()).thenReturn(true);
        when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                .thenReturn(plan);
        when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of("blocked1"));

        Window<ResourceMetadata> emptyWindow =
                Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
        when(resourceMetadataRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        service.getGameMedia(1L, scrollable, principal, blockedUserContext);

        verify(blockedUserContext).getBlockedUserIds();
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
