# PlaygroundUser ID Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:subagent-driven-development` (recommended) or `superpowers:executing-plans` to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrate `playground_user.id` from the Keycloak JWT `sub` (TEXT) to a BIGINT surrogate PK, and promote the Keycloak sub to a separate `keycloak_sub` unique column. Decouples domain identity from the OIDC provider, unifies all PK types across the schema, and lays the foundation for future placeholder users without changing behavior in this migration.

**Architecture:**
- `PlaygroundUser` becomes a sequence-generated `Long` PK identity; `keycloak_sub` is a new `VARCHAR UNIQUE NOT NULL` column that the JWT auth converter looks up on every request (creating the user on first login, as today).
- The public notion of "a user's ID" throughout Java code (services, controllers, events, principal, audit fields) is now the internal `Long`. The Keycloak `sub` never leaks past the security layer.
- At the Cerbos boundary, `Long` user IDs are stringified to match Cerbos's string-valued attribute model. Cerbos policy YAML is unchanged — the values flowing through are still opaque strings to policies.
- `ResourceMetadata.owner_entity_id` becomes `BIGINT` since all three owner types (USER, GAME, CHAT_MESSAGE) now have BIGINT primary keys.
- The Flyway V1 migration is edited in place per the project convention (nothing is deployed, breaking changes are expected).

**Tech Stack:** Spring Boot 4.0.3, Java 25, Spring Data JPA, PostgreSQL 18 + Flyway, Spring GraphQL, Cerbos 0.50, JUnit 5, Testcontainers.

**Out of scope (explicitly NOT part of this migration):**
- Placeholder users with nullable `keycloak_sub` — this migration leaves `keycloak_sub` as `NOT NULL`.
- `is_placeholder` / `placeholder_league_id` columns — part of the leagues feature.
- Merging two PlaygroundUser rows (claim flow) — requires placeholder support.
- Any schema change outside the scope of swapping user-ID types.
- Any GraphQL API change beyond what's mechanically required (no field additions, no new queries).

**Branch strategy:** This migration is atomic — the codebase will not compile between Phase 1 and the end of Phase 10. Do the work on a feature branch and commit frequently with WIP markers. Run the full verification loop (Phase 11) before pushing. Treat each task's commit as a WIP checkpoint, not a shippable unit.

---

## Key Decisions

1. **Principal.id type:** `PlaygroundPrincipal.id` becomes `Long`. Anything that needs the Keycloak `sub` (nothing currently outside the JWT converter) must call `Jwt::getSubject` directly.
2. **Audit fields:** `AbstractAuditingEntity.createdBy` / `lastModifiedBy` become `Long`. DB columns become `BIGINT`. `SpringSecurityAuditorAware` becomes `AuditorAware<Long>`.
3. **JWT converter lookup:** On every request, the converter calls `PlaygroundUserService.getByKeycloakSub(sub)` (new method). On miss, it provisions a new user with `createUser(jwt)` which now sets `keycloakSub` (not `id`) and lets the sequence assign the id.
4. **Cerbos boundary:** `ResourceAttributeEnrichers` factory methods change their user-ID parameter types from `String` / `List<String>` to `Long` / `List<Long>`. A single private `Long.toString()` conversion happens inside each enricher when building `PermissionAttribute.stringValue(...)`. All Cerbos policy YAML stays byte-for-byte identical.
5. **GraphQL schema:** No `.graphqls` file changes. All entity IDs use the `ID!` scalar — it's up to the implementation to decide the backing type. Spring GraphQL's argument binding auto-coerces `ID` strings to `Long` in Java input DTOs. Output converters call `Long.toString(id)` at the serialization boundary, same as the existing `Game.id` pattern.
6. **Test helpers:** `authenticatedTester(String keycloakSub, String username)` keeps a `String` parameter (it's still a JWT `sub`) but the parameter is renamed for clarity. A new helper `getCurrentUserId(HttpGraphQlTester)` fetches the internal `Long` id for use in GraphQL calls that now require it.
7. **`ResourceMetadata.owner_entity_id`:** `VARCHAR` → `BIGINT` / `String` → `Long`. All owner types (USER, GAME, CHAT_MESSAGE) now have `Long` primary keys, so the polymorphic owner field can share a unified type.
8. **Flyway:** Per `CLAUDE.md`, edit `V1__initial_schema.sql` in place. Do not create V2.

---

## File Structure

### New files
- `src/main/java/com/wilton/playground/user/repository/PlaygroundUserRepository.java` — add `findByKeycloakSub`, update `JpaRepository<PlaygroundUser, Long>`, update all signatures.
- `.claudedoc/0099-user-id-migration/user-id-migration-plan.md` — this file.

### Heavily modified
- `src/main/resources/db/migration/V1__initial_schema.sql` — change all `user_id` / `follower_id` / `following_id` / `inviter_id` / `invitee_id` / `sender_id` / `blocker_id` / `blocked_id` / `requester_id` / `target_id` columns from `TEXT` to `BIGINT`; change `created_by` / `last_modified_by` everywhere from `TEXT` to `BIGINT`; change `playground_user.id` to `BIGINT` + sequence + add `keycloak_sub TEXT UNIQUE NOT NULL`; change `resource_metadata.owner_entity_id` from `TEXT` to `BIGINT`.
- `src/main/java/com/wilton/playground/common/domain/AbstractAuditingEntity.java` — `createdBy`/`lastModifiedBy` become `Long`.
- `src/main/java/com/wilton/playground/common/security/PlaygroundPrincipal.java` — `id` becomes `Long`.
- `src/main/java/com/wilton/playground/common/security/SecurityUtil.java` — rename `getPrincipalSubject` → `getPrincipalUserId`, return type `Optional<Long>`; anonymous/system principal use sentinel `Long`s (`-1L` and `-2L` respectively, defined as constants in `SecurityConstants`).
- `src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java` — all user-ID params become `Long` / `List<Long>`.
- `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java` — add `keycloakSub` field, swap id type.
- `src/main/java/com/wilton/playground/user/repository/PlaygroundUserRepository.java` — see above.
- `src/main/java/com/wilton/playground/user/service/PlaygroundUserService.java` + impl — rename `createUser` body, add `getByKeycloakSub`, update all signatures.
- `src/main/java/com/wilton/playground/configuration/security/PlaygroundPrincipalJwtAuthenticationConverter.java` — look up by `keycloakSub`, set principal id to `playgroundUser.getId()`.
- `src/main/java/com/wilton/playground/resource/domain/ResourceMetadata.java` — `ownerEntityId` becomes `Long`; column `BIGINT`.

### Also heavily modified (found via code review)
- `src/main/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptor.java` — `MDC.put("userId", pp.id())` and `WebSocketSessionRegistry` calls pass `String`; must `.toString()` the Long.
- `src/main/java/com/wilton/playground/configuration/graphql/WebSocketSessionRegistry.java` — internal maps keyed by user ID (`ConcurrentHashMap<String, Set<String>>`) must become `Long`-keyed.
- `src/main/java/com/wilton/playground/notification/service/impl/ChatEventPublisherImpl.java` — `Map<String, Sinks.Many<ChatEvent>>` keyed by user ID string → `Map<Long, ...>`.
- `src/main/java/com/wilton/playground/notification/service/impl/NotificationEventPublisherImpl.java` — same Sinks map pattern → `Map<Long, ...>`.
- `src/main/java/com/wilton/playground/notification/service/dto/event/NotificationEvent.java` — `userId` field `String` → `Long`.
- `src/main/java/com/wilton/playground/common/api/HasUserGraphQLDto.java` — `getUserId()` return type `String` → `Long`.
- `src/main/java/com/wilton/playground/user/service/BlockedUserContextImpl.java` — `String principalId` → `Long`, `Set<String>` → `Set<Long>`.
- `src/main/java/com/wilton/playground/common/security/EmptyBlockedUserContext.java` — same.
- `src/main/java/com/wilton/playground/core/service/dto/event/GameStartedNotificationEvent.java` — `List<String> recipientIds` → `List<Long>`.
- `src/main/java/com/wilton/playground/notification/service/dto/CreateNotificationRequest.java` — `recipientId: String` → `Long`.
- `src/main/java/com/wilton/playground/user/service/impl/dto/AcceptAllFollowRequestsEvent.java` — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/user/service/BulkFollowPublisher.java` + impl — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/notification/service/dto/event/ChatRoomMemberRemovedEvent.java` — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/notification/controller/dto/event/ChatRoomMemberRemovedEventGraphQLDto.java` — same.
- Notification input DTOs: `CreateDirectMessageInputGraphQLDto`, `CreateGroupChatInputGraphQLDto`, `AddChatRoomMemberInputGraphQLDto`, `RemoveChatRoomMemberInputGraphQLDto`, `UpdateChatRoomMemberRoleInputGraphQLDto`, `RemoveChatRoomMemberResponseGraphQLDto` — all `String userId` → `Long`.
- `src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationsInputGraphQLDto.java` — `List<String> userIds` → `List<Long>`.
- `src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationItemResultGraphQLDto.java` — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/core/service/dto/SendGameInvitationsServiceResult.java` — same.
- Custom exceptions: `AlreadyInvitedException`, `AlreadyParticipantException`, `UserNotFoundError` — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/core/repository/GameMediaRepository.java` — `String userId` params → `Long`.
- `src/main/java/com/wilton/playground/core/service/LinkSubmissionRateLimiter.java` + impl — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/notification/repository/DirectMessageChatRoomRepository.java` — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/notification/repository/ChatRoomRepository.java` — `String userId` → `Long`.
- `src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java` — `principal.id()` used as native query parameter; works after type change but listed for completeness.

### Mechanically updated (param/field types only)
All repositories in section B of the scope inventory, all services in section C, all events in section J, all GraphQL input DTOs in section J, all test helpers in section I, and the ~289 test files that use `authenticatedTester`.

---

## Phase 1: Security & auditing foundation

Start from the widest-blast-radius types. The build will not compile after any of these steps; work through to the end of Phase 2 before attempting `./gradlew compileJava`.

### Task 1: Add sentinel principal ID constants

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/security/SecurityConstants.java`

- [ ] **Step 1:** Add two `public static final Long` constants for the sentinel principals that currently use the strings `"anonymous"` and `"SYSTEM"`:

```java
public static final Long ANONYMOUS_USER_ID = -1L;
public static final Long SYSTEM_USER_ID = -2L;
```

Both values are outside the sequence range (sequences start at 1) and encode the semantic distinction Cerbos policies care about via roles, not by id.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/common/security/SecurityConstants.java
git commit -m "feat(security): add sentinel user ID constants for anonymous/system principals"
```

### Task 2: Change `PlaygroundPrincipal.id` to `Long`

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/security/PlaygroundPrincipal.java`

- [ ] **Step 1:** Replace the record definition entirely:

```java
package com.wilton.playground.common.security;

import java.util.Locale;
import java.util.Set;
import org.springframework.security.core.GrantedAuthority;

public record PlaygroundPrincipal(
        Long id,
        String username,
        String email,
        String firstName,
        String lastName,
        String displayName,
        Set<GrantedAuthority> authorities,
        Locale locale) {}
```

Remove the `// sub of the JWT token` comment — the id is no longer the sub.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/common/security/PlaygroundPrincipal.java
git commit -m "feat(security): PlaygroundPrincipal.id is now Long (internal PK, not JWT sub)"
```

### Task 3: Update `SecurityUtil` principal-id accessors and system/anonymous factories

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/security/SecurityUtil.java`

- [ ] **Step 1:** Rename `getPrincipalSubject` → `getPrincipalUserId` and change return type:

```java
public static Optional<Long> getPrincipalUserId() {
    return getPrincipal().map(PlaygroundPrincipal::id);
}
```

- [ ] **Step 2:** Update `getAnonymousUser()` to use `SecurityConstants.ANONYMOUS_USER_ID`:

```java
public static PlaygroundPrincipal getAnonymousUser() {
    return new PlaygroundPrincipal(
            SecurityConstants.ANONYMOUS_USER_ID,
            "",
            "",
            "",
            "",
            "",
            Collections.singleton(new SimpleGrantedAuthority(ROLE_ANONYMOUS)),
            Locale.US);
}
```

- [ ] **Step 3:** Update `getSystemUser()` identically with `SYSTEM_USER_ID`.

- [ ] **Step 4:** Update `convertPlaygroundUserToPermissionPrincipal(PlaygroundPrincipal)` so the empty-principal branch uses `""` (still an empty string — Cerbos treats empty as "no id") and the populated branch stringifies the Long:

```java
return PermissionPrincipal.builder()
        .id(playgroundPrincipal.id() == null ? "" : playgroundPrincipal.id().toString())
        .roles(playgroundPrincipal.authorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(authority -> authority.replaceFirst(ROLE_PREFIX, ""))
                .map(String::toLowerCase)
                .collect(Collectors.toSet()))
        .build();
```

- [ ] **Step 5:** Update `buildPrincipalWithBlockedIds(PlaygroundPrincipal, Set<String>)` → `buildPrincipalWithBlockedIds(PlaygroundPrincipal, Set<Long>)`. Inside, change `.map(PermissionAttribute::stringValue)` to `.map(id -> PermissionAttribute.stringValue(id.toString()))`.

- [ ] **Step 6:** Commit.

```bash
git add src/main/java/com/wilton/playground/common/security/SecurityUtil.java
git commit -m "feat(security): migrate SecurityUtil principal-id accessors to Long"
```

### Task 4: Migrate `AbstractAuditingEntity` audit fields to `Long`

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/domain/AbstractAuditingEntity.java`

- [ ] **Step 1:** Change `createdBy` / `lastModifiedBy` field types and getter/setter signatures from `String` to `Long`. Full replacement:

```java
package com.wilton.playground.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class AbstractAuditingEntity<T> extends AbstractTimestampEntity<T> {

    @CreatedBy
    @Column(name = "created_by")
    private Long createdBy;

    @LastModifiedBy
    @Column(name = "last_modified_by")
    private Long lastModifiedBy;

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getLastModifiedBy() {
        return lastModifiedBy;
    }

    public void setLastModifiedBy(Long lastModifiedBy) {
        this.lastModifiedBy = lastModifiedBy;
    }
}
```

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/common/domain/AbstractAuditingEntity.java
git commit -m "feat(auditing): AbstractAuditingEntity createdBy/lastModifiedBy become Long"
```

### Task 5: Update `SpringSecurityAuditorAware` to `AuditorAware<Long>`

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/domain/SpringSecurityAuditorAware.java`

- [ ] **Step 1:** Change the class to `implements AuditorAware<Long>`, change `getCurrentAuditor()` return type to `Optional<Long>`, and have it return `SecurityUtil.getPrincipalUserId()` (the new method name).

```java
package com.wilton.playground.common.domain;

import com.wilton.playground.common.security.SecurityUtil;
import java.util.Optional;
import org.springframework.data.domain.AuditorAware;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;

@Component
public class SpringSecurityAuditorAware implements AuditorAware<Long> {
    @Override
    @NonNull
    public Optional<Long> getCurrentAuditor() {
        return SecurityUtil.getPrincipalUserId();
    }
}
```

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/common/domain/SpringSecurityAuditorAware.java
git commit -m "feat(auditing): SpringSecurityAuditorAware returns Long user ID"
```

---

## Phase 2: PlaygroundUser entity, repository, service, JWT converter

### Task 6: Add sequence + update `PlaygroundUser` entity

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java`

- [ ] **Step 1:** Replace the class to use sequence-generated `Long` id, add `keycloakSub`, drop the String-id comment:

```java
package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import com.wilton.playground.common.domain.LocaleAttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.util.Locale;

@Entity
@Table(
        name = "playground_user",
        uniqueConstraints = {
            @UniqueConstraint(columnNames = {"username"}),
            @UniqueConstraint(columnNames = {"keycloak_sub"})
        })
public class PlaygroundUser extends AbstractTimestampEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "playground_user_seq_gen")
    @SequenceGenerator(name = "playground_user_seq_gen", sequenceName = "playground_user_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "keycloak_sub")
    private String keycloakSub;

    @Column(name = "username")
    private String username;

    @Column(name = "email")
    private String email;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    @Column(name = "display_name")
    private String displayName;

    @Column(name = "biography")
    private String biography;

    @NotNull
    @Column(name = "locale")
    @Convert(converter = LocaleAttributeConverter.class)
    private Locale locale = Locale.US;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getKeycloakSub() {
        return keycloakSub;
    }

    public void setKeycloakSub(String keycloakSub) {
        this.keycloakSub = keycloakSub;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getBiography() {
        return biography;
    }

    public void setBiography(String biography) {
        this.biography = biography;
    }

    public Locale getLocale() {
        return locale;
    }

    public void setLocale(Locale locale) {
        this.locale = locale;
    }
}
```

Note: `PlaygroundUser` still extends `AbstractTimestampEntity` (not `AbstractAuditingEntity`), same as today — only the generic type changes from `<String>` to `<Long>`. Users have no `createdBy`/`lastModifiedBy` columns because the concept is self-referential (a user can't audit their own creation before they exist). Do not add audit columns to `playground_user` in the Flyway DDL.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java
git commit -m "feat(user): PlaygroundUser uses sequence-generated Long PK + keycloak_sub column"
```

### Task 7: Update `PlaygroundUserRepository`

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/repository/PlaygroundUserRepository.java`

- [ ] **Step 1:** Rewrite:

```java
package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, Long> {
    Optional<PlaygroundUser> findByUsername(String username);

    Optional<PlaygroundUser> findByKeycloakSub(String keycloakSub);

    Window<PlaygroundUser> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    /**
     * Returns the user IDs associated with the given player IDs by joining the player table.
     * Uses native SQL to avoid a cross-module JPQL entity reference from the user module to the
     * core module's Player entity.
     */
    @Query(
            value =
                    "SELECT u.id FROM playground_user u INNER JOIN player p ON p.user_id = u.id WHERE p.id IN :playerIds",
            nativeQuery = true)
    List<Long> findUserIdsByPlayerIds(@Param("playerIds") Collection<Long> playerIds);
}
```

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/repository/PlaygroundUserRepository.java
git commit -m "feat(user): PlaygroundUserRepository uses Long ID + findByKeycloakSub"
```

### Task 8: Update `PlaygroundUserService` interface + impl

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/PlaygroundUserService.java`
- Modify: `src/main/java/com/wilton/playground/user/service/impl/PlaygroundUserServiceImpl.java`

- [ ] **Step 1:** In the interface, update all `String id` parameters to `Long id`, `Collection<String> ids` to `Collection<Long> ids`, and add `getByKeycloakSub`:

```java
Optional<PlaygroundUser> getUser(Long id, PlaygroundPrincipal principal);

Optional<PlaygroundUser> getByKeycloakSub(String keycloakSub);

PlaygroundUser getUserStrict(Long id, PlaygroundPrincipal principal);

Window<PlaygroundUser> getUsers(Collection<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);
```

Keep `getUserByUsername` and `createUser(Jwt)` signatures the same.

- [ ] **Step 2:** In the impl, update method bodies:

```java
@Override
@Transactional(readOnly = true)
public Optional<PlaygroundUser> getUser(Long id, PlaygroundPrincipal principal) {
    return playgroundUserRepository.findById(id);
}

@Override
@Transactional(readOnly = true)
public Optional<PlaygroundUser> getByKeycloakSub(String keycloakSub) {
    return playgroundUserRepository.findByKeycloakSub(keycloakSub);
}

@Override
@Transactional(readOnly = true)
public PlaygroundUser getUserStrict(Long id, PlaygroundPrincipal principal) {
    return getUser(id, principal)
            .orElseThrow(() -> new ResourceNotFoundException("user", "id", id.toString()));
}

@Override
@Transactional(readOnly = true)
public Window<PlaygroundUser> getUsers(
        Collection<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
    return playgroundUserRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
}
```

- [ ] **Step 3:** Rewrite `createUser(Jwt jwt)` to set `keycloakSub` (not id) and rely on the sequence to assign the id:

```java
@Override
@Transactional
public PlaygroundUser createUser(Jwt jwt) {
    PlaygroundUser playgroundUser = new PlaygroundUser();
    playgroundUser.setKeycloakSub(jwt.getSubject());
    playgroundUser.setUsername(SecurityUtil.getPrincipalUsername(jwt));
    playgroundUser.setEmail(SecurityUtil.getPrincipalEmail(jwt));
    playgroundUser.setFirstName(SecurityUtil.getPrincipalFirstName(jwt));
    playgroundUser.setLastName(SecurityUtil.getPrincipalLastName(jwt));
    playgroundUser.setDisplayName(playgroundUser.getUsername());

    PlaygroundUser saved = playgroundUserRepository.save(playgroundUser);
    eventPublisher.publishEvent(new UserCreatedApplicationEvent(saved.getId()));
    return saved;
}
```

`UserCreatedApplicationEvent` now carries a `Long` — see Task 23.

- [ ] **Step 4:** Update `searchUsers` to reflect `Long` user IDs. The relevant changes:
  - `String currentUserId = principal != null ? principal.id() : "";` → `Long currentUserId = principal != null ? principal.id() : null;`
  - `Set<String> blockedIds` → `Set<Long> blockedIds` (source method signature changes via `BlockedUserContext.getBlockedUserIds()` — see Task 11).
  - `List<String> excludedUserIds` → `List<Long> excludedUserIds`.
  - The native SQL parameter binding `parameter("currentUserId", currentUserId)` already works with a `Long` (Hibernate binds it). `parameter("excludedUserIds", excludedUserIds)` also works with a `List<Long>`.
  - `USER_SEARCH_KEYSET` column def: change `.column("id", String.class)` → `.column("id", Long.class)`.
  - The `UserSearchResult` record field `id` changes from `String` to `Long` — update its file (search for `UserSearchResult.java` under `user/service/dto/`).
  - `Map<String, PlaygroundUser>` → `Map<Long, PlaygroundUser>`.
  - `List<String> userIds = searchResults.stream().map(UserSearchResult::id).toList();` remains structurally the same, just with `Long`.

- [ ] **Step 5:** Update `updateUser` so `findById(principal.id())` continues to work (it does; `principal.id()` is now `Long` and `findById` accepts `Long`). The `ResourceNotFoundException` constructor argument for the id becomes `principal.id().toString()`.

- [ ] **Step 6:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/service/PlaygroundUserService.java \
        src/main/java/com/wilton/playground/user/service/impl/PlaygroundUserServiceImpl.java \
        src/main/java/com/wilton/playground/user/service/dto/UserSearchResult.java
git commit -m "feat(user): PlaygroundUserService uses Long IDs; add getByKeycloakSub"
```

### Task 9: Update JWT auth converter

**Files:**
- Modify: `src/main/java/com/wilton/playground/configuration/security/PlaygroundPrincipalJwtAuthenticationConverter.java`

- [ ] **Step 1:** Replace the body of `convert`:

```java
@Override
public AbstractAuthenticationToken convert(Jwt source) {
    PlaygroundUser playgroundUser = playgroundUserService
            .getByKeycloakSub(source.getSubject())
            .orElseGet(() -> playgroundUserService.createUser(source));

    Set<GrantedAuthority> authorities = SecurityUtil.getPrincipalRoles(source).stream()
            .map(role -> new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + role.toUpperCase()))
            .collect(Collectors.toSet());

    authorities.add(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + USER_AUTHORITY));

    PlaygroundPrincipal principal = new PlaygroundPrincipal(
            playgroundUser.getId(),
            playgroundUser.getUsername(),
            playgroundUser.getEmail(),
            playgroundUser.getFirstName(),
            playgroundUser.getLastName(),
            playgroundUser.getDisplayName(),
            authorities,
            playgroundUser.getLocale());

    return new JwtAuthenticationToken(source, authorities, playgroundUser.getId().toString()) {
        @Override
        public Object getPrincipal() {
            return principal;
        }
    };
}
```

Note: `JwtAuthenticationToken`'s third constructor argument (`name`) must be a `String`, so `.toString()` is required there.

- [ ] **Step 2:** Delete the line comment `// ID is just the sub!` — obsolete.

- [ ] **Step 3:** Commit.

```bash
git add src/main/java/com/wilton/playground/configuration/security/PlaygroundPrincipalJwtAuthenticationConverter.java
git commit -m "feat(security): JWT converter looks up user by keycloak_sub, principal.id is DB PK"
```

---

## Phase 3: Flyway V1 DDL rewrite

### Task 10: Edit `V1__initial_schema.sql`

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`

This file is ~13,700 tokens. Make the edits in a single session with many `Edit` tool calls or one careful `Write` overwrite after re-reading. Every change below must land; none are optional.

- [ ] **Step 1:** Add a new sequence for `playground_user`. Insert after the existing sequences block (the CREATE SEQUENCE list near the top):

```sql
CREATE SEQUENCE playground_user_seq START WITH 1 INCREMENT BY 50 CACHE 50;
```

- [ ] **Step 2:** Rewrite the `playground_user` table. Replace the existing CREATE TABLE block (no `created_by`/`last_modified_by` columns — `PlaygroundUser` extends `AbstractTimestampEntity`, not `AbstractAuditingEntity`):

```sql
CREATE TABLE playground_user
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('playground_user_seq'),
    keycloak_sub       TEXT NOT NULL,
    first_name         TEXT,
    last_name          TEXT,
    display_name       TEXT,
    biography          TEXT,
    email              TEXT,
    username           TEXT,
    locale             TEXT NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT playground_user_username_uq UNIQUE (username),
    CONSTRAINT playground_user_keycloak_sub_uq UNIQUE (keycloak_sub)
);
```

- [ ] **Step 3:** Update every FK column that references `playground_user.id` from `TEXT` to `BIGINT`. The following columns must change type; use `Grep` with pattern `REFERENCES playground_user` on the file to enumerate, and compare to this list (from the scope inventory):

| Table | Column |
|---|---|
| `player` | `user_id` |
| `resource_metadata` | `user_id` |
| `game_media` | `user_id` |
| `game_member` | `user_id` |
| `game_invitation` | `inviter_id` |
| `game_invitation` | `invitee_id` |
| `chat_message` | `sender_id` |
| `chat_room_member` | `user_id` |
| `follow` | `follower_id` |
| `follow` | `following_id` |
| `follow_request` | `requester_id` |
| `follow_request` | `target_id` |
| `user_block` | `blocker_id` |
| `user_block` | `blocked_id` |
| `user_preferences` | `user_id` |
| `notification` | `user_id` |

For each of those columns, change the type from `TEXT` to `BIGINT` inline. FK constraints themselves don't need edits — PostgreSQL infers the type match.

- [ ] **Step 4:** Update every `created_by` and `last_modified_by` column in the entire file from `TEXT` to `BIGINT`. Do this by Grep of the file first to confirm you've found all of them, then apply the edit. Expected hits: every table that extends `AbstractAuditingEntity` in Java has both columns.

- [ ] **Step 5:** Update `resource_metadata.owner_entity_id` from `TEXT` to `BIGINT`. The existing index `resource_metadata_owner_idx ON (owner_type, owner_entity_id)` keeps working after the type change.

- [ ] **Step 6:** Re-read the whole file start-to-finish and confirm: no remaining `user_id TEXT` / `follower_id TEXT` / `created_by TEXT` / `owner_entity_id TEXT`. If you find any, fix them.

- [ ] **Step 7:** Commit.

```bash
git add src/main/resources/db/migration/V1__initial_schema.sql
git commit -m "feat(db): migrate playground_user PK to BIGINT + keycloak_sub; update all FKs and audit columns"
```

---

## Phase 4: Cerbos attribute enrichers

### Task 11: Update `BlockedUserContext` and all implementations to use `Set<Long>`

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/security/BlockedUserContext.java`
- Modify: `src/main/java/com/wilton/playground/user/service/BlockedUserContextImpl.java`
- Modify: `src/main/java/com/wilton/playground/common/security/EmptyBlockedUserContext.java`

- [ ] **Step 1:** In `BlockedUserContext` (interface):
  - `getBlockedUserIds()` return type: `Set<String>` → `Set<Long>`
  - `isBlocked(String userId)` → `isBlocked(Long userId)`
  - `Factory.create(String principalId)` → `Factory.create(Long principalId)`
  - `orEmpty` static helper: update parameter types if applicable

- [ ] **Step 2:** In `BlockedUserContextImpl`:
  - Field `String principalId` → `Long principalId`
  - Field `volatile Set<String> blockedUserIds` → `volatile Set<Long> blockedUserIds`
  - Constructor parameter `String` → `Long`
  - Internal `userBlockRepository` queries now pass `Long` params (matching Task 13)

- [ ] **Step 3:** In `EmptyBlockedUserContext`:
  - Return `Set<Long>` from `getBlockedUserIds()`
  - `isBlocked(Long)` returns `false`

- [ ] **Step 4:** Commit.

```bash
git add src/main/java/com/wilton/playground/common/security/BlockedUserContext.java \
        src/main/java/com/wilton/playground/common/security/EmptyBlockedUserContext.java \
        src/main/java/com/wilton/playground/user/service/BlockedUserContextImpl.java
git commit -m "feat(security): BlockedUserContext holds Long user IDs"
```

### Task 12: Migrate `ResourceAttributeEnrichers` factory signatures

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java`

- [ ] **Step 1:** Change every method that accepts `String` user IDs or `List<String>` user IDs to accept `Long` / `List<Long>`. Add an internal helper `toUserIdString(Long id)`:

```java
private static String toUserIdString(Long id) {
    return id == null ? null : id.toString();
}

public static PermissionAttribute toUserIdList(List<Long> userIds) {
    return PermissionAttribute.listValue(
            userIds.stream().map(id -> PermissionAttribute.stringValue(id.toString())).toList());
}
```

- [ ] **Step 2:** Update every factory: `playerUser(Long)`, `gameReadContext(Long, List<Long>, ...)`, `gameOwnership(Long, List<Long>)`, `participantGameContext(Long, List<Long>, ...)`, `individualParticipantContext(Long, List<Long>, ..., Long, ...)`, `teamInstanceContext(Long, List<Long>, ..., List<Long>, ...)`, `gameParticipants(List<Long>)`, `gameContext(Long, List<Long>, List<Long>)`, `teamMembers(List<Long>)`, `subjectUser(Long)`, `messageAuthor(Long)`, `gameMediaContext(Long, Long, List<Long>, List<Long>)`, `statisticContext(Long, List<Long>, List<Long>, String, String, Long)`, `chatRoomMembership(List<Long>, List<Long>, List<Long>)`.

Each one wraps with `PermissionAttribute.stringValue(id.toString())`. Example:

```java
public static ResourceAttributeEnricher gameOwnership(Long ownerUserId, List<Long> editorUserIds) {
    PermissionAttribute editors = toUserIdList(editorUserIds);
    return () -> Map.of(
            GAME_OWNER_ID,
            PermissionAttribute.stringValue(toUserIdString(ownerUserId)),
            GAME_EDITOR_IDS,
            editors);
}
```

For enrichers that treat a user-id parameter as nullable (e.g., `individualParticipantContext.participantUserId`, `statisticContext.targetPlayerUserId`), preserve the null-check and only put the attribute when non-null.

- [ ] **Step 3:** Update the generic helpers `chatRoomMemberList` and `gameMemberList` signatures — their `Function<M, String> userIdExtractor` becomes `Function<M, Long> userIdExtractor`.

- [ ] **Step 4:** Commit.

```bash
git add src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java
git commit -m "feat(cerbos): ResourceAttributeEnrichers factories accept Long user IDs"
```

---

## Phase 5: Repositories — mechanical String → Long parameter updates

### Task 13: Update follow/block/request repositories

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/repository/FollowRepository.java`
- Modify: `src/main/java/com/wilton/playground/user/repository/FollowRequestRepository.java`
- Modify: `src/main/java/com/wilton/playground/user/repository/UserBlockRepository.java`

- [ ] **Step 1:** In each file, change every parameter whose name is `followerId`, `followingId`, `requesterId`, `targetId`, `blockerId`, `blockedId`, or any `Set<String>` / `Collection<String>` of those IDs, from `String` to `Long`. Also change `Map<String, Long>` return types (if any) to `Map<Long, Long>`.

  Full list from the scope inventory — update each signature type-for-type:
  - `FollowRepository`: lines 18, 20, 23, 26, 28, 30, 33, 37, 41, 45, 48, 61 — all `String` user-ID params become `Long`.
  - `FollowRequestRepository`: lines 15, 17, 19, 21, 23, 26, 28, 30 — same.
  - `UserBlockRepository`: lines 13, 16, 20, 23 — same.

- [ ] **Step 2:** For `@Query` native SQL parameters, no SQL text changes — PostgreSQL handles `Long` binding on `BIGINT` columns natively. Only the `@Param` types change.

- [ ] **Step 3:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/repository/
git commit -m "refactor(user): follow/block/request repositories accept Long user IDs"
```

### Task 14: Update remaining repositories with user-ID params

**Files:**
- Modify: `src/main/java/com/wilton/playground/resource/repository/ResourceMetadataRepository.java`
- Modify: `src/main/java/com/wilton/playground/notification/repository/NotificationRepository.java`
- Modify: `src/main/java/com/wilton/playground/notification/repository/ChatRoomMemberRepository.java`
- Modify: `src/main/java/com/wilton/playground/notification/repository/DirectMessageChatRoomRepository.java`
- Modify: `src/main/java/com/wilton/playground/notification/repository/ChatRoomRepository.java`
- Modify: `src/main/java/com/wilton/playground/core/repository/GameMemberRepository.java`
- Modify: `src/main/java/com/wilton/playground/core/repository/GameMediaRepository.java`
- Modify: `src/main/java/com/wilton/playground/core/repository/TeamInstanceRepository.java`
- Modify: `src/main/java/com/wilton/playground/core/repository/IndividualParticipantRepository.java`
- Modify: `src/main/java/com/wilton/playground/user/repository/UserPreferencesRepository.java`

- [ ] **Step 1:** For each file, change every `String` user-ID parameter and every `String` return value (when it's a user ID) to `Long`. Specifically:
  - `ResourceMetadataRepository`: `String ownerEntityId` → `Long ownerEntityId` (and `Collection<String>` → `Collection<Long>`). Same for the `*In` variant.
  - `NotificationRepository`: `String userId` → `Long userId` on every method. `@Param("targetId") String` → `Long`, `@Param("requesterId") String` → `Long`.
  - `ChatRoomMemberRepository`: `String userId` → `Long userId`.
  - `GameMemberRepository`: `String userId` → `Long userId`.
  - `TeamInstanceRepository` line 105: `findUserIdsByGameId → Set<Long>`.
  - `IndividualParticipantRepository` line 35: same.
  - `UserPreferencesRepository`: `String userId` / `Collection<String>` → `Long` / `Collection<Long>`.
  - `DirectMessageChatRoomRepository`: `findByMembersUserId(String)` → `Long`. This is a derived query; the parameter type must match the entity field type (`ChatRoomMember.user.id` is now `Long`).
  - `ChatRoomRepository`: `findByMembersId_UserId(String)` → `Long`. Same.
  - `GameMediaRepository`: `findByAddedBy_IdAndGame_IdAndType(String)` → `Long`; also `countLinksPerGamePerUserSince(@Param("userId") String)` and `countLinksPerUserSince(@Param("userId") String)` → `Long`.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/resource/repository/ \
        src/main/java/com/wilton/playground/notification/repository/ \
        src/main/java/com/wilton/playground/core/repository/ \
        src/main/java/com/wilton/playground/user/repository/UserPreferencesRepository.java
git commit -m "refactor: remaining repositories accept/return Long user IDs"
```

---

## Phase 6: Services — mechanical String → Long parameter updates

### Task 15: Update `FollowService` + impl

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/FollowService.java`
- Modify: `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java`

- [ ] **Step 1:** Convert every `String` user-ID parameter / return value in the interface to `Long`:
  - `followUser(Long targetUserId, ...)`, `unfollowUser(Long, ...)`, `removeFollower(Long, ...)`
  - `getFollowers(Long userId, ...)`, `getFollowing(Long userId, ...)`
  - `countFollowers(Long userId)`, `countFollowing(Long userId)`
  - `batchCountFollowers(Set<Long>) → Map<Long, Long>`, `batchCountFollowing(Set<Long>) → Map<Long, Long>`
  - `isFollowing(Long, Long)`, `filterFollowing(Long, Set<Long>) → Set<Long>`, `filterFollowers(Long, Set<Long>) → Set<Long>`, `areMutualFollows(Long, Long)`
  - `blockUser(Long, ...)`, `unblockUser(Long, ...)`, `isEitherUserBlocked(Long, Long)`

- [ ] **Step 2:** Update the impl file to match. Internal logic stays identical — it's parameter-type churn only. Any `ResourceNotFoundException("user", "id", id)` constructors take the id as `.toString()`.

- [ ] **Step 3:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/service/FollowService.java \
        src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java
git commit -m "refactor(user): FollowService accepts Long user IDs"
```

### Task 16: Update remaining services with user-ID params

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/FollowRequestService.java` + impl
- Modify: `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java` + impl
- Modify: `src/main/java/com/wilton/playground/core/service/GameMemberService.java` + impl
- Modify: `src/main/java/com/wilton/playground/core/service/GameInvitationService.java` + impl
- Modify: `src/main/java/com/wilton/playground/core/service/GameMediaService.java` + impl
- Modify: `src/main/java/com/wilton/playground/core/service/GameParticipantUserIdResolver.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java` (grep for `String userId` / `principal.id()` usage and fix types)
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/PlayerServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/NotificationEventListener.java`
- Modify: `src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`
- Modify: `src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/ResolveUrlRateLimiterImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameMediaServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameInvitationServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameMemberServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/LinkSubmissionRateLimiter.java` + impl
- Modify: `src/main/java/com/wilton/playground/core/service/ResolveUrlRateLimiter.java`
- Modify: `src/main/java/com/wilton/playground/user/service/BulkFollowPublisher.java` + impl
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/ChatEventPublisherImpl.java`
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/NotificationEventPublisherImpl.java`
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptor.java`
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/WebSocketSessionRegistry.java`

- [ ] **Step 1:** In each file, replace every `String userId` / `String followerUserId` / etc. parameter with `Long userId` etc. Every `principal.id()` call returns `Long` now, so any code that stored it as a `String` variable becomes `Long`. Any exception constructor that took the id as a `String` gets `.toString()` appended.

  Service-by-service notes:
  - `GameParticipantUserIdResolver.resolveParticipantUserIds(Long gameId)` now returns `Set<Long>`.
  - `GameMediaService.endLivestreamByUserAndGame(Long userId, Long gameId)`.
  - `ResolveUrlRateLimiterImpl.checkRateLimit(Long userId)` — internal `Map<String, Bucket>` becomes `Map<Long, Bucket>` (or `ConcurrentMap<Long, ...>`).
  - `AbstractStatisticService` — update any user-ID-typed parameters and any internal maps keyed by user ID.
  - `ChatMessageServiceImpl` line 240 — the `message.getCreatedBy()` call now returns `Long`, so `messageAuthor(...)` receives `Long` (matches Task 12).
  - `ResourceServiceImpl` line 56 — the Cerbos attribute map `Map.of("owner", PermissionAttribute.stringValue(resourceMetadata.getCreatedBy()))` becomes `stringValue(resourceMetadata.getCreatedBy().toString())`.
  - `ResourceServiceImpl` lines 81/85 — `resourceMetadata.setOwnerEntityId(request.ownerEntityId())` — the request DTO now has `Long ownerEntityId` (see Task 22 for DTO change).
  - `PlaygroundUserServiceImpl.searchUsers` — already covered in Task 8.
  - `FollowingActivityFeedServiceImpl` — `.parameter("userId", principal.id())` in native queries; works automatically since Hibernate binds `Long` to `BIGINT`.
  - `LinkSubmissionRateLimiter` (interface): `checkRateLimit(String userId, Long gameId)` → `checkRateLimit(Long userId, Long gameId)`. Update impl's `ConcurrentHashMap<String, ...>` → `ConcurrentHashMap<Long, ...>`.
  - `ResolveUrlRateLimiter` (interface): `checkRateLimit(String userId)` → `checkRateLimit(Long userId)`.
  - `BulkFollowPublisher` (interface): `acceptAllFollowRequests(String userId)` → `Long`. Impl publishes `AcceptAllFollowRequestsEvent(Long)` (see Task 23).
  - `ChatEventPublisherImpl`: `Map<String, Sinks.Many<ChatEvent>> SINKS` → `Map<Long, ...>`. Private `sink(String userId)` and `cleanupIfEmpty(String userId)` → `Long`. Callers `sink(principal.id())` and `sink(member.getUser().getId())` now pass `Long`.
  - `NotificationEventPublisherImpl`: same Sinks map pattern → `Map<Long, ...>`. `NotificationEvent.userId` field becomes `Long` (see Task 23).
  - `AuthenticationGraphQlInterceptor`: `MDC.put("userId", pp.id())` → `MDC.put("userId", pp.id().toString())`. `registry.associateUser(sessionInfo.getId(), result.principal().id())` → `.id().toString()` since `WebSocketSessionRegistry` user-ID type changes (see below).
  - `WebSocketSessionRegistry`: internal maps `ConcurrentHashMap<String, Set<String>> userSessions` and `ConcurrentHashMap<String, String> sessionToUser` — the user-ID key/value stays `String` (MDC and session IDs are strings). Keep internal maps as `String`-keyed and use `.toString()` at the call sites in `AuthenticationGraphQlInterceptor`. OR change user-key to `Long` and adapt `closeAllForUser`/`getSessionIdsForUser`. Simpler: keep `String` internally and `.toString()` at the boundary.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/service/ \
        src/main/java/com/wilton/playground/core/service/ \
        src/main/java/com/wilton/playground/notification/service/ \
        src/main/java/com/wilton/playground/statistic/service/ \
        src/main/java/com/wilton/playground/resource/service/
git commit -m "refactor: service layer accepts Long user IDs"
```

### Task 17: Update listeners

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java`
- Modify: `src/main/java/com/wilton/playground/core/listener/PlayerAutoCreationListener.java`
- Modify: `src/main/java/com/wilton/playground/user/listener/UserPreferencesAutoCreationListener.java`

- [ ] **Step 1:** Each listener consumes one or more of the Spring events defined in Task 23. After those event records change their user-ID field types to `Long`, update the listener code to use `Long` internally and pass `Long` downstream.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/core/listener/ \
        src/main/java/com/wilton/playground/user/listener/
git commit -m "refactor: listeners consume Long user IDs from events"
```

---

## Phase 7: GraphQL schema, input DTOs, controllers, converters

### Task 18: GraphQL schema — NO CHANGES

No `.graphqls` files need modification. All entity IDs use the `ID!` scalar — it's up to the implementation to decide the backing type. Spring GraphQL's argument binding auto-coerces `ID` input strings to `Long` when the Java DTO field is `Long`. Output types serialize `Long` back through `ID!` by calling `.toString()` at the converter layer.

Verify this works by running a test after Phase 10 — if Spring GraphQL cannot coerce `ID` to `Long`, add a custom `Coercing<Long, String>` for the `ID` scalar. But the default behavior should handle it.

### Task 19: Update GraphQL input/output DTOs, error types, and shared interfaces

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/api/HasUserGraphQLDto.java` — `getUserId()` return type `String` → `Long`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationsInputGraphQLDto.java` — `List<String> userIds` → `List<Long>`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationItemResultGraphQLDto.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/AddGameEditorInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/RemoveGameEditorInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/TransferGameOwnershipInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/PlayerGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/GameMediaGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/GameMemberGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/SendGameInvitationsServiceResult.java` — inner result `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/CreateDirectMessageInputGraphQLDto.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/CreateGroupChatInputGraphQLDto.java` — `Set<String> userIds` → `Set<Long>`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/AddChatRoomMemberInputGraphQLDto.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/RemoveChatRoomMemberInputGraphQLDto.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/UpdateChatRoomMemberRoleInputGraphQLDto.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/RemoveChatRoomMemberResponseGraphQLDto.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/event/ChatRoomMemberRemovedEventGraphQLDto.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/service/dto/CreateDirectMessageRequest.java` — `String userId` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/service/dto/CreateNotificationRequest.java` — `recipientId: String` → `Long`
- Modify: `src/main/java/com/wilton/playground/notification/service/dto/event/NotificationEvent.java` — `userId: String` → `Long`
- Modify: `src/main/java/com/wilton/playground/common/controller/dto/error/UserNotFoundError.java` — `String userId` → `Long`
- Modify: Custom exceptions with user-ID fields: `AlreadyInvitedException`, `AlreadyParticipantException` — `String userId` → `Long`
- Modify: every other `*InputGraphQLDto.java` / `*ResponseGraphQLDto.java` under `user/controller/dto/` or `notification/controller/dto/` that carries a `String userId`

- [ ] **Step 1:** `HasUserGraphQLDto` is the most critical — it's used by the `UserController` batch mapping. Change `getUserId()` from `String` to `Long`. Then update every DTO that implements it (`GameMemberGraphQLDto`, `ChatRoomMemberGraphQLDto`, `UserChatMessageGraphQLDto`, etc.) to return `Long`. The `UserController.user` batch mapping builds a `Map` keyed by user ID — if the key type is wrong, the map lookup silently returns null and all batch-loaded users are dropped.

- [ ] **Step 2:** In every remaining input/output record, change `String userId` → `Long userId`.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/core/controller/dto/ \
        src/main/java/com/wilton/playground/user/controller/dto/
git commit -m "refactor(graphql): input/output DTOs use Long user IDs"
```

### Task 20: Update GraphQL controllers

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/FollowController.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/FollowRequestController.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/UserPreferencesController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameInvitationController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameMediaController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/PlayerController.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/SystemChatMessageController.java`
- Modify: any other `*Controller.java` that takes a user-ID GraphQL argument

- [ ] **Step 1:** For every `@Argument String userId`, change to `@Argument Long userId`. For every `@SchemaMapping` or `@BatchMapping` that calls a service method taking `Long`, remove any `.toString()` bridging that's no longer needed.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/controller/ \
        src/main/java/com/wilton/playground/core/controller/ \
        src/main/java/com/wilton/playground/notification/controller/
git commit -m "refactor(graphql): controllers accept Long user IDs"
```

### Task 21: Update GraphQL converters

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/converter/PlaygroundUserToUserGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/converter/PlayerToPlayerGraphQLDto.java`
- Modify: any other converter that emits a user-id-typed field

- [ ] **Step 1:** Wherever the converter puts a user ID into a DTO field that's still declared as `String` in the DTO (e.g., `User.id: ID!`), call `.toString()` on the Long. Wherever the DTO field is `Long` (after Task 19), pass the `Long` through directly.

  The User GraphQL DTO's `id` field is likely `String` (because the GraphQL type is `ID!`). Verify and pass `user.getId().toString()`.

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/controller/converter/ \
        src/main/java/com/wilton/playground/core/controller/converter/
git commit -m "refactor(graphql): converters stringify Long user IDs at the ID! boundary"
```

---

## Phase 8: Spring events

### Task 22: Update `ResourceMetadata.ownerEntityId` to `Long`

**Files:**
- Modify: `src/main/java/com/wilton/playground/resource/domain/ResourceMetadata.java`
- Modify: `src/main/java/com/wilton/playground/resource/service/dto/*` (the request DTO that carries `ownerEntityId`)
- Modify: `src/main/java/com/wilton/playground/resource/controller/dto/*` if there's a GraphQL-layer DTO carrying the same value

- [ ] **Step 1:** Change `ResourceMetadata.ownerEntityId`:

```java
@NotNull
@Column(name = "owner_entity_id")
private Long ownerEntityId;

public Long getOwnerEntityId() {
    return ownerEntityId;
}

public void setOwnerEntityId(Long ownerEntityId) {
    this.ownerEntityId = ownerEntityId;
}
```

- [ ] **Step 2:** Grep `ownerEntityId` and update every assignment, comparison, and DTO field type to `Long`. The index `resource_metadata_owner_idx` and the column type were already updated in Task 10.

- [ ] **Step 3:** Update `ResourceServiceImpl` call sites that build a request with an owner-entity-id from a `Game.getId()` or `ChatMessage.getId()` — those are already `Long` today, so the change is just removing a `.toString()` somewhere. For the `USER` owner type case (where the owner is a `PlaygroundUser`), the id is now `Long` as well.

- [ ] **Step 4:** Commit.

```bash
git add src/main/java/com/wilton/playground/resource/
git commit -m "refactor(resource): ResourceMetadata.ownerEntityId becomes Long"
```

### Task 23: Update Spring event records

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/dto/event/NewFollowerEvent.java`
- Modify: `src/main/java/com/wilton/playground/user/service/dto/event/FollowRequestReceivedEvent.java`
- Modify: `src/main/java/com/wilton/playground/user/service/dto/event/FollowRequestCancelledEvent.java`
- Modify: `src/main/java/com/wilton/playground/user/service/dto/event/FollowRequestApprovedEvent.java`
- Modify: `src/main/java/com/wilton/playground/user/service/dto/event/BulkFollowRequestApprovedEvent.java`
- Modify: `src/main/java/com/wilton/playground/user/service/dto/event/UserCreatedApplicationEvent.java`
- Modify: `src/main/java/com/wilton/playground/user/service/impl/dto/AcceptAllFollowRequestsEvent.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/event/GameInvitationNotificationEvent.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/event/GameStartedNotificationEvent.java` — `List<String> recipientIds` → `List<Long>`
- Modify: `src/main/java/com/wilton/playground/notification/service/dto/event/ChatRoomMemberRemovedEvent.java` — `String userId` → `Long`

- [ ] **Step 1:** For each event record, change every field named `recipientId`, `followerId`, `requesterId`, `targetId`, `approverId`, `inviterId`, `userId` from `String` to `Long`. For example:

```java
public record NewFollowerEvent(Long recipientId, Long followerId) {}
```

- [ ] **Step 2:** Commit.

```bash
git add src/main/java/com/wilton/playground/user/service/dto/event/ \
        src/main/java/com/wilton/playground/core/service/dto/event/
git commit -m "refactor(events): Spring event records use Long user IDs"
```

---

## Phase 9: Test infrastructure

### Task 24: Update `AbstractDataJpaTest` AuditorAware

**Files:**
- Modify: `src/test/java/com/wilton/playground/common/repository/AbstractDataJpaTest.java`

- [ ] **Step 1:** Change the `@TestConfiguration` bean from `AuditorAware<String>` returning `Optional.of("test-user")` to `AuditorAware<Long>` returning `Optional.of(0L)`:

```java
@Bean
@Primary
public AuditorAware<Long> auditorAware() {
    return () -> Optional.of(0L);
}
```

`0L` is fine as a synthetic auditor id in tests — it is outside the Cerbos-meaningful range and the sentinel range.

- [ ] **Step 2:** Commit.

```bash
git add src/test/java/com/wilton/playground/common/repository/AbstractDataJpaTest.java
git commit -m "test: AbstractDataJpaTest AuditorAware returns Long"
```

### Task 25: Update `AbstractGraphQlTest` helpers

**Files:**
- Modify: `src/test/java/com/wilton/playground/common/graphql/AbstractGraphQlTest.java`

- [ ] **Step 1:** Update `createPrincipal(Long userId)`:

```java
protected PlaygroundPrincipal createPrincipal(Long userId) {
    return new PlaygroundPrincipal(
            userId,
            "testuser",
            "test@playground.com",
            "Test",
            "User",
            "Test User",
            Set.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + "USER")),
            Locale.US);
}
```

- [ ] **Step 2:** Update `stubNoBlockedUsers(Long principalId)` and `stubBlockedUser(Long principalId, Long blockedUserId)` — both parameters become `Long`.

- [ ] **Step 3:** Every internal stubbing path that uses string matchers on the principal id now matches `Long`.

- [ ] **Step 4:** Commit.

```bash
git add src/test/java/com/wilton/playground/common/graphql/AbstractGraphQlTest.java
git commit -m "test(graphql): AbstractGraphQlTest helpers accept Long user IDs"
```

### Task 26: Update `AbstractIntegrationTest` helpers

**Files:**
- Modify: `src/test/java/com/wilton/playground/integration/AbstractIntegrationTest.java`

- [ ] **Step 1:** The `authenticatedTester(String userId, String username)` method's first parameter represents the Keycloak `sub` being mocked in the test JWT. Rename to `keycloakSub` for clarity but keep `String`. The method still works — the JWT converter looks up by `keycloakSub`.

```java
protected HttpGraphQlTester authenticatedTester(String keycloakSub, String username) {
    // existing body: build a JWT with sub=keycloakSub, etc.
}

// Keep a single-arg overload for common callers:
protected HttpGraphQlTester authenticatedTester(String keycloakSub) {
    return authenticatedTester(keycloakSub, keycloakSub);
}
```

- [ ] **Step 2:** Add a new helper to fetch the internal user id for an authenticated tester:

```java
protected Long getCurrentUserId(HttpGraphQlTester tester) {
    return tester.document("query { currentUser { id } }")
            .execute()
            .path("currentUser.id")
            .entity(Long.class)
            .get();
}
```

The `currentUser.id` field on the schema stays `ID!`, and `.entity(Long.class)` coerces the numeric string at the tester boundary.

- [ ] **Step 3:** Update `getPlayerIdForUser` if it was building a request with a user-id string — the return type stays `Long` (player id) so likely unchanged.

- [ ] **Step 4:** Update `provisionUser` — probably already calls a GraphQL query with no user ID, so no change.

- [ ] **Step 5:** Commit.

```bash
git add src/test/java/com/wilton/playground/integration/AbstractIntegrationTest.java
git commit -m "test(integration): rename authenticatedTester param to keycloakSub; add getCurrentUserId helper"
```

### Task 27: Update all test call sites

**Files:**
- Modify: every test file under `src/test/java/` that calls `authenticatedTester(...)`, `createPrincipal(...)`, `stubNoBlockedUsers(...)`, `stubBlockedUser(...)`, or passes a user ID into a GraphQL request variable.

This is the largest mechanical task (~289 files per scope inventory).

- [ ] **Step 1:** Categorize each call site:
  - **Type A — test passes a string literal as the user ID for JWT mocking**: e.g., `authenticatedTester("alice-sub", "alice")`. These still work — `"alice-sub"` is now the `keycloakSub`, not the `id`. No change needed structurally, but rename the variable or inline constant for clarity if it says `USER_ID`.
  - **Type B — test hard-codes a user-ID string as a GraphQL argument**: e.g., `.variable("userId", "alice-sub")`. This breaks. The variable must now be a `Long`, obtained via `getCurrentUserId(tester)` after provisioning.
  - **Type C — test uses `createPrincipal("alice-sub")` to build a fake principal**: this must now pass a `Long` — pick a unique test id per test and use it consistently, or use a fixture counter.
  - **Type D — test uses `stubNoBlockedUsers("alice-sub")` / `stubBlockedUser(a, b)`**: first arg was the principal id, now `Long`; second arg was a blocked user id, now `Long`. Each test must maintain its own test-fixture `Long` IDs.

- [ ] **Step 2:** Establish a test-fixture convention: for `@GraphQlTest` controller tests (Type A/C), declare class-level constants:

```java
private static final Long USER_ID = 1L;
private static final Long OTHER_USER_ID = 2L;
private static final String KEYCLOAK_SUB = "user-1-sub";
```

Use `USER_ID` in `createPrincipal` / `stubNoBlockedUsers` and `KEYCLOAK_SUB` in `authenticatedTester`.

For `@SpringBootTest` integration tests (Type B), after `authenticatedTester(KEYCLOAK_SUB, "alice")`, immediately call `Long userId = getCurrentUserId(tester);` and use `userId` as the variable.

- [ ] **Step 3:** Work through the failing tests after each module's controller test is updated. Commit per module:

```bash
git add src/test/java/com/wilton/playground/user/controller/
git commit -m "test(user): update controller tests for Long user IDs"
```

Then:

```bash
git add src/test/java/com/wilton/playground/core/controller/
git commit -m "test(core): update controller tests for Long user IDs"
```

And so on per module (`notification`, `resource`, `statistic`, `integration`, `repository`).

- [ ] **Step 4:** Any integration test that asserts on `User.id` string values needs to either assert the numeric string shape or ignore the id. Prefer asserting on a known `Long` obtained from `getCurrentUserId`.

- [ ] **Step 5:** Final commit for remaining straggler tests (utilities, edge cases).

```bash
git add src/test/java/
git commit -m "test: update remaining tests for Long user IDs"
```

---

## Phase 10: Verification

### Task 28: Compile & format

- [ ] **Step 1:** Run `./gradlew compileJava compileTestJava`.
  - Expected: BUILD SUCCESSFUL. If it fails, use the error to find the missed file and update.
- [ ] **Step 2:** Run `./gradlew spotlessApply` to format.
- [ ] **Step 3:** If spotless modified anything, commit:

```bash
git add -u
git commit -m "chore: spotlessApply after user-id migration"
```

### Task 29: Flyway boot

- [ ] **Step 1:** Stop any running local stack, drop the local `playground` database schema, and start fresh. This migration edits V1 — Flyway's checksum will reject reusing a populated local DB.

```bash
docker compose -f compose-local.yaml down -v
```

- [ ] **Step 2:** Run `./gradlew bootRun --args='--spring.profiles.active=local'` and verify that the app starts, Flyway applies V1, and Keycloak provisioning works on first login via the GraphiQL UI:
  - Open `http://localhost:8080/graphiql`
  - Log in with a Keycloak user
  - Run `query { currentUser { id username } }`
  - Verify `id` is a numeric string (not a UUID/sub)

- [ ] **Step 3:** Stop the app; no commit.

### Task 30: Unit & integration tests

- [ ] **Step 1:** Run `./gradlew test`.
  - Expected: all tests pass. Fix stragglers.
- [ ] **Step 2:** Run `./gradlew check` to also catch static analysis and Spotless.
- [ ] **Step 3:** If any fixes were needed, commit:

```bash
git add -u
git commit -m "fix: test fixes discovered during verification"
```

### Task 31: Cerbos policy smoke test

- [ ] **Step 1:** With the stack running, execute an authenticated GraphQL mutation that triggers Cerbos (e.g., create a game, follow another user). Verify:
  - No `AccessDeniedException` leakage for the owner.
  - Another user is correctly denied on owner-only actions.
- [ ] **Step 2:** Nothing to commit — this is a human validation step.

### Task 32: Final git state

- [ ] **Step 1:** `git log --oneline` — verify commits are meaningful and linear.
- [ ] **Step 2:** `git diff main...HEAD --stat` — sanity-check file counts roughly match the scope inventory.
- [ ] **Step 3:** Ready for PR.

---

## Cross-cutting notes & gotchas

1. **Cerbos policy YAML is unchanged.** The `principal.id` comparison in policy conditions still works because policies treat the id as an opaque string. The values flowing through now look like `"42"` instead of `"auth0|abc-def-123"`, but that's invisible to the policy engine.
2. **`Integer.parseLong` pitfalls:** Nowhere in this migration should code `Long.parseLong` a user-ID from a string. If the compiler surfaces a place where that's needed, something upstream is still holding the id as a `String` — fix the upstream type, don't plaster over it.
3. **`@RequestScope`:** Per `CLAUDE.md`, no new `@RequestScope` usage. Carry `Long` user IDs as explicit parameters through data fetchers.
4. **Subscriptions / WebSocket:** `ChatEventPublisherImpl` and `NotificationEventPublisherImpl` both have `Map<String, Sinks.Many<...>>` keyed by user ID — both must change to `Map<Long, ...>`. `WebSocketSessionRegistry` maps can stay `String`-keyed with `.toString()` at the call site in `AuthenticationGraphQlInterceptor`.
5. **Quartz job data:** Quartz stores job data as `Map<String, Object>`. If any job stores a user id, the key-serializer still works with `Long` boxed as `Object`. No schema change to Quartz tables.
6. **`ResourceNotFoundException("user", "id", id)`:** Constructor takes `(resourceName, field, value)` where `value` is `String`. Pass `id.toString()`.
7. **Native SQL parameter binding:** Hibernate binds `Long` to `BIGINT` parameters without any ceremony. Every `@Query(nativeQuery=true)` in the repos continues to work after the parameter type changes.
8. **The `keycloak_sub` column is `NOT NULL`.** Until the placeholder feature lands, every row must have a valid `keycloak_sub`. Do NOT drop the NOT NULL constraint as a "just in case." Placeholder support is a separate migration.
9. **Search index (GIN):** The `playground_user_search_idx` on `(first_name || ' ' || last_name || ...)` is unaffected — no user-id columns are in the expression.
10. **Drop-and-recreate is fine.** This is pre-prod; any tester hitting data loss should re-provision their local DB via `docker compose down -v`.
11. **`HasUserGraphQLDto` batch mapping is the highest-risk silent bug.** `UserController.user()` builds a `Map<userId, List<HasUserGraphQLDto>>` and looks up by `user.getId()`. If the map key type mismatches (String key vs Long lookup), `map.get()` silently returns null and all users are dropped from the response — no compile error, no runtime exception, just missing data. Ensure `HasUserGraphQLDto.getUserId()` returns `Long` and all maps in the batch mapping use `Long` keys.
12. **`AbstractGraphQlTest.setUpBlockedUserContextFactory()` mock matcher.** The existing `when(blockedUserContextFactory.create(any(String.class)))` must become `any(Long.class)`. If missed, the mock never matches and tests that touch the blocked-user path get NPE or unexpected behavior. Also update `stubBlockedUser`'s `blocker.setId(principalId)` / `blocked.setId(blockedUserId)` calls — `setId` now takes `Long`.
13. **`token_map` JSON content format change.** `NotificationEventListener` stores user IDs in `token_map` JSON fields (e.g., `Map.of("requesterId", event.requesterId())`). After the migration, `event.requesterId()` is `Long`, so Jackson serializes as a JSON number (`{"requesterId": 42}`) instead of a JSON string (`{"requesterId": "abc-def"}`). Native queries using `->>` (text extraction) return `"42"` which PostgreSQL can compare to a BIGINT bind parameter via implicit cast. This is correct but a silent data format change — document it for anyone writing future `token_map` queries.
14. **GraphQL `ID!` scalar stays everywhere.** No `.graphqls` file changes. The `ID` scalar is opaque — Spring GraphQL auto-coerces `ID` input strings to `Long` in Java DTOs. Output converters call `.toString()` at the serialization boundary.
