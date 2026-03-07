# Cerbos PlanResources JPA Adapter with Visibility Blocking — Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Replace post-fetch permission checking with Cerbos PlanResources API for read operations, and add bidirectional visibility blocking that hides profiles/livestreams/resources from blocked users while anonymizing player data in game contexts.

**Architecture:** A generic JPA adapter translates Cerbos PlanResources AST conditions into JPA `Specification<T>` predicates. A request-scoped `BlockedUserContext` caches the principal's blocked user IDs for use across Cerbos calls, GraphQL resolvers, and service-layer filters. Cerbos policies gain blocking conditions on READ rules, and GraphQL resolvers null out identifying fields for blocked players in game context.

**Tech Stack:** Spring Boot 4, Spring Data JPA (Specification, Window), Cerbos Java SDK 0.16.0 (PlanResourcesResult), JPA Criteria API, GraphQL (@BatchMapping, @SchemaMapping)

**Design docs:** `.claudedoc/0025-cerbos-query-mapping/design.md` and `.claudedoc/0025-cerbos-query-mapping/visibility-blocking-design.md`

**Skills to use:** `@springboot-test-driven-development`, `@cerbos-patterns`, `@jpa-patterns`, `@graphql-best-practice`, `@java-best-practice`

---

## Task 1: Core Adapter — Sealed Types and Interfaces

**Files:**
- Create: `src/main/java/com/wilton/playground/common/security/queryplan/QueryPlanResult.java`
- Create: `src/main/java/com/wilton/playground/common/security/queryplan/AttributeMapping.java`
- Create: `src/main/java/com/wilton/playground/common/security/queryplan/PredicateFactory.java`
- Create: `src/main/java/com/wilton/playground/common/security/queryplan/OperatorFunction.java`

**Step 1: Create QueryPlanResult sealed interface**

```java
package com.wilton.playground.common.security.queryplan;

import org.springframework.data.jpa.domain.Specification;

public sealed interface QueryPlanResult<T> {
    record AlwaysAllowed<T>() implements QueryPlanResult<T> {}

    record AlwaysDenied<T>() implements QueryPlanResult<T> {}

    record Conditional<T>(Specification<T> specification) implements QueryPlanResult<T> {}
}
```

**Step 2: Create AttributeMapping sealed interface**

```java
package com.wilton.playground.common.security.queryplan;

import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.util.function.Function;

public sealed interface AttributeMapping<T> {
    record PathMapping<T>(Function<Root<T>, Path<?>> pathExtractor) implements AttributeMapping<T> {}

    record PredicateMapping<T>(PredicateFactory<T> factory) implements AttributeMapping<T> {}
}
```

**Step 3: Create PredicateFactory functional interface**

```java
package com.wilton.playground.common.security.queryplan;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

@FunctionalInterface
public interface PredicateFactory<T> {
    Predicate create(CriteriaBuilder cb, Root<T> root, String operator, Object value);
}
```

**Step 4: Create OperatorFunction functional interface**

```java
package com.wilton.playground.common.security.queryplan;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;

@FunctionalInterface
public interface OperatorFunction {
    Predicate apply(CriteriaBuilder cb, Path<?> path, Object value);
}
```

**Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/common/security/queryplan/
git commit -m "feat(queryplan): add sealed types for PlanResources JPA adapter"
```

---

## Task 2: Core Adapter — JpaQueryPlanAdapter

**Files:**
- Create: `src/main/java/com/wilton/playground/common/security/queryplan/JpaQueryPlanAdapter.java`
- Create: `src/test/java/com/wilton/playground/common/security/queryplan/JpaQueryPlanAdapterTest.java`

**Reference:** Study the Cerbos `query-plan-adapters` repo's Elasticsearch Java adapter for the AST walking pattern. Clone from `https://github.com/cerbos/query-plan-adapters` if needed. The key file is `elasticsearch-java/src/main/java/dev/cerbos/adapter/elasticsearch/ElasticsearchQueryPlanAdapter.java`.

**Step 1: Write failing tests**

Test the adapter with mock `PlanResourcesResult` objects. Construct protobuf ASTs directly (same approach as the Elasticsearch adapter tests). Test cases:

- `ALWAYS_ALLOWED` → returns `AlwaysAllowed`
- `ALWAYS_DENIED` → returns `AlwaysDenied`
- Simple `eq` condition → correct `Specification` with `cb.equal()`
- `not(in(...))` condition → correct `Specification` with `cb.not(path.in(...))`
- `and(a, b)` → `cb.and(a, b)`
- `or(a, b)` → `cb.or(a, b)`
- `not(a)` → `cb.not(a)`
- Unknown attribute → throws `IllegalArgumentException`
- Unknown operator → throws `IllegalArgumentException`
- `PathMapping` attribute → uses default operator
- `PredicateMapping` attribute → delegates to custom factory

The protobuf types to construct are:
- `dev.cerbos.api.v1.engine.PlanResourcesFilter` with `kind` field
- `dev.cerbos.api.v1.engine.PlanResourcesFilter.Expression.Operand` — has `EXPRESSION`, `VARIABLE`, `VALUE` cases
- `dev.cerbos.api.v1.engine.PlanResourcesFilter.Expression` — has `operator` string and `operands` list
- Values are `com.google.protobuf.Value` (string, number, bool, list)

Use `PlanResourcesResult` from the Cerbos SDK. Check how the SDK exposes `isAlwaysAllowed()`, `isAlwaysDenied()`, and `getCondition()` to understand what the test needs to construct.

**Step 2: Run tests to verify they fail**

```bash
./gradlew test --tests "com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapterTest" && echo "UNEXPECTED PASS" || echo "EXPECTED FAIL"
```

**Step 3: Implement JpaQueryPlanAdapter**

```java
package com.wilton.playground.common.security.queryplan;

// Core adapter class
public final class JpaQueryPlanAdapter {

    private static final Map<String, OperatorFunction> DEFAULT_OPERATORS = Map.of(
        "eq", (cb, path, value) -> cb.equal(path, value),
        "ne", (cb, path, value) -> cb.notEqual(path, value),
        "lt", (cb, path, value) -> cb.lessThan(path, (Comparable) value),
        "gt", (cb, path, value) -> cb.greaterThan(path, (Comparable) value),
        "le", (cb, path, value) -> cb.lessThanOrEqualTo(path, (Comparable) value),
        "ge", (cb, path, value) -> cb.greaterThanOrEqualTo(path, (Comparable) value),
        "in", (cb, path, value) -> path.in((Collection<?>) value)
    );

    public static <T> QueryPlanResult<T> toSpecification(
            PlanResourcesResult planResult,
            Map<String, AttributeMapping<T>> attributeMap) {
        return toSpecification(planResult, attributeMap, Map.of());
    }

    public static <T> QueryPlanResult<T> toSpecification(
            PlanResourcesResult planResult,
            Map<String, AttributeMapping<T>> attributeMap,
            Map<String, OperatorFunction> operatorOverrides) {
        // 1. Check short-circuit cases
        // 2. For CONDITIONAL, get the condition operand
        // 3. Build Specification by recursively walking the AST
        // Implementation follows the Elasticsearch adapter pattern
    }

    // Private recursive methods:
    // - traverseOperand(Operand, ...) → Predicate
    // - traverseExpression(Expression, ...) → Predicate
    // - applyLeafOperator(String operator, List<Operand>, ...) → Predicate
    // - protoValueToJava(Value) → Object
}
```

The AST walking logic:
```
traverseOperand(Operand) →
  case EXPRESSION → traverseExpression(Expression)
  case VARIABLE   → bare boolean check (attribute == true)

traverseExpression(Expression) →
  case "and" → cb.and(children...)
  case "or"  → cb.or(children...)
  case "not" → cb.not(child)
  default    → applyLeafOperator(operator, operands)

applyLeafOperator(operator, operands) →
  extract variable + value from operands
  look up AttributeMapping for variable
  PathMapping     → DEFAULT_OPERATORS.get(operator).apply(cb, path, value)
  PredicateMapping → factory.create(cb, root, operator, value)
```

`protoValueToJava(Value)` converts protobuf Value to Java:
- `STRING_VALUE` → `String`
- `NUMBER_VALUE` → `Double` (or `Long` if whole number)
- `BOOL_VALUE` → `Boolean`
- `LIST_VALUE` → `List<Object>` (recursive)
- `NULL_VALUE` → `null`

**Step 4: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapterTest"
```

**Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/common/security/queryplan/JpaQueryPlanAdapter.java
git add src/test/java/com/wilton/playground/common/security/queryplan/JpaQueryPlanAdapterTest.java
git commit -m "feat(queryplan): implement JPA query plan adapter with AST walker"
```

---

## Task 3: PermissionService — Add planResources() Method

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/security/service/PermissionService.java`
- Modify: `src/main/java/com/wilton/playground/common/security/service/impl/PermissionServiceImpl.java`
- Create: `src/test/java/com/wilton/playground/common/security/service/impl/PermissionServiceImplPlanResourcesTest.java`

**Step 1: Write failing test**

Test that `planResources()` calls `cerbosBlockingClient.plan()` with the correct principal, resource kind, and action, and returns the `PlanResourcesResult`.

Mock `CerbosBlockingClient` and verify the call. Include a test case that passes principal attributes (for `blocked_user_ids`).

**Step 2: Run test to verify it fails**

```bash
./gradlew test --tests "com.wilton.playground.common.security.service.impl.PermissionServiceImplPlanResourcesTest" && echo "UNEXPECTED PASS" || echo "EXPECTED FAIL"
```

**Step 3: Add interface method**

In `PermissionService.java`, add:

```java
import dev.cerbos.sdk.PlanResourcesResult;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;

PlanResourcesResult planResources(PermissionPrincipal principal, String resourceKind, String action);
```

**Step 4: Implement in PermissionServiceImpl**

```java
@Override
public PlanResourcesResult planResources(
        PermissionPrincipal permissionPrincipal, String resourceKind, String action) {
    Principal principal = initPrincipal(permissionPrincipal);
    permissionPrincipal
            .getAttributes()
            .forEach((key, value) -> principal.withAttribute(key, value.getAttributeValue()));
    Resource resource = Resource.newInstance(resourceKind);
    return cerbosBlockingClient.plan(principal, resource, action);
}
```

**Step 5: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.common.security.service.impl.PermissionServiceImplPlanResourcesTest"
```

**Step 6: Commit**

```bash
git add src/main/java/com/wilton/playground/common/security/service/PermissionService.java
git add src/main/java/com/wilton/playground/common/security/service/impl/PermissionServiceImpl.java
git add src/test/java/com/wilton/playground/common/security/service/impl/PermissionServiceImplPlanResourcesTest.java
git commit -m "feat(permission): add planResources() method wrapping Cerbos plan API"
```

---

## Task 4: BlockedUserContext — Request-Scoped Bean

**Files:**
- Create: `src/main/java/com/wilton/playground/user/service/BlockedUserContext.java`
- Create: `src/test/java/com/wilton/playground/user/service/BlockedUserContextTest.java`

**Context:** This is the first request-scoped bean in the project. It lazily loads all user IDs the principal has blocked or been blocked by (bidirectional) from the `friendship` table, using Window pagination. It's shared by Cerbos calls (principal attribute), GraphQL resolvers (field-level anonymization), and service-layer filters (search).

**Step 1: Write failing test**

Test that:
- `getBlockedUserIds()` returns the correct set of user IDs
- It handles bidirectional blocking (principal as requester AND addressee)
- It lazily loads only once (second call doesn't hit DB again)
- `isBlocked(userId)` returns correct boolean
- Empty blocked list works correctly

Mock `FriendshipRepository` and verify the derived query is called with correct parameters.

**Step 2: Run test to verify it fails**

```bash
./gradlew test --tests "com.wilton.playground.user.service.BlockedUserContextTest" && echo "UNEXPECTED PASS" || echo "EXPECTED FAIL"
```

**Step 3: Implement BlockedUserContext**

```java
package com.wilton.playground.user.service;

import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.repository.FriendshipRepository;
import java.util.HashSet;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

@Component
@RequestScope
public class BlockedUserContext {
    private final FriendshipRepository friendshipRepository;
    private Set<String> blockedUserIds;

    public BlockedUserContext(FriendshipRepository friendshipRepository) {
        this.friendshipRepository = friendshipRepository;
    }

    public Set<String> getBlockedUserIds(String principalId) {
        if (blockedUserIds == null) {
            blockedUserIds = loadBlockedUserIds(principalId);
        }
        return blockedUserIds;
    }

    public boolean isBlocked(String principalId, String userId) {
        return getBlockedUserIds(principalId).contains(userId);
    }

    private Set<String> loadBlockedUserIds(String principalId) {
        Set<String> ids = new HashSet<>();
        ScrollPosition position = ScrollPosition.keyset();
        boolean hasMore = true;

        while (hasMore) {
            Window<Friendship> window = friendshipRepository
                    .findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            principalId, FriendshipStatus.BLOCKED,
                            principalId, FriendshipStatus.BLOCKED,
                            position, Limit.of(100), Sort.by("id"));

            window.forEach(f -> ids.add(
                    f.getRequester().getId().equals(principalId)
                            ? f.getAddressee().getId()
                            : f.getRequester().getId()));

            hasMore = window.hasNext();
            if (hasMore && !window.isEmpty()) {
                position = window.positionAt(window.size() - 1);
            }
        }

        return ids;
    }
}
```

**Step 4: Verify the FriendshipRepository already has the needed method**

Check `FriendshipRepository.java`. It should already have (or needs):

```java
Window<Friendship> findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
    String requesterId, FriendshipStatus status1,
    String addresseeId, FriendshipStatus status2,
    ScrollPosition position, Limit limit, Sort sort);
```

If this method doesn't exist, add it.

**Step 5: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.user.service.BlockedUserContextTest"
```

**Step 6: Commit**

```bash
git add src/main/java/com/wilton/playground/user/service/BlockedUserContext.java
git add src/test/java/com/wilton/playground/user/service/BlockedUserContextTest.java
git add src/main/java/com/wilton/playground/user/repository/FriendshipRepository.java  # if modified
git commit -m "feat(blocking): add request-scoped BlockedUserContext for visibility blocking"
```

---

## Task 5: Cerbos Policy Changes — Add Blocking Conditions

**Files:**
- Modify: `cerbos/policies/player.yaml`
- Modify: `cerbos/policies/livestream.yaml`
- Modify: `cerbos/policies/resource_metadata.yaml`

**No tests needed for policy YAML.** Policy correctness is verified by integration tests in later tasks.

**Step 1: Update player.yaml**

Add blocking condition to the user READ rule. The `anonymous` READ rule stays unconditional.

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - common_roles
  resource: "player"
  rules:
    - actions:
        - create
      effect: EFFECT_ALLOW
      roles:
        - user

    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: |-
            !has(request.principal.attr.blocked_user_ids) ||
            size(request.principal.attr.blocked_user_ids) == 0 ||
            !(request.resource.attr.player_user_id in request.principal.attr.blocked_user_ids)

    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
      derivedRoles:
        - owner
```

**Step 2: Update livestream.yaml**

Add blocking condition to the READ rule:

```yaml
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: |-
            !has(request.principal.attr.blocked_user_ids) ||
            size(request.principal.attr.blocked_user_ids) == 0 ||
            !(request.resource.attr.livestream_creator_id in request.principal.attr.blocked_user_ids)

    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous
```

Note: anonymous READ stays unconditional. The existing anonymous+user combined rule needs to be split into two separate rules.

**Step 3: Update resource_metadata.yaml**

Same pattern — add blocking condition to the user READ rule using `request.resource.attr.resource_owner`. Check what attribute name is already used in this policy for the owner field.

**Step 4: Commit**

```bash
git add cerbos/policies/player.yaml cerbos/policies/livestream.yaml cerbos/policies/resource_metadata.yaml
git commit -m "feat(cerbos): add visibility blocking conditions to player, livestream, resource-metadata READ"
```

---

## Task 6: AbstractConnectionService — Add Query Plan Path

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/AbstractConnectionService.java`
- Test: via subclass integration tests in later tasks

**Step 1: Add getEntityWithQueryPlan() method**

Add a new method that uses PlanResources instead of the post-fetch loop. The existing `getEntityWithPermissionCheck()` stays as-is.

```java
protected Window<T> getEntityWithQueryPlan(
        Q query,
        PlaygroundPrincipal principal,
        Map<String, AttributeMapping<T>> attributeMap) {

    PermissionPrincipal permissionPrincipal = convertPlaygroundUserToPermissionPrincipal(principal);

    // Add blocked_user_ids as principal attribute
    Set<String> blockedUserIds = blockedUserContext.getBlockedUserIds(principal.id());
    if (!blockedUserIds.isEmpty()) {
        permissionPrincipal.withAttribute("blocked_user_ids",
                PermissionAttribute.ofStringList(new ArrayList<>(blockedUserIds)));
    }

    PlanResourcesResult plan = permissionService.planResources(
            permissionPrincipal, resourceName, PlaygroundResourceAction.READ.name().toLowerCase());

    QueryPlanResult<T> result = JpaQueryPlanAdapter.toSpecification(plan, attributeMap);

    return switch (result) {
        case QueryPlanResult.AlwaysDenied<?> _ ->
                Window.from(List.of(), p -> ScrollPosition.offset(), false);
        case QueryPlanResult.AlwaysAllowed<?> _ -> fetchFromDb(query);
        case QueryPlanResult.Conditional<T> c -> fetchFromDbWithSpec(query, c.specification());
    };
}
```

**Step 2: Add abstract fetchFromDbWithSpec() method**

```java
protected abstract Window<T> fetchFromDbWithSpec(Q query, Specification<T> spec);
```

Subclasses implement this by combining the spec with their existing query logic. For repositories that don't yet extend `JpaSpecificationExecutor<T>`, add that interface.

**Step 3: Inject BlockedUserContext**

Add `BlockedUserContext` as a constructor parameter to `AbstractConnectionService`. Since it's request-scoped and the service is a singleton, Spring will inject a proxy.

**Step 4: Check if PermissionAttribute supports list values**

Look at `PermissionAttribute` to see if it can hold a list of strings for the `blocked_user_ids` principal attribute. If not, add support. Cerbos expects `Value` with `ListValue` type.

**Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/core/service/AbstractConnectionService.java
git commit -m "feat(queryplan): add getEntityWithQueryPlan() to AbstractConnectionService"
```

---

## Task 7: Migrate GameServiceImpl to Query Plan

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/repository/GameRepository.java` (if needed)
- Test: `src/test/java/com/wilton/playground/core/service/impl/GameServiceImplTest.java` (or new integration test)

**Context:** Games are `KIND_ALWAYS_ALLOWED` for READ (no blocking condition on game policy). This is the simplest migration — it should bypass the post-fetch loop entirely.

**Step 1: Write integration test**

Test that:
- Games are returned without per-entity Cerbos batch calls
- The PlanResources result is `ALWAYS_ALLOWED`
- Pagination still works correctly

**Step 2: Define game attribute map**

```java
private static final Map<String, AttributeMapping<Game>> GAME_ATTR_MAP = Map.of(
    "request.resource.attr.game_organizer_id",
    new AttributeMapping.PathMapping<>(root -> root.get("createdBy"))
);
```

This map is minimal for games since READ is always allowed. It's there for future non-READ PlanResources use.

**Step 3: Switch read path to getEntityWithQueryPlan()**

In the method that currently calls `getEntityWithPermissionCheck()`, switch to `getEntityWithQueryPlan()` with `GAME_ATTR_MAP`.

**Step 4: Implement fetchFromDbWithSpec()**

`GameRepository` already extends `JpaSpecificationExecutor<Game>`. Implement `fetchFromDbWithSpec()` to combine the specification with existing query logic.

**Step 5: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.core.service.impl.GameServiceImplTest"
```

**Step 6: Commit**

```bash
git add src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java
git add src/main/java/com/wilton/playground/core/repository/GameRepository.java
git commit -m "feat(game): migrate game reads to PlanResources (ALWAYS_ALLOWED)"
```

---

## Task 8: Migrate AbstractStatisticService to Query Plan

**Files:**
- Modify: `src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`
- Modify: stat repositories as needed (add `JpaSpecificationExecutor` if missing)

**Context:** Statistics are also `KIND_ALWAYS_ALLOWED` for READ. Same simple migration as games.

**Step 1: Define stat attribute map**

Minimal — stats READ is always allowed. Map exists for future use.

**Step 2: Switch read path to getEntityWithQueryPlan()**

**Step 3: Implement fetchFromDbWithSpec() in AbstractStatisticService**

Ensure stat repositories extend `JpaSpecificationExecutor<T>`.

**Step 4: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.statistic.*"
```

**Step 5: Commit**

```bash
git commit -m "feat(statistic): migrate statistic reads to PlanResources (ALWAYS_ALLOWED)"
```

---

## Task 9: Migrate Chat Room and Chat Message to Query Plan

**Files:**
- Modify: chat room/message services
- Modify: `ChatRoomRepository`, `ChatMessageRepository` (add `JpaSpecificationExecutor` if missing)

**Context:** These are `KIND_CONDITIONAL` — chat room READ requires membership. The PlanResources condition checks `request.principal.id in request.resource.attr.chat_room_member_ids`, which needs a `PredicateMapping` that translates to an EXISTS subquery.

**Step 1: Write integration test**

Test that:
- User who is a chat room member can see the room
- User who is NOT a member cannot see the room
- The correct SQL subquery is generated

**Step 2: Define chat room attribute map**

```java
Map<String, AttributeMapping<ChatRoom>> CHAT_ROOM_ATTR_MAP = Map.of(
    "request.resource.attr.chat_room_member_ids",
    new AttributeMapping.PredicateMapping<>((cb, root, operator, value) -> {
        Subquery<Long> subquery = cb.createQuery().subquery(Long.class);
        Root<ChatRoomMember> memberRoot = subquery.from(ChatRoomMember.class);
        subquery.select(cb.literal(1L));
        subquery.where(
            cb.equal(memberRoot.get("chatRoom").get("id"), root.get("id")),
            cb.equal(memberRoot.get("userId"), value)
        );
        return cb.exists(subquery);
    })
);
```

**Step 3: Define chat message attribute map (similar)**

**Step 4: Switch read paths to use query plan**

**Step 5: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.notification.*"
```

**Step 6: Commit**

```bash
git commit -m "feat(chat): migrate chat room/message reads to PlanResources (CONDITIONAL membership)"
```

---

## Task 10: GraphQL Schema Changes — Player Field Nullability

**Files:**
- Modify: `src/main/resources/graphql/player.graphqls`
- Modify: `src/main/resources/graphql/user.graphqls` (HasUser interface)

**Context:** Currently `Player.firstName: String!`, `Player.lastName: String!`, and `Player.user: User!` are non-null. For field-level anonymization of blocked players in game context, these need to become nullable.

**Step 1: Update player.graphqls**

```graphql
"""
A player in a game. Persists across games.
Identifying fields (firstName, lastName, biography, user) may be null
if the viewer has a blocking relationship with this player's user.
"""
type Player implements Node {
    id: ID!
    """Null when the viewer has a blocking relationship with this player's user."""
    firstName: String
    """Null when the viewer has a blocking relationship with this player's user."""
    lastName: String
    age: Int
    height: Float
    weight: Float
    biography: String
    """Null when the viewer has a blocking relationship with this player's user."""
    user: User
}
```

**Step 2: Update HasUser interface in user.graphqls**

The `HasUser` interface declares `user: User!`. Since `Player` now has `user: User` (nullable), Player can no longer implement `HasUser` as-is. Options:
- Remove `HasUser` from Player's implements list
- Make `HasUser.user` nullable (`user: User`)
- Create a separate type for blocked player context

Check what other types implement `HasUser` and decide. If only Player uses it, make it nullable. If other types use it and need non-null, remove it from Player.

**Step 3: Verify build compiles**

```bash
./gradlew compileJava
```

**Step 4: Commit**

```bash
git add src/main/resources/graphql/player.graphqls src/main/resources/graphql/user.graphqls
git commit -m "feat(graphql): make player identifying fields nullable for blocking anonymization"
```

---

## Task 11: Field-Level Anonymization in GraphQL Resolvers

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java` (the `@BatchMapping` resolvers for player)
- Possibly modify: player converter/DTO classes

**Context:** When resolving players nested in game context (IndividualParticipant -> Player, TeamInstance -> players), check if the player's userId is in the viewer's blocked set. If so, return a Player DTO with null identifying fields.

**Step 1: Write failing test**

Test that:
- Normal player resolution returns full data
- Blocked player resolution returns null for firstName, lastName, biography, age, height, weight, user
- Blocked player resolution preserves id
- Batch resolution correctly handles mix of blocked and unblocked players

**Step 2: Modify the @BatchMapping for IndividualParticipant -> Player**

In `GameParticipantController.java` (around line 369), the `@BatchMapping(typeName = "IndividualParticipant")` method resolves players. Inject `BlockedUserContext` and add the blocking check:

```java
@BatchMapping(typeName = "IndividualParticipant")
public Map<IndividualParticipantGraphQLDto, PlayerGraphQLDto> player(
        List<IndividualParticipantGraphQLDto> participants,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    // ... existing fetch logic ...

    // After fetching players, redact blocked ones
    return result.entrySet().stream()
            .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> {
                        PlayerGraphQLDto player = entry.getValue();
                        if (principal != null && blockedUserContext.isBlocked(
                                principal.id(), player.userId())) {
                            return player.withFieldsRedacted();
                        }
                        return player;
                    }));
}
```

**Step 3: Add withFieldsRedacted() to PlayerGraphQLDto**

This method returns a new DTO with null identifying fields but preserved id:

```java
public PlayerGraphQLDto withFieldsRedacted() {
    return new PlayerGraphQLDto(this.id, null, null, null, null, null, null, null);
    // id kept, firstName/lastName/age/height/weight/biography/userId all null
}
```

**Step 4: Modify the @BatchMapping for TeamInstance -> players (similar)**

**Step 5: Handle the User resolver for Player**

The `@SchemaMapping` or `@BatchMapping` that resolves `Player.user` should check blocking and return null:

```java
// If player.userId is null (redacted), return null for user
if (player.userId() == null) {
    return null;
}
```

**Step 6: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.core.controller.GameParticipantControllerTest"
```

**Step 7: Commit**

```bash
git commit -m "feat(graphql): add field-level anonymization for blocked players in game context"
```

---

## Task 12: Service-Layer Blocking Filters

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/impl/PlaygroundUserServiceImpl.java` (user search)
- Modify: game-by-player search service (wherever game search by player filter is handled)

**Step 1: Write failing test for user search blocking**

Test that `searchUsers()` excludes blocked users from results.

**Step 2: Implement user search blocking**

In `PlaygroundUserServiceImpl.searchUsers()`, filter out blocked user IDs:

```java
Set<String> blockedIds = blockedUserContext.getBlockedUserIds(principal.id());
// Add filter to exclude blocked users from search results
```

**Step 3: Write failing test for game-by-player search blocking**

Test that searching for games by a blocked player returns empty.

**Step 4: Implement game-by-player search blocking**

In the service that handles game search filtered by player, check if the target player's user is blocked:

```java
if (blockedUserContext.isBlocked(principal.id(), targetPlayer.getUserId())) {
    return Window.from(List.of(), scrollPosition, false);
}
```

Look at `GameSpecificationBuilder.java` — it has a player filter with LEFT JOIN paths. The blocking check should short-circuit before the query runs.

**Step 5: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.user.service.impl.PlaygroundUserServiceImplTest"
```

**Step 6: Commit**

```bash
git commit -m "feat(blocking): add visibility blocking to user search and game-by-player search"
```

---

## Task 13: Authorization Rules Documentation

**Files:**
- Create: `docs/authorization-rules.md`

**Step 1: Write the authorization rules document**

Document every resource type's authorization behavior including blocking effects. This is the frontend-facing reference. Include:

- Per-resource row-level behavior (hidden vs. visible)
- Per-field anonymization rules for blocked players
- Which fields can be null due to authorization vs. null because data is optional
- Blocking directionality (bidirectional)
- Unblocking mechanism (Blocked Users list)

See the design doc's Section 6 for the template content.

**Step 2: Commit**

```bash
git add docs/authorization-rules.md
git commit -m "docs: add frontend-facing authorization rules documentation"
```

---

## Task 14: Cleanup and Migrate Remaining Call Sites

**Files:**
- Audit all remaining uses of `getEntityWithPermissionCheck()` and `SecurityUtil.filterEntities()`
- Migrate remaining read paths to use `getEntityWithQueryPlan()`

**Step 1: Find all remaining call sites**

```bash
grep -rn "getEntityWithPermissionCheck\|filterEntities" src/main/java/
```

**Step 2: Migrate each call site**

For each remaining call site:
- Define an attribute map for the resource
- Switch to `getEntityWithQueryPlan()`
- Ensure the repository extends `JpaSpecificationExecutor<T>`

**Step 3: Deprecate old methods**

Add `@Deprecated` to:
- `AbstractConnectionService.getEntityWithPermissionCheck()`
- `SecurityUtil.filterEntities()`

Do NOT delete them yet — they serve as fallback until all migrations are verified.

**Step 4: Run full test suite**

```bash
./gradlew test
```

**Step 5: Commit**

```bash
git commit -m "feat(queryplan): migrate remaining read paths and deprecate post-fetch filtering"
```

---

## Task 15: Format, Build, and Final Verification

**Step 1: Format code**

```bash
./gradlew spotlessApply
```

**Step 2: Full build**

```bash
./gradlew build
```

**Step 3: Run full test suite**

```bash
./gradlew test
```

**Step 4: Review diff**

```bash
git diff main --stat
```

Verify:
- No unintended changes
- All new files are in the correct packages
- Cerbos policies are valid YAML
- GraphQL schema changes are backward-compatible (nullable fields are safe)
- No security vulnerabilities introduced

**Step 5: Final commit if any formatting changes**

```bash
git add -A && git commit -m "style: apply spotless formatting"
```
