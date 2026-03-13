# User/Player Domain Separation Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove `firstName`, `lastName`, `biography` from `Player`, move `biography` to `User`, and add an `updateUser` mutation.

**Architecture:** Remove duplicated identity fields from Player so User is the single source of truth. Add biography to User and expose it via a new `updateUser` mutation. Change the `me` query to fetch from the database instead of building from JWT claims.

**Tech Stack:** Spring Boot 4, Spring GraphQL, JPA/Hibernate, PostgreSQL, Flyway, JUnit 5, Mockito

**Spec:** `.claudedoc/0043-user-player-enhancement/design.md`

**Note on intermediate commits:** This is a cross-cutting refactor. Individual task commits may not compile until all tasks are complete. The build is verified in Task 10. If you prefer a single atomic commit, squash at the end.

---

## Chunk 1: Database, Entities, and Schema

### Task 1: Update Flyway V1 migration

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`

- [ ] **Step 1: Remove columns from `player` table**

Remove `first_name`, `last_name`, `biography` columns from the `player` table. Remove the `NOT NULL` constraint that was on `first_name` and `last_name`.

```sql
CREATE TABLE player
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('player_seq'),
    age                INTEGER,
    height             REAL,
    weight             REAL,
    user_id            TEXT NOT NULL,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT user_uq UNIQUE (user_id),
    CONSTRAINT fk_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);
```

- [ ] **Step 2: Add `biography` column to `playground_user` table**

Add `biography TEXT` after `display_name`:

```sql
CREATE TABLE playground_user
(
    id                 TEXT PRIMARY KEY,
    first_name         TEXT,
    last_name          TEXT,
    display_name       TEXT,
    biography          TEXT,
    email              TEXT,
    username           TEXT,
    locale             TEXT NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT playground_user_username_uq UNIQUE (username)
);
```

- [ ] **Step 3: Commit**

```bash
git add src/main/resources/db/migration/V1__initial_schema.sql
git commit -m "remove name/biography from player table, add biography to user table (#43)"
```

---

### Task 2: Update JPA entities

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/domain/Player.java`
- Modify: `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java`

- [ ] **Step 1: Remove fields from Player entity**

Remove `firstName`, `lastName`, `biography` fields, their getters/setters, and the `@NotBlank` imports. The entity should only have: `id`, `playgroundUser`, `age`, `height`, `weight`.

```java
@Entity
@Table(name = "player")
public class Player extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "player_seq_gen")
    @SequenceGenerator(name = "player_seq_gen", sequenceName = "player_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @OneToOne
    @JoinColumn(name = "user_id")
    private PlaygroundUser playgroundUser;

    @Column(name = "age")
    private Integer age;

    @Column(name = "height")
    private Float height;

    @Column(name = "weight")
    private Float weight;

    // constructors, getters, setters for the above only
}
```

Remove imports: `jakarta.validation.constraints.NotBlank`.

- [ ] **Step 2: Add biography to PlaygroundUser entity**

Add `biography` field with getter/setter:

```java
@Column(name = "biography")
private String biography;

public String getBiography() {
    return biography;
}

public void setBiography(String biography) {
    this.biography = biography;
}
```

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/wilton/playground/core/domain/Player.java src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java
git commit -m "remove name/biography from Player entity, add biography to PlaygroundUser (#43)"
```

---

### Task 3: Update GraphQL schemas

**Files:**
- Modify: `src/main/resources/graphql/player.graphqls`
- Modify: `src/main/resources/graphql/user.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`

- [ ] **Step 1: Update player.graphqls**

Remove `firstName`, `lastName`, `biography` from `Player` type. Remove them from `CreatePlayerInput` and `UpdatePlayerInput`. The `Player` type becomes:

```graphql
"""
A player in a game. Persists across games.
Physical attributes (age, height, weight) may be null if the viewer has
a blocking relationship with this player's user.
"""
type Player implements Node {
    id: ID!
    """Null when the viewer has a blocking relationship with this player's user."""
    age: Int
    """Null when the viewer has a blocking relationship with this player's user."""
    height: Float
    """Null when the viewer has a blocking relationship with this player's user."""
    weight: Float
    """Null when the viewer has a blocking relationship with this player's user."""
    user: User
}
```

`CreatePlayerInput` becomes:

```graphql
"""
Creates a new player. All fields are optional — the player's identity comes from the linked User.
"""
input CreatePlayerInput {
    age: Int
    height: Float
    weight: Float
}
```

`UpdatePlayerInput` becomes:

```graphql
"""
Updates an existing player.
Fields not specified will not be updated.
"""
input UpdatePlayerInput {
    id: ID!
    """
    Omit a field to leave it unchanged.
    Setting to null here will set it to null on the database.
    """
    age: Int
    """
    Omit a field to leave it unchanged.
    Setting to null here will set it to null on the database.
    """
    height: Float
    """
    Omit a field to leave it unchanged.
    Setting to null here will set it to null on the database.
    """
    weight: Float
}
```

- [ ] **Step 2: Update user.graphqls**

Add `biography: String` to `User` and `CurrentUser` types. Add `updateUser` types:

```graphql
type User implements Node {
    id: ID!
    username: String!
    firstName: String!
    lastName: String!
    displayName: String!
    biography: String
    player: Player
    friendship: Friendship
    """
    The user's profile picture. Null if no profile picture has been set.
    """
    profilePicture: Resource
}

type CurrentUser implements Node {
    id: ID!
    username: String!
    firstName: String!
    lastName: String!
    displayName: String!
    biography: String
    email: String!
    player: Player
    """
    The user's profile picture. Null if no profile picture has been set.
    """
    profilePicture: Resource
}
```

Add at the bottom of user.graphqls (before the result unions section):

```graphql
"""
Update the current user's profile fields.
Fields not specified will not be updated.
"""
input UpdateUserInput {
    """
    Omit to leave unchanged. Setting to null will clear the biography.
    """
    biography: String
    """
    Omit to leave unchanged. Cannot be set to null.
    """
    displayName: String
}

type UpdateUserResponse {
    user: CurrentUser!
}

union UpdateUserResult = UpdateUserResponse
```

- [ ] **Step 3: Update schema.graphqls**

Add to the `Mutation` type:

```graphql
"""
Update the current user's profile.
"""
updateUser(input: UpdateUserInput!): UpdateUserResult!
```

- [ ] **Step 4: Commit**

```bash
git add src/main/resources/graphql/player.graphqls src/main/resources/graphql/user.graphqls src/main/resources/graphql/schema.graphqls
git commit -m "update GraphQL schemas for User/Player separation (#43)"
```

---

## Chunk 2: DTOs, Converters, and Service Layer

### Task 4: Update Player DTOs

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/PlayerGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/CreatePlayerInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/UpdatePlayerInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/CreatePlayerRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/UpdatePlayerRequest.java`

- [ ] **Step 1: Update PlayerGraphQLDto**

Remove `firstName`, `lastName`, `biography` fields + getters/setters. Keep: `id`, `age`, `height`, `weight`, `userId`. The `withFieldsRedacted()` method stays the same (it already only copies `id`).

```java
public class PlayerGraphQLDto {
    private Long id;
    private Integer age;
    private Float height;
    private Float weight;
    private String userId;

    // getters/setters for above fields only

    public PlayerGraphQLDto withFieldsRedacted() {
        PlayerGraphQLDto redacted = new PlayerGraphQLDto();
        redacted.setId(this.id);
        return redacted;
    }
}
```

- [ ] **Step 2: Update CreatePlayerInputGraphQLDto**

Remove `firstName`, `lastName`, `biography`. Remove `@NotBlank` import.

```java
package com.wilton.playground.core.controller.dto;

public record CreatePlayerInputGraphQLDto(
        Integer age,
        Float height,
        Float weight) {}
```

- [ ] **Step 3: Update UpdatePlayerInputGraphQLDto**

Remove `firstName`, `lastName`, `biography`.

```java
package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record UpdatePlayerInputGraphQLDto(
        @NotNull Long id,
        ArgumentValue<Integer> age,
        ArgumentValue<Float> height,
        ArgumentValue<Float> weight) {}
```

- [ ] **Step 4: Update CreatePlayerRequest**

Remove `firstName`, `lastName`, `biography` fields + getters/setters. Keep: `age`, `height`, `weight`.

- [ ] **Step 5: Update UpdatePlayerRequest**

Remove `firstName`, `lastName`, `biography` fields + getters/setters. Keep: `id`, `age`, `height`, `weight`.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/wilton/playground/core/controller/dto/PlayerGraphQLDto.java \
  src/main/java/com/wilton/playground/core/controller/dto/CreatePlayerInputGraphQLDto.java \
  src/main/java/com/wilton/playground/core/controller/dto/UpdatePlayerInputGraphQLDto.java \
  src/main/java/com/wilton/playground/core/service/dto/CreatePlayerRequest.java \
  src/main/java/com/wilton/playground/core/service/dto/UpdatePlayerRequest.java
git commit -m "remove name/biography from Player DTOs (#43)"
```

---

### Task 5: Update Player converters and service

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/controller/converter/PlayerToPlayerGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/converter/CreatePlayerInputGraphQLDtoToCreatePlayerRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/converter/UpdatePlayerInputGraphQLDtoToUpdatePlayerRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/PlayerServiceImpl.java`

- [ ] **Step 1: Update PlayerToPlayerGraphQLDto converter**

Remove lines setting `firstName`, `lastName`, `biography`:

```java
@Override
public PlayerGraphQLDto convert(Player source) {
    PlayerGraphQLDto destination = new PlayerGraphQLDto();
    destination.setId(source.getId());
    destination.setAge(source.getAge());
    destination.setHeight(source.getHeight());
    destination.setWeight(source.getWeight());
    destination.setUserId(source.getPlaygroundUser().getId());
    return destination;
}
```

- [ ] **Step 2: Update CreatePlayerInputGraphQLDtoToCreatePlayerRequest converter**

Remove lines mapping `firstName`, `lastName`, `biography`:

```java
@Override
public @Nullable CreatePlayerRequest convert(CreatePlayerInputGraphQLDto source) {
    CreatePlayerRequest destination = new CreatePlayerRequest();
    destination.setAge(source.age());
    destination.setHeight(source.height());
    destination.setWeight(source.weight());
    return destination;
}
```

- [ ] **Step 3: Update UpdatePlayerInputGraphQLDtoToUpdatePlayerRequest converter**

Remove lines mapping `firstName`, `lastName`, `biography`:

```java
@Override
public @Nullable UpdatePlayerRequest convert(UpdatePlayerInputGraphQLDto source) {
    UpdatePlayerRequest destination = new UpdatePlayerRequest();
    destination.setId(source.id());
    destination.setAge(source.age());
    destination.setHeight(source.height());
    destination.setWeight(source.weight());
    return destination;
}
```

- [ ] **Step 4: Update PlayerServiceImpl**

In `createPlayer()`, remove lines:
```java
player.setFirstName(request.getFirstName());
player.setLastName(request.getLastName());
player.setBiography(request.getBiography());
```

In `updatePlayer()`, remove lines:
```java
callIfNotOmittedRejectNull(request.getFirstName(), existingPlayer::setFirstName, "firstName");
callIfNotOmittedRejectNull(request.getLastName(), existingPlayer::setLastName, "lastName");
callIfNotOmitted(request.getBiography(), existingPlayer::setBiography);
```

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/core/controller/converter/PlayerToPlayerGraphQLDto.java \
  src/main/java/com/wilton/playground/core/controller/converter/CreatePlayerInputGraphQLDtoToCreatePlayerRequest.java \
  src/main/java/com/wilton/playground/core/controller/converter/UpdatePlayerInputGraphQLDtoToUpdatePlayerRequest.java \
  src/main/java/com/wilton/playground/core/service/impl/PlayerServiceImpl.java
git commit -m "update Player converters and service for field removal (#43)"
```

---

### Task 6: Add User biography support and updateUser mutation

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/dto/UserGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/converter/PlaygroundUserToUserGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/UpdateUserInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/UpdateUserResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/converter/UpdateUserInputGraphQLDtoToUpdateUserRequest.java`
- Create: `src/main/java/com/wilton/playground/user/service/dto/UpdateUserRequest.java`
- Modify: `src/main/java/com/wilton/playground/user/service/PlaygroundUserService.java`
- Modify: `src/main/java/com/wilton/playground/user/service/impl/PlaygroundUserServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`

- [ ] **Step 1: Add biography to UserGraphQLDto**

Add `biography` field + getter/setter:

```java
private String biography;

public String getBiography() {
    return biography;
}

public void setBiography(String biography) {
    this.biography = biography;
}
```

- [ ] **Step 2: Update PlaygroundUserToUserGraphQLDto converter**

Add biography mapping:

```java
@Override
public @Nullable UserGraphQLDto convert(PlaygroundUser source) {
    UserGraphQLDto destination = new UserGraphQLDto();
    destination.setId(source.getId());
    destination.setUsername(source.getUsername());
    destination.setFirstName(source.getFirstName());
    destination.setLastName(source.getLastName());
    destination.setDisplayName(source.getDisplayName());
    destination.setBiography(source.getBiography());
    return destination;
}
```

- [ ] **Step 3: Create UpdateUserInputGraphQLDto**

```java
package com.wilton.playground.user.controller.dto;

import org.springframework.graphql.data.ArgumentValue;

public record UpdateUserInputGraphQLDto(
        ArgumentValue<String> biography,
        ArgumentValue<String> displayName) {}
```

- [ ] **Step 4: Create UpdateUserResponseGraphQLDto**

```java
package com.wilton.playground.user.controller.dto;

public class UpdateUserResponseGraphQLDto {
    private CurrentUserGraphQLDto user;

    public CurrentUserGraphQLDto getUser() {
        return user;
    }

    public void setUser(CurrentUserGraphQLDto user) {
        this.user = user;
    }
}
```

- [ ] **Step 5: Create UpdateUserRequest service DTO**

```java
package com.wilton.playground.user.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class UpdateUserRequest {
    private ArgumentValue<String> biography = ArgumentValue.omitted();
    private ArgumentValue<String> displayName = ArgumentValue.omitted();

    public ArgumentValue<String> getBiography() {
        return biography;
    }

    public void setBiography(ArgumentValue<String> biography) {
        this.biography = biography;
    }

    public ArgumentValue<String> getDisplayName() {
        return displayName;
    }

    public void setDisplayName(ArgumentValue<String> displayName) {
        this.displayName = displayName;
    }
}
```

- [ ] **Step 6: Create UpdateUserInputGraphQLDtoToUpdateUserRequest converter**

```java
package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UpdateUserInputGraphQLDto;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateUserInputGraphQLDtoToUpdateUserRequest
        implements Converter<UpdateUserInputGraphQLDto, UpdateUserRequest> {
    @Override
    public @Nullable UpdateUserRequest convert(UpdateUserInputGraphQLDto source) {
        UpdateUserRequest destination = new UpdateUserRequest();
        destination.setBiography(source.biography());
        destination.setDisplayName(source.displayName());
        return destination;
    }
}
```

- [ ] **Step 7: Register converter in WebConfiguration**

Add to `addFormatters()` method in alphabetical position:

```java
registry.addConverter(new UpdateUserInputGraphQLDtoToUpdateUserRequest());
```

Add import:
```java
import com.wilton.playground.user.controller.converter.UpdateUserInputGraphQLDtoToUpdateUserRequest;
```

- [ ] **Step 8: Add updateUser to PlaygroundUserService interface**

```java
PlaygroundUser updateUser(UpdateUserRequest request, PlaygroundPrincipal principal);
```

Add import:
```java
import com.wilton.playground.user.service.dto.UpdateUserRequest;
```

- [ ] **Step 9: Implement updateUser in PlaygroundUserServiceImpl**

Add method:

```java
@Override
@Transactional
public PlaygroundUser updateUser(UpdateUserRequest request, PlaygroundPrincipal principal) {
    PlaygroundUser user = playgroundUserRepository.findById(principal.id())
            .orElseThrow(() -> new ResourceNotFoundException("user", "id", principal.id()));
    callIfNotOmitted(request.getBiography(), user::setBiography);
    callIfNotOmittedRejectNull(request.getDisplayName(), user::setDisplayName, "displayName");
    return playgroundUserRepository.save(user);
}
```

Add imports:
```java
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
```

- [ ] **Step 10: Add private helper to convert UserGraphQLDto to CurrentUserGraphQLDto**

Add a private helper method in `UserController` to avoid duplicating the field-copy logic between `me` and `updateUser`:

```java
private CurrentUserGraphQLDto toCurrentUserDto(UserGraphQLDto userDto, String email) {
    CurrentUserGraphQLDto dto = new CurrentUserGraphQLDto();
    dto.setId(userDto.getId());
    dto.setUsername(userDto.getUsername());
    dto.setFirstName(userDto.getFirstName());
    dto.setLastName(userDto.getLastName());
    dto.setDisplayName(userDto.getDisplayName());
    dto.setBiography(userDto.getBiography());
    dto.setEmail(email);
    return dto;
}
```

- [ ] **Step 11: Update `me` query in UserController to fetch from database**

Change the `me` method to fetch the user from the database so `biography` is populated:

```java
@PreAuthorize("isAuthenticated()")
@QueryMapping
public CurrentUserGraphQLDto me(@AuthenticationPrincipal PlaygroundPrincipal principal) {
    PlaygroundUser user = playgroundUserService.getUserStrict(principal.id(), principal);
    UserGraphQLDto userDto = conversionService.convert(user, UserGraphQLDto.class);
    return toCurrentUserDto(userDto, principal.email());
}
```

- [ ] **Step 12: Add updateUser mutation to UserController**

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public UpdateUserResponseGraphQLDto updateUser(
        @Argument UpdateUserInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    UpdateUserRequest request = conversionService.convert(input, UpdateUserRequest.class);
    PlaygroundUser user = playgroundUserService.updateUser(request, principal);
    UserGraphQLDto userDto = conversionService.convert(user, UserGraphQLDto.class);
    UpdateUserResponseGraphQLDto response = new UpdateUserResponseGraphQLDto();
    response.setUser(toCurrentUserDto(userDto, principal.email()));
    return response;
}
```

Add imports:
```java
import com.wilton.playground.user.controller.dto.UpdateUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserResponseGraphQLDto;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
```

- [ ] **Step 13: Register `UpdateUserResult` union in ResultUnionTypeResolverConfiguration**

Add to `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java` in the `resultUnionTypeResolverConfigurer()` method, under the `// Friendship unions` section or a new `// User unions` section:

```java
// User unions
wiringBuilder.type("UpdateUserResult", b -> b.typeResolver(resolver));
```

- [ ] **Step 14: Commit**

```bash
git add src/main/java/com/wilton/playground/user/ \
  src/main/java/com/wilton/playground/configuration/WebConfiguration.java \
  src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java
git commit -m "add biography to User, add updateUser mutation (#43)"
```

---

## Chunk 3: Update Tests

### Task 7: Update Player controller tests

**Files:**
- Modify: `src/test/java/com/wilton/playground/core/controller/PlayerControllerGraphQlTest.java`
- Modify: `src/test/java/com/wilton/playground/core/controller/PlayerControllerTest.java`

- [ ] **Step 1: Update PlayerControllerGraphQlTest**

Remove all `dto.setFirstName(...)`, `dto.setLastName(...)` from test DTOs. Update GraphQL query documents to remove `firstName`/`lastName` fields — replace with `id` or `age` fields. Update assertions accordingly.

For `player_returnsPlayer()`:
```java
@Test
void player_returnsPlayer() {
    var principal = createPrincipal("user-1");
    setAuthentication(principal);

    Player player = new Player();
    player.setId(1L);

    PlayerGraphQLDto dto = new PlayerGraphQLDto();
    dto.setId(1L);
    dto.setAge(25);
    dto.setUserId("some-user");

    when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
    when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
    stubNoBlockedUsers("user-1");

    graphQlTester
            .document("""
                    query {
                      player(id: 1) {
                        id
                        age
                      }
                    }
                    """)
            .execute()
            .path("player.id")
            .entity(String.class)
            .isEqualTo("1")
            .path("player.age")
            .entity(Integer.class)
            .isEqualTo(25);
}
```

For `player_returnsNull_whenBlocked()`: remove `dto.setFirstName("John")`, query only `id`:
```java
@Test
void player_returnsNull_whenBlocked() {
    var principal = createPrincipal("viewer-1");
    setAuthentication(principal);

    Player player = new Player();
    player.setId(1L);

    PlayerGraphQLDto dto = new PlayerGraphQLDto();
    dto.setId(1L);
    dto.setUserId("blocked-user");

    when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
    when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
    stubBlockedUser("viewer-1", "blocked-user");

    graphQlTester.document("""
                    query {
                      player(id: 1) {
                        id
                      }
                    }
                    """).execute().path("player").valueIsNull();
}
```

For `currentPlayer_returnsPlayer()`: remove `dto.setFirstName("Jane")`, query `id` and `age`:
```java
@Test
void currentPlayer_returnsPlayer() {
    var principal = createPrincipal("user-2");
    setAuthentication(principal);

    Player player = new Player();
    player.setId(42L);

    PlayerGraphQLDto dto = new PlayerGraphQLDto();
    dto.setId(42L);
    dto.setAge(30);

    when(playerService.getPlayer(principal)).thenReturn(Optional.of(player));
    when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);

    graphQlTester
            .document("""
                    query {
                      currentPlayer {
                        id
                        age
                      }
                    }
                    """)
            .execute()
            .path("currentPlayer.id")
            .entity(String.class)
            .isEqualTo("42")
            .path("currentPlayer.age")
            .entity(Integer.class)
            .isEqualTo(30);
}
```

For `createPlayer_returnsResponse()`: remove `dto.setFirstName("Alice")`, update mutation input (no firstName/lastName), query `id`:
```java
@Test
void createPlayer_returnsResponse() {
    var principal = createPrincipal("user-3");
    setAuthentication(principal);

    Player player = new Player();
    player.setId(10L);

    PlayerGraphQLDto playerDto = new PlayerGraphQLDto();
    playerDto.setId(10L);

    when(conversionService.convert(any(), eq(CreatePlayerRequest.class))).thenReturn(null);
    when(playerService.createPlayer(any(), eq(principal))).thenReturn(player);
    when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(playerDto);

    graphQlTester
            .document("""
                    mutation {
                      createPlayer(input: { age: 25 }) {
                        ... on CreatePlayerResponse {
                          player {
                            id
                          }
                        }
                      }
                    }
                    """)
            .execute()
            .path("createPlayer.player.id")
            .entity(String.class)
            .isEqualTo("10");
}
```

For `createPlayer_returnsError_whenDuplicate()`: update mutation input:
```java
graphQlTester
        .document("""
                mutation {
                  createPlayer(input: { age: 25 }) {
                    ... on PlayerAlreadyExistsError {
                      message
                    }
                  }
                }
                """)
```

For `updatePlayer_returnsResponse()`: remove `dto.setFirstName("Updated")`, update input:
```java
@Test
void updatePlayer_returnsResponse() {
    var principal = createPrincipal("user-5");
    setAuthentication(principal);

    Player player = new Player();
    player.setId(20L);

    PlayerGraphQLDto playerDto = new PlayerGraphQLDto();
    playerDto.setId(20L);
    playerDto.setAge(28);

    when(conversionService.convert(any(), eq(UpdatePlayerRequest.class))).thenReturn(null);
    when(playerService.updatePlayer(any(), eq(principal))).thenReturn(player);
    when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(playerDto);

    graphQlTester
            .document("""
                    mutation {
                      updatePlayer(input: { id: 20, age: 28 }) {
                        ... on UpdatePlayerResponse {
                          player {
                            id
                            age
                          }
                        }
                      }
                    }
                    """)
            .execute()
            .path("updatePlayer.player.id")
            .entity(String.class)
            .isEqualTo("20")
            .path("updatePlayer.player.age")
            .entity(Integer.class)
            .isEqualTo(28);
}
```

- [ ] **Step 2: Update PlayerControllerTest**

Remove `dto.setFirstName("John")` from all tests. Replace `assertEquals("John", result.getFirstName())` with `assertEquals(25, result.getAge())` (set `dto.setAge(25)` first).

For `player_returnsFullDto_whenNotBlocked()`:
```java
@Test
void player_returnsFullDto_whenNotBlocked() {
    PlaygroundPrincipal principal = createPrincipal("viewer1");
    Player player = new Player();
    player.setId(1L);
    PlayerGraphQLDto dto = new PlayerGraphQLDto();
    dto.setId(1L);
    dto.setUserId("other-user");
    dto.setAge(25);

    when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
    when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
    when(blockedUserContext.isBlocked("other-user")).thenReturn(false);

    PlayerGraphQLDto result = controller.player(1L, principal, blockedUserContext);

    assertNotNull(result);
    assertEquals(25, result.getAge());
}
```

Apply same pattern to `player_returnsNull_whenBlocked()` (remove `setFirstName`) and `player_returnsFullDto_whenAnonymous()` (use `setAge(25)` + `assertEquals(25, result.getAge())`).

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/core/controller/PlayerControllerGraphQlTest.java \
  src/test/java/com/wilton/playground/core/controller/PlayerControllerTest.java
git commit -m "update Player controller tests for field removal (#43)"
```

---

### Task 8: Update User controller tests

**Files:**
- Modify: `src/test/java/com/wilton/playground/user/controller/UserControllerGraphQlTest.java`

- [ ] **Step 1: Update me test to mock database fetch**

The `me` query now fetches from the database, so the test needs to mock `playgroundUserService.getUserStrict()` and `conversionService.convert()`:

```java
@Test
void me_returnsCurrentUser() {
    var principal = createPrincipal("current-user-id");
    setAuthentication(principal);

    PlaygroundUser user = new PlaygroundUser();
    user.setId("current-user-id");

    UserGraphQLDto dto = new UserGraphQLDto();
    dto.setId("current-user-id");
    dto.setUsername("testuser");
    dto.setFirstName("Test");
    dto.setLastName("User");
    dto.setDisplayName("Test User");
    dto.setBiography("Hello world");

    when(playgroundUserService.getUserStrict(eq("current-user-id"), any())).thenReturn(user);
    when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);

    graphQlTester
            .document("""
                    query {
                      me {
                        id
                        username
                        email
                        biography
                      }
                    }
                    """)
            .execute()
            .path("me.id")
            .entity(String.class)
            .isEqualTo("current-user-id")
            .path("me.username")
            .entity(String.class)
            .isEqualTo("testuser")
            .path("me.email")
            .entity(String.class)
            .isEqualTo("test@example.com")
            .path("me.biography")
            .entity(String.class)
            .isEqualTo("Hello world");
}
```

- [ ] **Step 2: Add updateUser test**

```java
@Test
void updateUser_returnsBiography() {
    var principal = createPrincipal("user-1");
    setAuthentication(principal);

    PlaygroundUser updatedUser = new PlaygroundUser();
    updatedUser.setId("user-1");

    UserGraphQLDto dto = new UserGraphQLDto();
    dto.setId("user-1");
    dto.setUsername("testuser");
    dto.setFirstName("Test");
    dto.setLastName("User");
    dto.setDisplayName("Test User");
    dto.setBiography("New bio");

    when(conversionService.convert(any(), eq(UpdateUserRequest.class))).thenReturn(null);
    when(playgroundUserService.updateUser(any(), eq(principal))).thenReturn(updatedUser);
    when(conversionService.convert(updatedUser, UserGraphQLDto.class)).thenReturn(dto);

    graphQlTester
            .document("""
                    mutation {
                      updateUser(input: { biography: "New bio" }) {
                        ... on UpdateUserResponse {
                          user {
                            id
                            biography
                          }
                        }
                      }
                    }
                    """)
            .execute()
            .path("updateUser.user.id")
            .entity(String.class)
            .isEqualTo("user-1")
            .path("updateUser.user.biography")
            .entity(String.class)
            .isEqualTo("New bio");
}
```

Add import:
```java
import com.wilton.playground.user.service.dto.UpdateUserRequest;
```

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/user/controller/UserControllerGraphQlTest.java
git commit -m "update User controller tests, add updateUser test (#43)"
```

---

### Task 9: Update repository and integration tests

**Files:**
- Modify: `src/test/java/com/wilton/playground/core/repository/PlayerRepositoryTest.java`
- Modify: remaining test files with player test data setup (~7 files)

- [ ] **Step 1: Update PlayerRepositoryTest**

Remove `first_name` and `last_name` from SQL INSERT statements and remove assertions on those fields.

- [ ] **Step 2: Update remaining test data setup**

In each of these files, find `setFirstName(...)` and `setLastName(...)` calls on **`Player`** objects and remove them. **Do NOT** remove these calls on `PlaygroundUser` objects — those fields remain on User.

- `src/test/java/com/wilton/playground/statistic/controller/AbstractStatisticControllerTest.java`
  - Remove `player.setFirstName(...)` and `player.setLastName(...)` in `createPlayer()` helper.
  - **Also update `createPlayerDto()` method**: remove `firstName`/`lastName` parameters from its signature and remove `dto.setFirstName(...)` / `dto.setLastName(...)` inside. Update all call sites (`createPlayerDto(1L, "blocked-user", "John", "Doe")` → `createPlayerDto(1L, "blocked-user")`).
- `src/test/java/com/wilton/playground/core/service/impl/GameParticipantServiceImplTest.java`
- `src/test/java/com/wilton/playground/statistic/service/impl/BasketballBoxScoreServiceImplTest.java`
- `src/test/java/com/wilton/playground/statistic/repository/BasketballBoxScoreRepositoryTest.java`
- `src/test/java/com/wilton/playground/common/repository/keyset/KeysetPaginationIntegrationTest.java`
- `src/test/java/com/wilton/playground/core/repository/TeamInstanceRepositoryTest.java`

For files using SQL INSERT (repository tests), remove the `first_name` and `last_name` columns and values from the INSERT statement.

For files using Java `player.setFirstName(...)` / `player.setLastName(...)`, remove those lines.

**Note:** `FriendshipRepositoryTest` calls `setFirstName`/`setLastName` on `PlaygroundUser`, not `Player` — no changes needed there.

- [ ] **Step 3: Commit**

```bash
git add src/test/
git commit -m "update all test fixtures for Player field removal (#43)"
```

---

### Task 10: Build verification

- [ ] **Step 1: Run spotlessApply**

```bash
./gradlew spotlessApply
```

- [ ] **Step 2: Run full test suite**

```bash
./gradlew test
```

Expected: All tests pass.

- [ ] **Step 3: Fix any compilation or test failures**

Address any remaining references to `Player.firstName`, `Player.lastName`, or `Player.biography` that were missed.

- [ ] **Step 4: Final commit if spotless made changes**

```bash
git add -A
git commit -m "format code (#43)"
```
