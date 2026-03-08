# Blocking Consistency Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Close all gaps where blocked users' identifying information leaks through notifications, default friendship queries, and statistics player resolution.

**Architecture:** Row-level filtering (hide entirely) for User data; field-level anonymization (null identifying fields) for Player data in structural contexts. No schema changes — fixes are at the service and controller layers.

**Tech Stack:** Spring Boot 4, Spring GraphQL, JPA Specifications, Mockito/JUnit 5

**Design doc:** `docs/plans/2026-03-07-blocking-consistency-design.md`

---

### Task 1: Filter notifications from blocked users

**Files:**
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/NotificationServiceImpl.java`
- Test: `src/test/java/com/wilton/playground/notification/service/impl/NotificationServiceImplTest.java` (create)

**Context:** The `Notification` entity stores referenced user IDs in a JSON `tokenMap` column. `FRIEND_REQUEST_RECEIVED` has key `senderId`, `FRIEND_REQUEST_ACCEPTED` has key `accepterId`, `GAME_STARTED` has no user reference. The `BlockedUserContext` is a request-scoped bean that provides `isBlocked(principalId, userId)`.

**Step 1: Write the failing tests**

Create `src/test/java/com/wilton/playground/notification/service/impl/NotificationServiceImplTest.java`:

```java
package com.wilton.playground.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class NotificationServiceImplTest {

    private NotificationService service;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationEventPublisher notificationEventPublisher;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new NotificationServiceImpl(
                notificationRepository, notificationEventPublisher, playgroundUserRepository, blockedUserContext);
    }

    @Nested
    class GetNotificationsBlocking {

        @Test
        void filtersOutFriendRequestReceivedFromBlockedUser() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Notification fromBlocked = createNotification(
                    1L, "viewer", NotificationTemplate.FRIEND_REQUEST_RECEIVED, Map.of("senderId", "blocked-user"));
            Notification fromFriend = createNotification(
                    2L, "viewer", NotificationTemplate.FRIEND_REQUEST_RECEIVED, Map.of("senderId", "friend-user"));

            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(fromBlocked, fromFriend), i -> ScrollPosition.offset(), false));
            when(blockedUserContext.isBlocked("viewer", "blocked-user")).thenReturn(true);
            when(blockedUserContext.isBlocked("viewer", "friend-user")).thenReturn(false);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by("id"));
            Window<Notification> result = service.getNotifications(scrollable, principal);

            assertEquals(1, result.getContent().size());
            assertEquals(2L, result.getContent().get(0).getId());
        }

        @Test
        void filtersOutFriendRequestAcceptedFromBlockedUser() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Notification fromBlocked = createNotification(
                    1L, "viewer", NotificationTemplate.FRIEND_REQUEST_ACCEPTED, Map.of("accepterId", "blocked-user"));

            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(fromBlocked), i -> ScrollPosition.offset(), false));
            when(blockedUserContext.isBlocked("viewer", "blocked-user")).thenReturn(true);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by("id"));
            Window<Notification> result = service.getNotifications(scrollable, principal);

            assertTrue(result.getContent().isEmpty());
        }

        @Test
        void doesNotFilterGameStartedNotifications() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Notification gameStarted = createNotification(
                    1L, "viewer", NotificationTemplate.GAME_STARTED, Map.of("gameId", 42));

            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(gameStarted), i -> ScrollPosition.offset(), false));

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by("id"));
            Window<Notification> result = service.getNotifications(scrollable, principal);

            assertEquals(1, result.getContent().size());
        }

        @Test
        void noBlockedUsers_returnsAllNotifications() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Notification n1 = createNotification(
                    1L, "viewer", NotificationTemplate.FRIEND_REQUEST_RECEIVED, Map.of("senderId", "user-a"));
            Notification n2 = createNotification(
                    2L, "viewer", NotificationTemplate.FRIEND_REQUEST_ACCEPTED, Map.of("accepterId", "user-b"));

            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(n1, n2), i -> ScrollPosition.offset(), false));
            when(blockedUserContext.isBlocked("viewer", "user-a")).thenReturn(false);
            when(blockedUserContext.isBlocked("viewer", "user-b")).thenReturn(false);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by("id"));
            Window<Notification> result = service.getNotifications(scrollable, principal);

            assertEquals(2, result.getContent().size());
        }
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId, "testuser", "test@example.com", "Test", "User", "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")), Locale.US);
    }

    private Notification createNotification(
            Long id, String userId, NotificationTemplate template, Map<String, Object> tokenMap) {
        Notification notification = new Notification();
        notification.setId(id);
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        notification.setUser(user);
        notification.setTemplate(template);
        notification.setTokenMap(tokenMap);
        notification.setRead(false);
        return notification;
    }
}
```

**Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.notification.service.impl.NotificationServiceImplTest"`
Expected: Compilation error — `NotificationServiceImpl` constructor doesn't accept `BlockedUserContext` yet.

**Step 3: Implement the notification filtering**

Modify `src/main/java/com/wilton/playground/notification/service/impl/NotificationServiceImpl.java`:

1. Add `BlockedUserContext` field and constructor parameter
2. Add a private `filterBlockedNotifications` method
3. Call it in both `getNotifications` overloads

```java
// Add to constructor:
private final BlockedUserContext blockedUserContext;

// New constructor:
@Autowired
public NotificationServiceImpl(
        NotificationRepository notificationRepository,
        NotificationEventPublisher notificationEventPublisher,
        PlaygroundUserRepository playgroundUserRepository,
        BlockedUserContext blockedUserContext) {
    this.notificationRepository = notificationRepository;
    this.notificationEventPublisher = notificationEventPublisher;
    this.playgroundUserRepository = playgroundUserRepository;
    this.blockedUserContext = blockedUserContext;
}

// Add filtering to getNotifications:
@Override
@Transactional(readOnly = true)
public Window<Notification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal) {
    Window<Notification> window = notificationRepository.findByUser_Id(
            principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    return filterBlockedNotifications(window, principal);
}

@Override
@Transactional(readOnly = true)
public Window<Notification> getNotifications(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
    Window<Notification> window = notificationRepository.findByIdInAndUser_Id(
            ids, principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    return filterBlockedNotifications(window, principal);
}

private Window<Notification> filterBlockedNotifications(
        Window<Notification> window, PlaygroundPrincipal principal) {
    List<Notification> filtered = window.getContent().stream()
            .filter(notification -> !isFromBlockedUser(notification, principal.id()))
            .toList();
    return Window.from(filtered, window::positionAt, window.hasNext());
}

private boolean isFromBlockedUser(Notification notification, String principalId) {
    Map<String, Object> tokenMap = notification.getTokenMap();
    if (tokenMap == null) {
        return false;
    }
    return switch (notification.getTemplate()) {
        case FRIEND_REQUEST_RECEIVED -> {
            Object senderId = tokenMap.get("senderId");
            yield senderId instanceof String s && blockedUserContext.isBlocked(principalId, s);
        }
        case FRIEND_REQUEST_ACCEPTED -> {
            Object accepterId = tokenMap.get("accepterId");
            yield accepterId instanceof String s && blockedUserContext.isBlocked(principalId, s);
        }
        case GAME_STARTED -> false;
    };
}
```

**Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "com.wilton.playground.notification.service.impl.NotificationServiceImplTest"`
Expected: All 4 tests PASS.

**Step 5: Run full test suite to check for regressions**

Run: `./gradlew test`
Expected: All tests pass. Note: other tests that construct `NotificationServiceImpl` may need updating if they pass constructor args directly. Check and fix any compilation errors.

**Step 6: Commit**

```
feat: filter notifications from blocked users

Notifications referencing blocked users (friend request received/accepted)
are now silently excluded from query results.
```

---

### Task 2: Exclude BLOCKED from default friendship queries

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/impl/FriendshipSpecificationBuilder.java`
- Test: `src/test/java/com/wilton/playground/user/service/impl/FriendshipSpecificationBuilderTest.java` (create)

**Context:** `FriendshipSpecificationBuilder.withFilter()` builds a JPA `Specification<Friendship>` from filter input. Currently, when no `status` filter is provided, all statuses (including BLOCKED) are returned. The fix: add `friendshipStatus != BLOCKED` when no status filter is specified.

**Step 1: Write the failing tests**

Create `src/test/java/com/wilton/playground/user/service/impl/FriendshipSpecificationBuilderTest.java`:

```java
package com.wilton.playground.user.service.impl;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.jpa.domain.Specification;

public class FriendshipSpecificationBuilderTest {

    @Test
    void noStatusFilter_excludesBlocked() {
        // When no status filter is provided, BLOCKED should be excluded
        Specification<Friendship> spec = FriendshipSpecificationBuilder.withFilter(null, "user-a");

        // Verify the spec builds without error
        assertNotNull(spec);

        // We verify behavior through integration — the spec should produce
        // a predicate that includes "friendshipStatus != BLOCKED"
        // Mock the JPA criteria API to verify
        Root<Friendship> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Path<Object> requesterPath = mock(Path.class);
        Path<Object> addresseePath = mock(Path.class);
        Path<Object> requesterIdPath = mock(Path.class);
        Path<Object> addresseeIdPath = mock(Path.class);
        Path<Object> statusPath = mock(Path.class);
        Predicate truePredicate = mock(Predicate.class);
        Predicate falsePredicate = mock(Predicate.class);

        org.mockito.Mockito.when(root.get("requester")).thenReturn(requesterPath);
        org.mockito.Mockito.when(root.get("addressee")).thenReturn(addresseePath);
        org.mockito.Mockito.when(requesterPath.get("id")).thenReturn(requesterIdPath);
        org.mockito.Mockito.when(addresseePath.get("id")).thenReturn(addresseeIdPath);
        org.mockito.Mockito.when(root.get("friendshipStatus")).thenReturn(statusPath);
        org.mockito.Mockito.when(cb.equal(requesterIdPath, "user-a")).thenReturn(truePredicate);
        org.mockito.Mockito.when(cb.equal(addresseeIdPath, "user-a")).thenReturn(truePredicate);
        org.mockito.Mockito.when(cb.or(truePredicate, truePredicate)).thenReturn(truePredicate);
        org.mockito.Mockito.when(cb.notEqual(statusPath, FriendshipStatus.BLOCKED)).thenReturn(falsePredicate);
        org.mockito.Mockito.when(cb.and(org.mockito.ArgumentMatchers.<Predicate[]>any())).thenReturn(truePredicate);

        spec.toPredicate(root, query, cb);

        // Verify that notEqual(friendshipStatus, BLOCKED) was called
        verify(cb).notEqual(statusPath, FriendshipStatus.BLOCKED);
    }

    @Test
    void statusFilterBlocked_doesNotExcludeBlocked() {
        // When explicitly filtering for BLOCKED, should NOT add the exclusion
        FriendshipFilterInput filter = new FriendshipFilterInput(FriendshipStatus.BLOCKED, null);
        Specification<Friendship> spec = FriendshipSpecificationBuilder.withFilter(filter, "user-a");

        Root<Friendship> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Path<Object> requesterPath = mock(Path.class);
        Path<Object> addresseePath = mock(Path.class);
        Path<Object> requesterIdPath = mock(Path.class);
        Path<Object> addresseeIdPath = mock(Path.class);
        Path<Object> statusPath = mock(Path.class);
        Predicate truePredicate = mock(Predicate.class);

        org.mockito.Mockito.when(root.get("requester")).thenReturn(requesterPath);
        org.mockito.Mockito.when(root.get("addressee")).thenReturn(addresseePath);
        org.mockito.Mockito.when(requesterPath.get("id")).thenReturn(requesterIdPath);
        org.mockito.Mockito.when(addresseePath.get("id")).thenReturn(addresseeIdPath);
        org.mockito.Mockito.when(root.get("friendshipStatus")).thenReturn(statusPath);
        org.mockito.Mockito.when(cb.equal(statusPath, FriendshipStatus.BLOCKED)).thenReturn(truePredicate);
        org.mockito.Mockito.when(cb.equal(requesterIdPath, "user-a")).thenReturn(truePredicate);
        org.mockito.Mockito.when(cb.equal(addresseeIdPath, "user-a")).thenReturn(truePredicate);
        org.mockito.Mockito.when(cb.or(truePredicate, truePredicate)).thenReturn(truePredicate);
        org.mockito.Mockito.when(cb.and(org.mockito.ArgumentMatchers.<Predicate[]>any())).thenReturn(truePredicate);

        spec.toPredicate(root, query, cb);

        // Verify that notEqual was NOT called (explicit BLOCKED filter, no exclusion)
        verify(cb, org.mockito.Mockito.never()).notEqual(statusPath, FriendshipStatus.BLOCKED);
    }
}
```

**Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.user.service.impl.FriendshipSpecificationBuilderTest"`
Expected: First test FAILS — `notEqual` is never called because the exclusion doesn't exist yet.

**Step 3: Implement the BLOCKED exclusion**

Modify `src/main/java/com/wilton/playground/user/service/impl/FriendshipSpecificationBuilder.java`:

```java
public static Specification<Friendship> withFilter(FriendshipFilterInput filter, String principalId) {
    return (root, query, cb) -> {
        List<Predicate> predicates = new ArrayList<>();

        // Filter by status if provided
        FriendshipStatus status = filter != null ? filter.status() : null;
        if (status != null) {
            predicates.add(cb.equal(root.get("friendshipStatus"), status));
        } else {
            // Exclude BLOCKED by default — only show when explicitly requested
            predicates.add(cb.notEqual(root.get("friendshipStatus"), FriendshipStatus.BLOCKED));
        }

        // ... rest unchanged (direction filtering) ...
    };
}
```

**Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "com.wilton.playground.user.service.impl.FriendshipSpecificationBuilderTest"`
Expected: Both tests PASS.

**Step 5: Run full test suite**

Run: `./gradlew test`
Expected: All tests pass.

**Step 6: Commit**

```
feat: exclude BLOCKED from default friendship queries

The friendships query now excludes BLOCKED status by default.
BLOCKED friendships only appear when explicitly filtering with
status: BLOCKED (for the "manage blocked users" screen).
```

---

### Task 3: Exclude BLOCKED from User.friendship batch mapping

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/impl/FriendshipServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/user/service/FriendshipService.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/FriendController.java`
- Modify: `src/main/java/com/wilton/playground/user/repository/FriendshipRepository.java`

**Context:** The `User.friendship` field is resolved by `FriendController.friendship()` batch mapping (line 201-236). It calls `getFriendships(Set<String> userIds, ...)` which uses `findByRequesterIdAndAddresseeIdInOrAddresseeIdAndRequesterIdIn` — returns ALL statuses including BLOCKED. Need to add a status exclusion.

**Step 1: Write the failing test**

Add to `src/test/java/com/wilton/playground/user/service/impl/FriendshipServiceImplTest.java` a new `@Nested` class:

```java
@Nested
class GetFriendshipsForUsers {

    @Test
    void excludesBlockedFriendships() {
        PlaygroundPrincipal principal = createPrincipal("user-a");
        Friendship accepted = createFriendship("user-a", "user-b", FriendshipStatus.ACCEPTED);
        Friendship blocked = createFriendship("user-a", "user-c", FriendshipStatus.BLOCKED);

        Window<Friendship> window = Window.from(
                List.of(accepted), i -> ScrollPosition.offset(), false);

        when(friendshipRepository
                        .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                                eq("user-a"),
                                eq(Set.of("user-b", "user-c")),
                                eq(FriendshipStatus.BLOCKED),
                                eq("user-a"),
                                eq(Set.of("user-b", "user-c")),
                                eq(FriendshipStatus.BLOCKED),
                                any(),
                                any(),
                                any()))
                .thenReturn(window);

        Scrollable scrollable = new Scrollable(
                ScrollPosition.offset(), Limit.of(20), Sort.by("id"));

        Window<Friendship> result = friendshipService.getFriendships(
                Set.of("user-b", "user-c"), scrollable, principal);

        assertEquals(1, result.getContent().size());
        assertEquals(FriendshipStatus.ACCEPTED,
                result.getContent().get(0).getFriendshipStatus());
    }
}
```

You'll need to add these imports at the top:
```java
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import com.wilton.playground.common.domain.Scrollable;
```

**Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.user.service.impl.FriendshipServiceImplTest.GetFriendshipsForUsers"`
Expected: FAIL — the repository method doesn't exist yet.

**Step 3: Implement the change**

1. Add to `FriendshipRepository`:
```java
Window<Friendship> findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
        String requesterId, Set<String> addresseeIds, FriendshipStatus excludeStatus1,
        String addresseeId, Set<String> requesterIds, FriendshipStatus excludeStatus2,
        ScrollPosition position, Limit limit, Sort sort);
```

2. Update `FriendshipServiceImpl.getFriendships(Set<String>, ...)`:
```java
@Override
@Transactional(readOnly = true)
public Window<Friendship> getFriendships(
        Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal) {
    return friendshipRepository
            .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                    principal.id(), userIds, FriendshipStatus.BLOCKED,
                    principal.id(), userIds, FriendshipStatus.BLOCKED,
                    scrollable.position(), scrollable.limit(), scrollable.sort());
}
```

**Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "com.wilton.playground.user.service.impl.FriendshipServiceImplTest"`
Expected: All tests PASS.

**Step 5: Run full test suite**

Run: `./gradlew test`
Expected: All tests pass.

**Step 6: Commit**

```
feat: exclude BLOCKED from User.friendship batch resolution

The User.friendship field no longer resolves to BLOCKED friendships,
preventing blocked user identity from leaking through profile views.
```

---

### Task 4: Add Player anonymization to statistics

**Files:**
- Modify: `src/main/java/com/wilton/playground/statistic/controller/AbstractStatisticController.java`
- Modify: `src/main/java/com/wilton/playground/statistic/controller/BasketballBoxScoreController.java`
- Test: `src/test/java/com/wilton/playground/statistic/controller/BasketballBoxScoreControllerTest.java` (create)

**Context:** `AbstractStatisticController.batchMapPlayer()` resolves `Player` objects for box scores. Currently returns full player data without blocking checks. Need to add `BlockedUserContext` and apply `withFieldsRedacted()` for blocked players — identical pattern to `GameParticipantController.player()` (lines 493-502).

**Step 1: Write the failing test**

Create `src/test/java/com/wilton/playground/statistic/controller/BasketballBoxScoreControllerTest.java` with a test for the player batch mapping blocking behavior. Since `batchMapPlayer` is protected in the abstract class, test through the `BasketballBoxScoreController.player()` batch mapping.

Alternatively, test the `AbstractStatisticController.batchMapPlayer` behavior by creating a test that calls the method via reflection or a test subclass. The simplest approach: create a minimal test subclass.

```java
package com.wilton.playground.statistic.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class AbstractStatisticControllerTest {

    @Mock
    private PlayerService playerService;

    @Mock
    private GameService gameService;

    @Mock
    private ConversionService conversionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    private TestStatisticController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new TestStatisticController(playerService, gameService, conversionService, blockedUserContext);
    }

    @Nested
    class BatchMapPlayerBlocking {

        @Test
        void blockedPlayer_fieldsRedacted() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Player blockedPlayer = createPlayer(1L, "blocked-user");
            PlayerGraphQLDto fullDto = createPlayerDto(1L, "blocked-user", "John", "Doe");

            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(blockedPlayer), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(blockedPlayer, PlayerGraphQLDto.class)).thenReturn(fullDto);
            when(blockedUserContext.isBlocked("viewer", "blocked-user")).thenReturn(true);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), principal);

            PlayerGraphQLDto player = result.get(scoreDto);
            assertNotNull(player);
            assertEquals(1L, player.getId());
            assertNull(player.getFirstName());
            assertNull(player.getLastName());
            assertNull(player.getUserId());
        }

        @Test
        void nonBlockedPlayer_fieldsPreserved() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Player normalPlayer = createPlayer(2L, "friend-user");
            PlayerGraphQLDto fullDto = createPlayerDto(2L, "friend-user", "Jane", "Smith");

            TestStatisticDto scoreDto = new TestStatisticDto(2L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(normalPlayer), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(normalPlayer, PlayerGraphQLDto.class)).thenReturn(fullDto);
            when(blockedUserContext.isBlocked("viewer", "friend-user")).thenReturn(false);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), principal);

            PlayerGraphQLDto player = result.get(scoreDto);
            assertNotNull(player);
            assertEquals("Jane", player.getFirstName());
            assertEquals("Smith", player.getLastName());
        }

        @Test
        void anonymousPrincipal_noRedaction() {
            Player player = createPlayer(1L, "some-user");
            PlayerGraphQLDto fullDto = createPlayerDto(1L, "some-user", "John", "Doe");

            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(player), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(fullDto);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), null);

            PlayerGraphQLDto resultDto = result.get(scoreDto);
            assertEquals("John", resultDto.getFirstName());
        }
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId, "testuser", "test@example.com", "Test", "User", "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")), Locale.US);
    }

    private Player createPlayer(Long id, String userId) {
        Player player = new Player();
        player.setId(id);
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        player.setPlaygroundUser(user);
        player.setFirstName("Test");
        player.setLastName("Player");
        return player;
    }

    private PlayerGraphQLDto createPlayerDto(Long id, String userId, String firstName, String lastName) {
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(id);
        dto.setUserId(userId);
        dto.setFirstName(firstName);
        dto.setLastName(lastName);
        return dto;
    }

    // Test subclass to expose protected method
    static class TestStatisticController extends AbstractStatisticController {
        TestStatisticController(
                PlayerService playerService,
                GameService gameService,
                ConversionService conversionService,
                BlockedUserContext blockedUserContext) {
            super(playerService, gameService, conversionService, blockedUserContext);
        }

        <T extends AbstractStatisticGraphQLDto> Map<T, PlayerGraphQLDto> exposedBatchMapPlayer(
                List<T> scoreDtos, PlaygroundPrincipal principal) {
            return batchMapPlayer(scoreDtos, principal);
        }
    }

    // Minimal test DTO
    static class TestStatisticDto extends AbstractStatisticGraphQLDto {
        TestStatisticDto(Long playerId, Long gameId) {
            setPlayerId(playerId);
            setGameId(gameId);
        }
    }
}
```

**Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.statistic.controller.AbstractStatisticControllerTest"`
Expected: Compilation error — `AbstractStatisticController` constructor doesn't accept `BlockedUserContext` yet.

**Step 3: Implement the change**

1. Modify `AbstractStatisticController`:

```java
// Add field:
protected final BlockedUserContext blockedUserContext;

// Update constructor:
protected AbstractStatisticController(
        PlayerService playerService,
        GameService gameService,
        ConversionService conversionService,
        BlockedUserContext blockedUserContext) {
    this.playerService = playerService;
    this.gameService = gameService;
    this.conversionService = conversionService;
    this.blockedUserContext = blockedUserContext;
}

// Add blocking check at the end of batchMapPlayer, before `return response`:
if (principal != null) {
    response.replaceAll((key, player) -> {
        if (player != null
                && player.getUserId() != null
                && blockedUserContext.isBlocked(principal.id(), player.getUserId())) {
            return player.withFieldsRedacted();
        }
        return player;
    });
}
return response;
```

2. Update `BasketballBoxScoreController` constructor to pass `BlockedUserContext`:

```java
@Autowired
public BasketballBoxScoreController(
        BasketballBoxScoreService basketballBoxScoreService,
        PlayerService playerService,
        GameService gameService,
        ConversionService conversionService,
        BlockedUserContext blockedUserContext) {
    super(playerService, gameService, conversionService, blockedUserContext);
    this.basketballBoxScoreService = basketballBoxScoreService;
}
```

**Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "com.wilton.playground.statistic.controller.AbstractStatisticControllerTest"`
Expected: All 3 tests PASS.

**Step 5: Run full test suite**

Run: `./gradlew test`
Expected: All tests pass. Check for compilation errors in any other controller that extends `AbstractStatisticController`.

**Step 6: Commit**

```
feat: add Player anonymization to statistics resolution

Box score player batch mapping now anonymizes blocked players'
identifying fields, matching the existing game participant pattern.
Stat data remains fully visible.
```

---

### Task 5: Update authorization.md

**Files:**
- Modify: `docs/authorization.md`

**Step 1: Update Statistics section (line 349-351)**

Change from:
```markdown
**`basketballBoxScores(input)`** — Box score queries
- **Behavior:** **No blocking check.** All matching box scores are returned. The nested `Player` on each box score is **not** anonymized at this level.
```

To:
```markdown
**`basketballBoxScores(input)`** — Box score queries
- **Behavior:** All matching box scores are returned. The nested `Player` on each box score is **anonymized** — blocked players' identifying fields are nulled (same pattern as game participants). Stat data remains fully visible.
```

**Step 2: Update Notifications section (line 395-396)**

Change from:
```markdown
**`notifications`** — User notifications
- **Behavior:** **No blocking check.** Notifications from blocked users (e.g., past friend requests) remain visible.
```

To:
```markdown
**`notifications`** — User notifications
- **Behavior:** **Hidden** — notifications referencing blocked users (friend request received/accepted) are silently excluded. Game started notifications are unaffected (no user reference).
```

**Step 3: Update Friendship Filters section (line 271-274)**

Add after the existing filter description:
```markdown
**Default behavior:** When no `status` filter is provided, `BLOCKED` friendships are excluded. To view blocked users, explicitly filter with `status: BLOCKED`.
```

**Step 4: Update Friendships query behavior (line 382)**

Change from:
```markdown
**`friendships(filter)`** — Query friendships
- **Behavior:** Returns BLOCKED friendships when filtering by `status: BLOCKED`. The blocked user's information is visible in the friendship record.
```

To:
```markdown
**`friendships(filter)`** — Query friendships
- **Behavior:** **Excludes BLOCKED by default.** Only returns BLOCKED friendships when explicitly filtering by `status: BLOCKED` (for the "manage blocked users" settings screen). When viewing blocked users, their information is visible in the friendship record.
```

**Step 5: Update Blocking Summary Table (lines 436-459)**

Update the `basketballBoxScores` row:
```markdown
| `basketballBoxScores` | **Anonymized** — blocked players with null identifying fields; stat data visible |
```

Update the `notifications` row (currently not in the table — exists only as the section above):
```markdown
| `notifications` | **Hidden** — notifications from blocked users filtered out |
```

Update the `friendships(...)` row (currently implicit):
```markdown
| `friendships(...)` | **Filtered** — BLOCKED excluded by default; only returned when filtering `status: BLOCKED` |
```

**Step 6: Commit**

```
docs: update authorization.md with blocking consistency changes

Updates statistics, notifications, and friendships sections to reflect
new blocking enforcement behavior.
```

---

### Task 6: Format and verify

**Step 1: Format code**

Run: `./gradlew spotlessApply`

**Step 2: Run full test suite**

Run: `./gradlew test`
Expected: All tests pass.

**Step 3: Commit any formatting changes**

```
style: apply Spotless formatting
```
