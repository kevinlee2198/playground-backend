# @GraphQlTest Controller Tests Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Create @GraphQlTest slice tests for all 18 controllers, replacing 2 existing plain unit tests (keeping AbstractStatisticControllerTest).

**Architecture:** Per-controller @GraphQlTest with shared base class (AbstractGraphQlTest), test WebGraphQlInterceptor to bridge SecurityContext to GraphQL context, GraphQLConfig imported for custom scalars and type resolvers.

**Tech Stack:** Spring Boot 4 @GraphQlTest, HttpGraphQlTester, JUnit 5, Mockito (@MockitoBean), StepVerifier (subscriptions)

---

## Task 1: Test Infrastructure

**Files:**
- Create: `src/test/java/com/wilton/playground/common/graphql/TestGraphQlConfiguration.java`
- Create: `src/test/java/com/wilton/playground/common/graphql/AbstractGraphQlTest.java`

**Step 1: Write TestGraphQlConfiguration**

```java
package com.wilton.playground.common.graphql;

import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.security.core.context.SecurityContextHolder;

@TestConfiguration
public class TestGraphQlConfiguration {

    @Bean
    public WebGraphQlInterceptor testAuthInterceptor() {
        return (request, chain) -> {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null
                    && authentication.getPrincipal() instanceof PlaygroundPrincipal principal) {
                request.configureExecutionInput((executionInput, builder) -> builder.graphQLContext(
                                ctx -> ctx.put("principal", principal))
                        .build());
            }
            return chain.next(request);
        };
    }
}
```

**Step 2: Write AbstractGraphQlTest**

```java
package com.wilton.playground.common.graphql;

import com.wilton.playground.configuration.graphql.GraphQLConfig;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;

@Import({GraphQLConfig.class, TestGraphQlConfiguration.class})
public abstract class AbstractGraphQlTest {

    @Autowired
    protected HttpGraphQlTester graphQlTester;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    protected void setAuthentication(PlaygroundPrincipal principal) {
        var auth = new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    protected PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-USER")),
                Locale.US);
    }
}
```

**Step 3: Verify compilation**

Run: `./gradlew compileTestJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/test/java/com/wilton/playground/common/graphql/
git commit -m "add @GraphQlTest infrastructure: base class and test interceptor config"
```

---

## Task 2: PlayerControllerGraphQlTest (Reference Pattern)

This is the REFERENCE task. All subsequent controller test tasks follow this exact pattern.

**Files:**
- Create: `src/test/java/com/wilton/playground/core/controller/PlayerControllerGraphQlTest.java`
- Delete: `src/test/java/com/wilton/playground/core/controller/PlayerControllerTest.java`

**Step 1: Write the full test class**

```java
package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.CreatePlayerRequest;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import com.wilton.playground.user.service.BlockedUserContext;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.graphql.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(PlayerController.class)
class PlayerControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private BlockedUserContext blockedUserContext;

    // --- player query ---

    @Test
    void player_returnsPlayer() {
        setAuthentication(createPrincipal("viewer1"));

        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setFirstName("John");
        dto.setLastName("Doe");
        dto.setUserId("other-user");

        when(playerService.getPlayerStrict(eq(1L), any())).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        when(blockedUserContext.isBlocked("viewer1", "other-user")).thenReturn(false);

        graphQlTester
                .document("{ player(id: 1) { id firstName lastName } }")
                .execute()
                .path("player.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("player.firstName")
                .entity(String.class)
                .isEqualTo("John")
                .path("player.lastName")
                .entity(String.class)
                .isEqualTo("Doe");
    }

    @Test
    void player_returnsNull_whenBlocked() {
        setAuthentication(createPrincipal("viewer1"));

        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setUserId("blocked-user");

        when(playerService.getPlayerStrict(eq(1L), any())).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        when(blockedUserContext.isBlocked("viewer1", "blocked-user")).thenReturn(true);

        graphQlTester
                .document("{ player(id: 1) { id } }")
                .execute()
                .path("player")
                .valueIsNull();
    }

    // --- currentPlayer query ---

    @Test
    void currentPlayer_returnsPlayer() {
        var principal = createPrincipal("user1");
        setAuthentication(principal);

        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setFirstName("John");

        when(playerService.getPlayer(any())).thenReturn(java.util.Optional.of(player));
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document("{ currentPlayer { id firstName } }")
                .execute()
                .path("currentPlayer.id")
                .entity(String.class)
                .isEqualTo("1");
    }

    // --- createPlayer mutation ---

    @Test
    void createPlayer_returnsResponse() {
        setAuthentication(createPrincipal("user1"));

        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto playerDto = new PlayerGraphQLDto();
        playerDto.setId(1L);
        playerDto.setFirstName("John");

        when(conversionService.convert(any(), eq(CreatePlayerRequest.class)))
                .thenReturn(null); // controller passes this to service
        when(playerService.createPlayer(any(), any())).thenReturn(player);
        when(conversionService.convert(any(Player.class), eq(PlayerGraphQLDto.class)))
                .thenReturn(playerDto);

        graphQlTester
                .document(
                        """
                mutation {
                    createPlayer(input: { firstName: "John", lastName: "Doe" }) {
                        ... on CreatePlayerResponse { player { id firstName } }
                        ... on PlayerAlreadyExistsError { message }
                    }
                }
                """)
                .execute()
                .path("createPlayer.player.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("createPlayer.player.firstName")
                .entity(String.class)
                .isEqualTo("John");
    }

    @Test
    void createPlayer_returnsError_whenDuplicate() {
        setAuthentication(createPrincipal("user1"));

        when(conversionService.convert(any(), eq(CreatePlayerRequest.class)))
                .thenReturn(null);
        when(playerService.createPlayer(any(), any()))
                .thenThrow(new DataIntegrityViolationException("Player already exists"));

        graphQlTester
                .document(
                        """
                mutation {
                    createPlayer(input: { firstName: "John", lastName: "Doe" }) {
                        ... on CreatePlayerResponse { player { id } }
                        ... on PlayerAlreadyExistsError { message }
                    }
                }
                """)
                .execute()
                .path("createPlayer.message")
                .entity(String.class)
                .isEqualTo("Player already exists");
    }

    // --- updatePlayer mutation ---

    @Test
    void updatePlayer_returnsResponse() {
        setAuthentication(createPrincipal("user1"));

        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto playerDto = new PlayerGraphQLDto();
        playerDto.setId(1L);
        playerDto.setFirstName("Updated");

        when(conversionService.convert(any(), eq(UpdatePlayerRequest.class)))
                .thenReturn(null);
        when(playerService.updatePlayer(any(), any())).thenReturn(player);
        when(conversionService.convert(any(Player.class), eq(PlayerGraphQLDto.class)))
                .thenReturn(playerDto);

        graphQlTester
                .document(
                        """
                mutation {
                    updatePlayer(input: { id: 1, firstName: "Updated" }) {
                        ... on UpdatePlayerResponse { player { id firstName } }
                        ... on PlayerNotFoundError { message playerId }
                    }
                }
                """)
                .execute()
                .path("updatePlayer.player.firstName")
                .entity(String.class)
                .isEqualTo("Updated");
    }

    @Test
    void updatePlayer_returnsError_whenNotFound() {
        setAuthentication(createPrincipal("user1"));

        when(conversionService.convert(any(), eq(UpdatePlayerRequest.class)))
                .thenReturn(null);
        when(playerService.updatePlayer(any(), any()))
                .thenThrow(new ResourceNotFoundException("player", "id", 99L));

        graphQlTester
                .document(
                        """
                mutation {
                    updatePlayer(input: { id: 99 }) {
                        ... on UpdatePlayerResponse { player { id } }
                        ... on PlayerNotFoundError { message playerId }
                    }
                }
                """)
                .execute()
                .path("updatePlayer.playerId")
                .entity(String.class)
                .isEqualTo("99");
    }

    // --- deletePlayer mutation ---

    @Test
    void deletePlayer_returnsResponse() {
        setAuthentication(createPrincipal("user1"));

        graphQlTester
                .document(
                        """
                mutation {
                    deletePlayer(input: { id: 1 }) {
                        ... on DeletePlayerResponse { id }
                        ... on PlayerNotFoundError { message }
                    }
                }
                """)
                .execute()
                .path("deletePlayer.id")
                .entity(String.class)
                .isEqualTo("1");
    }

    @Test
    void deletePlayer_returnsError_whenNotFound() {
        setAuthentication(createPrincipal("user1"));

        Mockito.doThrow(new ResourceNotFoundException("player", "id", 99L))
                .when(playerService)
                .deletePlayer(eq(99L), any());

        graphQlTester
                .document(
                        """
                mutation {
                    deletePlayer(input: { id: 99 }) {
                        ... on DeletePlayerResponse { id }
                        ... on PlayerNotFoundError { message playerId }
                    }
                }
                """)
                .execute()
                .path("deletePlayer.message")
                .entity(String.class)
                .matches(msg -> msg.contains("player"));
    }
}
```

**Step 2: Run the new test**

Run: `./gradlew test --tests "com.wilton.playground.core.controller.PlayerControllerGraphQlTest"`
Expected: All tests PASS

> **Note:** If tests fail due to GraphQL argument binding or ConversionService conflicts, debug and fix. Common issues:
> - `ConversionService` mock interfering with GraphQL argument resolution — may need `@SpyBean` or a real FormattingConversionService with selective stubbing
> - Custom scalar types not being resolved — verify `GraphQLConfig` is imported correctly
> - `@AuthenticationPrincipal` not resolving — verify `SecurityContextHolder` is set before `graphQlTester.execute()`

**Step 3: Delete old test**

Delete: `src/test/java/com/wilton/playground/core/controller/PlayerControllerTest.java`

**Step 4: Run all tests**

Run: `./gradlew test`
Expected: BUILD SUCCESSFUL

**Step 5: Commit**

```bash
git add src/test/java/com/wilton/playground/core/controller/
git commit -m "replace PlayerControllerTest with @GraphQlTest version"
```

---

## Task 3: UserControllerGraphQlTest

**Files:**
- Create: `src/test/java/com/wilton/playground/user/controller/UserControllerGraphQlTest.java`
- Delete: `src/test/java/com/wilton/playground/user/controller/UserControllerTest.java`

**Annotation:** `@GraphQlTest(UserController.class)`

**Mocks:**
- `PlaygroundUserService`
- `PlayerService`
- `ConversionService`
- `BlockedUserContext`

**Tests:**

1. `user_byId_returnsUser` — Query `user(input: { id: "uid1" })`, mock `playgroundUserService.getUserStrict(...)`, assert fields
2. `user_byUsername_returnsUser` — Query `user(input: { username: "testuser" })`, same pattern
3. `user_returnsNull_whenBlocked` — Mock `blockedUserContext.isBlocked()` returns true, assert null
4. `me_returnsCurrentUser` — Query `me { id username email }`, mock service, assert email field (CurrentUser-specific)
5. `searchUsers_returnsResults` — Query `searchUsers(input: { query: "test" }, first: 10)`, mock returns `Window<PlaygroundUser>`, assert connection shape

**GraphQL documents:**

```graphql
# user query (by id)
{ user(input: { id: "uid1" }) { id username firstName lastName displayName } }

# user query (by username)
{ user(input: { username: "testuser" }) { id username } }

# me query
{ me { id username email firstName lastName } }

# searchUsers query
query { searchUsers(input: { query: "test" }, first: 10) { edges { node { id username } } pageInfo { hasNextPage } } }
```

**Step 1:** Write test class following Task 2 pattern
**Step 2:** Run: `./gradlew test --tests "com.wilton.playground.user.controller.UserControllerGraphQlTest"`
**Step 3:** Delete old `UserControllerTest.java`
**Step 4:** Run: `./gradlew test` — all pass
**Step 5:** Commit: `"replace UserControllerTest with @GraphQlTest version"`

---

## Task 4: GameControllerGraphQlTest

**Annotation:** `@GraphQlTest(GameController.class)`

**Mocks:**
- `GameService`
- `GameLifecycleService`
- `GameMetadataService`
- `FriendsActivityFeedService`
- `ConversionService`

**Tests:**

1. `game_returnsGame` — Query single game by ID
2. `games_returnsPaginatedResults` — Query with filter, sort, pagination args
3. `createGame_returnsResponse` — Basketball game creation happy path
4. `createGame_returnsError_invalidSportConfig` — Throws `IllegalArgumentException`
5. `updateGame_returnsResponse` — Happy path
6. `updateGame_returnsError_gameNotFound` — Throws `ResourceNotFoundException`
7. `deleteGame_returnsResponse` — Happy path
8. `deleteGame_returnsError_gameNotFound` — Throws `ResourceNotFoundException`
9. `startGame_returnsResponse` — Happy path
10. `startGame_returnsError_invalidTransition` — Throws `InvalidGameStatusTransitionException`
11. `endGame_returnsResponse` — Happy path
12. `finalizeGameResults_returnsResponse` — Happy path
13. `unfinalizeGameResults_returnsResponse` — Happy path

**Key GraphQL documents:**

```graphql
# game query
{ game(id: 1) { id description sportType gameStatus } }

# games query with pagination
query { games(input: { sportType: BASKETBALL }, sort: [{ field: START_DATE, direction: DESC }], first: 10) { edges { node { id sportType } } pageInfo { hasNextPage } } }

# createGame mutation (basketball)
mutation { createGame(input: { basketball: { startDate: "2026-01-01T00:00:00Z", metadata: { subtype: FIVE_ON_FIVE } } }) { ... on CreateGameResponse { game { id sportType } } ... on InvalidSportConfigError { message } } }

# startGame mutation
mutation { startGame(input: { id: 1 }) { ... on StartGameResponse { game { id gameStatus } } ... on GameNotFoundError { message gameId } ... on InvalidGameStatusTransitionError { message currentStatus } } }
```

**Mock notes:**
- `gameMetadataService.getSubtype(game)` is called by private `toGameGraphQLDto()` — mock it
- `conversionService.convert(game, GameGraphQLDto.class)` returns the DTO
- For `games` query: mock `conversionService.convert(input, QueryGameRequest.class)` and `gameService.getGames(...)` returning `Window.from(...)`

**Step 1:** Write test class
**Step 2:** Run: `./gradlew test --tests "com.wilton.playground.core.controller.GameControllerGraphQlTest"`
**Step 3:** Fix any issues
**Step 4:** Commit: `"add GameControllerGraphQlTest"`

---

## Task 5: FeedControllerGraphQlTest

**Annotation:** `@GraphQlTest(FeedController.class)`

**Mocks:**
- `FriendsActivityFeedService`
- `GameMetadataService`
- `ConversionService`

**Tests:**

1. `friendsActivityFeed_returnsGames` — Paginated feed query, mock returns `Window<Game>`

**GraphQL document:**

```graphql
query { friendsActivityFeed(first: 10) { edges { node { id sportType } } pageInfo { hasNextPage } } }
```

**Step 1-4:** Write, run, fix, commit: `"add FeedControllerGraphQlTest"`

---

## Task 6: GameMemberControllerGraphQlTest

**Annotation:** `@GraphQlTest({GameMemberController.class, GameController.class})`

> Loads GameController too so we can query `game(id) { members { ... } }` to trigger the SchemaMapping.

**Mocks:**
- `GameMemberService`
- `GameService`
- `GameLifecycleService`
- `GameMetadataService`
- `FriendsActivityFeedService`
- `ConversionService`

**Tests:**

1. `members_returnsPaginatedMembers` — `game(id: 1) { members(first: 10) { edges { node { id role } } } }`
2. `viewerGameRole_returnsRole` — `game(id: 1) { viewerGameRole }`
3. `addGameEditor_returnsResponse` — Happy path mutation
4. `addGameEditor_returnsError_gameNotFound` — `ResourceNotFoundException` mapped to `GameNotFoundError`
5. `removeGameEditor_returnsResponse` — Happy path
6. `transferGameOwnership_returnsResponse` — Happy path

**Key mutations:**

```graphql
mutation { addGameEditor(input: { gameId: 1, userId: "user2" }) { ... on AddGameEditorResponse { gameMember { id role } } ... on GameNotFoundError { message } ... on UserNotFoundError { message } } }

mutation { transferGameOwnership(input: { gameId: 1, newOwnerId: "user2" }) { ... on TransferGameOwnershipResponse { gameMember { id role } } ... on GameNotFoundError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add GameMemberControllerGraphQlTest"`

---

## Task 7: GameParticipantControllerGraphQlTest

**Annotation:** `@GraphQlTest({GameParticipantController.class, GameController.class})`

> Loads GameController for `game(id) { participants { ... } }` SchemaMapping.

**Mocks:**
- `GameParticipantService`
- `GameService`
- `GameLifecycleService`
- `GameMetadataService`
- `FriendsActivityFeedService`
- `PlayerService`
- `ParticipantMetadataService`
- `ConversionService`
- `BlockedUserContext`

**Tests:**

1. `participants_returnsTeamInstances` — SchemaMapping for team sport
2. `participants_returnsIndividualParticipants` — SchemaMapping for individual sport
3. `addGameParticipant_team_returnsResponse` — Add team instance
4. `addGameParticipant_individual_returnsResponse` — Add individual
5. `addGameParticipants_returnsResponse` — Bulk add
6. `updateGameParticipant_returnsResponse` — Update participant
7. `removeGameParticipant_returnsResponse` — Remove participant
8. `addPlayerToTeamInstance_returnsResponse` — Add player to team
9. `removePlayerFromTeamInstance_returnsResponse` — Remove player from team

**Key mutations:**

```graphql
mutation { addGameParticipant(input: { team: { gameId: 1, name: "Team A" } }) { ... on AddGameParticipantResponse { participant { ... on TeamInstance { id name } } } ... on GameNotFoundError { message } } }

mutation { addPlayerToTeamInstance(input: { teamInstanceId: 1, playerId: 1 }) { ... on AddPlayerToTeamInstanceResponse { teamInstance { id name } } ... on TeamInstanceNotFoundError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add GameParticipantControllerGraphQlTest"`

---

## Task 8: LivestreamControllerGraphQlTest

**Annotation:** `@GraphQlTest({LivestreamController.class, GameController.class})`

**Mocks:**
- `LivestreamService`
- `ConversionService`
- `GameService`
- `GameLifecycleService`
- `GameMetadataService`
- `FriendsActivityFeedService`

**Tests:**

1. `livestreams_returnsLivestreams` — SchemaMapping `game(id: 1) { livestreams(first: 10) { ... } }`
2. `startLivestream_returnsResponse` — Happy path
3. `startLivestream_returnsError_gameNotFound` — Error case
4. `endLivestream_returnsResponse` — Happy path
5. `updateLivestream_returnsResponse` — Happy path

**Key mutations:**

```graphql
mutation { startLivestream(input: { gameId: 1, provider: YOUTUBE, title: "My Stream", streamUrl: "https://youtube.com/live/abc" }) { ... on StartLivestreamResponse { livestream { id provider status title } } ... on GameNotFoundError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add LivestreamControllerGraphQlTest"`

---

## Task 9: FriendControllerGraphQlTest

**Annotation:** `@GraphQlTest(FriendController.class)`

**Mocks:**
- `FriendshipService`
- `ConversionService`

**Tests:**

1. `friendships_returnsPaginatedResults` — Query with filter
2. `sendFriendRequest_returnsResponse` — Happy path
3. `sendFriendRequest_returnsError_userNotFound` — Error case
4. `acceptFriendRequest_returnsResponse` — Happy path
5. `declineFriendRequest_returnsResponse` — Happy path
6. `unfriend_returnsResponse` — Happy path
7. `cancelFriendRequest_returnsResponse` — Happy path
8. `blockUser_returnsResponse` — Happy path
9. `unblockUser_returnsResponse` — Happy path

**Key GraphQL documents:**

```graphql
query { friendships(input: { status: ACCEPTED }, first: 10) { edges { node { id status } } } }

mutation { sendFriendRequest(input: { userId: "user2" }) { ... on SendFriendRequestResponse { friendship { id status } } ... on UserNotFoundError { message } ... on SelfActionError { message } ... on FriendshipAlreadyExistsError { message } ... on UserBlockedYouError { message } } }

mutation { blockUser(input: { userId: "user2" }) { ... on BlockUserResponse { friendship { id status } } ... on UserNotFoundError { message } ... on SelfActionError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add FriendControllerGraphQlTest"`

---

## Task 10: ChatRoomControllerGraphQlTest

**Annotation:** `@GraphQlTest(ChatRoomController.class)`

**Mocks:**
- `ChatRoomService`
- `ConversionService`

**Tests:**

1. `chatRoom_returnsChatRoom` — Query by ID
2. `directMessageChatRoom_returnsChatRoom` — Query DM by userId
3. `chatRooms_returnsPaginatedResults` — List user's rooms
4. `createDirectMessage_returnsResponse` — Happy path
5. `createGroupChat_returnsResponse` — Happy path
6. `addChatRoomMember_returnsResponse` — Happy path
7. `removeChatRoomMember_returnsResponse` — Happy path
8. `removeChatRoomMember_returnsError_cannotRemoveOwner` — Error case
9. `renameChatRoom_returnsResponse` — Happy path
10. `leaveChatRoom_returnsResponse` — Happy path
11. `updateChatRoomMemberRole_returnsResponse` — Happy path

**Key GraphQL documents:**

```graphql
{ chatRoom(id: 1) { ... on DirectMessageChatRoom { id } ... on GroupChatRoom { id name } } }

{ chatRooms(first: 10) { edges { node { ... on GroupChatRoom { id name } ... on DirectMessageChatRoom { id } } } } }

mutation { createGroupChat(input: { name: "Test Group", memberUserIds: ["user2", "user3"] }) { ... on CreateGroupChatResponse { chatRoom { ... on GroupChatRoom { id name } } } ... on UserNotFoundError { message } } }

mutation { renameChatRoom(input: { chatRoomId: 1, name: "New Name" }) { ... on RenameChatRoomResponse { chatRoom { ... on GroupChatRoom { name } } } ... on ChatRoomNotFoundError { message } ... on InsufficientRoleError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add ChatRoomControllerGraphQlTest"`

---

## Task 11: ChatMessageControllerGraphQlTest

**Annotation:** `@GraphQlTest({ChatMessageController.class, ChatRoomController.class})`

> Loads ChatRoomController for `chatRoom(id) { chatMessages { ... } }` SchemaMapping.

**Mocks:**
- `ChatMessageService`
- `ChatRoomService`
- `ConversionService`

**Tests:**

1. `chatMessages_returnsPaginatedMessages` — SchemaMapping `chatRoom(id: 1) { chatMessages(last: 20) { ... } }`
2. `sendChatMessage_text_returnsResponse` — Send text message
3. `sendChatMessage_media_returnsResponse` — Send media message
4. `updateChatMessage_returnsResponse` — Happy path
5. `updateChatMessage_returnsError_messageNotEditable` — Error case
6. `deleteChatMessage_returnsResponse` — Happy path

**Key GraphQL documents:**

```graphql
mutation { sendChatMessage(input: { chatRoomId: 1, text: { content: "Hello!" } }) { ... on SendChatMessageResponse { chatMessage { ... on TextChatMessage { id content } } } ... on ChatRoomNotFoundError { message } } }

mutation { updateChatMessage(input: { chatMessageId: 1, content: "Updated" }) { ... on UpdateChatMessageResponse { chatMessage { ... on TextChatMessage { id content } } } ... on MessageNotEditableError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add ChatMessageControllerGraphQlTest"`

---

## Task 12: SystemChatMessageControllerGraphQlTest

**Annotation:** `@GraphQlTest(SystemChatMessageController.class)`

> This controller only has `@BatchMapping` methods for `MemberJoinedChatMessage.member` and `MemberLeftChatMessage.member`. These resolve nested fields on system chat message types. Since there's no query that returns these types directly from this controller, we test the batch mapping logic as unit tests.

**Mocks:**
- `PlaygroundUserService`
- `ConversionService`

**Tests:**

Since BatchMapping methods can't be triggered in isolation (no parent query), test via direct method invocation (unit test style) within the @GraphQlTest class. This verifies the controller's bean wiring while testing the logic directly.

1. `memberJoinedMember_resolvesUsers` — Call method directly, verify user resolution
2. `memberLeftMember_resolvesUsers` — Same pattern

**Alternative approach:** If direct invocation is preferred, keep as a plain unit test (no @GraphQlTest). The executing agent should decide based on what compiles and passes.

**Step 1-4:** Write, run, fix, commit: `"add SystemChatMessageControllerGraphQlTest"`

---

## Task 13: ChatSubscriptionControllerGraphQlTest

**Annotation:** `@GraphQlTest(ChatSubscriptionController.class)`

**Mocks:**
- `ChatEventPublisher`
- `ChatMessageService`
- `ChatRoomService`
- `ConversionService`

**Tests:**

For subscriptions, `HttpGraphQlTester` does not support `executeSubscription()`. Use one of:
- **Option A:** Inject the controller directly and test the Flux method
- **Option B:** Use `ExecutionGraphQlService` with `GraphQlTester` wrapper

Prefer Option A for simplicity:

1. `chatEvents_streamsEvents` — Mock `chatEventPublisher.getChatEventsForUser("user1")` returns `Flux.just(event)`, call `controller.chatEvents(principal)`, verify with `StepVerifier`

```java
@Autowired
private ChatSubscriptionController controller;

@Test
void chatEvents_streamsEvents() {
    var principal = createPrincipal("user1");
    ChatMessageSentEventGraphQLDto event = new ChatMessageSentEventGraphQLDto();
    // set event fields...

    when(chatEventPublisher.getChatEventsForUser("user1"))
            .thenReturn(Flux.just(event));

    StepVerifier.create(controller.chatEvents(principal))
            .expectNextCount(1)
            .verifyComplete();
}
```

**Step 1-4:** Write, run, fix, commit: `"add ChatSubscriptionControllerGraphQlTest"`

---

## Task 14: NotificationControllerGraphQlTest

**Annotation:** `@GraphQlTest(NotificationController.class)`

**Mocks:**
- `NotificationService`
- `PlaygroundUserService`
- `GameService`
- `GameMetadataService`
- `ConversionService`

**Tests:**

1. `notifications_returnsPaginatedResults` — Query notifications
2. `readNotifications_returnsResponse` — Mark as read

**Key GraphQL documents:**

```graphql
query { notifications(first: 10) { edges { node { ... on FriendRequestReceivedNotification { id isRead } ... on FriendRequestAcceptedNotification { id isRead } ... on GameStartedNotification { id isRead } } } pageInfo { hasNextPage } } }

mutation { readNotifications(input: { notificationIds: [1, 2, 3] }) { ... on ReadNotificationsResponse { notifications { ... on FriendRequestReceivedNotification { id isRead } } } ... on NotificationNotFoundError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add NotificationControllerGraphQlTest"`

---

## Task 15: NotificationSubscriptionControllerGraphQlTest

**Annotation:** `@GraphQlTest(NotificationSubscriptionController.class)`

**Mocks:**
- `NotificationEventPublisher`
- `NotificationService`
- `ConversionService`

**Tests:**

1. `notificationEvents_streamsEvents` — Same pattern as Task 13 (direct method invocation with StepVerifier)

**Step 1-4:** Write, run, fix, commit: `"add NotificationSubscriptionControllerGraphQlTest"`

---

## Task 16: BasketballBoxScoreControllerGraphQlTest

**Annotation:** `@GraphQlTest(BasketballBoxScoreController.class)`

**Mocks:**
- `BasketballBoxScoreService`
- `PlayerService`
- `GameService`
- `GameMetadataService`
- `ConversionService`
- `BlockedUserContext`

**Tests:**

1. `basketballBoxScores_returnsPaginatedResults` — Query with filter and sort
2. `saveBasketballBoxScore_returnsResponse` — Save single box score
3. `saveBasketballBoxScores_returnsResponse` — Bulk save

**Key GraphQL documents:**

```graphql
query { basketballBoxScores(input: { gameId: 1 }, sort: [{ field: POINTS, direction: DESC }], first: 10) { edges { node { id points assists totalRebounds } } } }

mutation { saveBasketballBoxScore(input: { gameId: 1, playerId: 1, points: 25, assists: 5, offensiveRebounds: 3, defensiveRebounds: 7, steals: 2, blocks: 1, turnovers: 3, personalFouls: 2, threePointFieldGoalsMade: 3, threePointFieldGoalsAttempted: 8, twoPointFieldGoalsMade: 5, twoPointFieldGoalsAttempted: 10, freeThrowsMade: 4, freeThrowsAttempted: 5 }) { ... on SaveBasketballBoxScoreResponse { basketballBoxScore { id points } } ... on GameNotFoundError { message } ... on PlayerNotFoundError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add BasketballBoxScoreControllerGraphQlTest"`

---

## Task 17: LocationControllerGraphQlTest

**Annotation:** `@GraphQlTest({LocationController.class, GameController.class})`

> Loads GameController because `Game` implements `HasLocation` — we can query `game(id) { location { ... } }` to trigger the BatchMapping.

**Mocks:**
- `LocationService`
- `ConversionService`
- `GameService`
- `GameLifecycleService`
- `GameMetadataService`
- `FriendsActivityFeedService`

**Tests:**

1. `location_resolvesFromGame` — Query `game(id: 1) { location { id name address { city } coordinates { latitude longitude } } }`

**Step 1-4:** Write, run, fix, commit: `"add LocationControllerGraphQlTest"`

---

## Task 18: ResourceControllerGraphQlTest

**Annotation:** `@GraphQlTest({ResourceController.class, GameController.class})`

> Loads GameController for `game(id) { media { ... } }` SchemaMapping.

**Mocks:**
- `ResourceService`
- `ConversionService`
- `GameService`
- `GameLifecycleService`
- `GameMetadataService`
- `FriendsActivityFeedService`

**Tests:**

1. `requestUpload_returnsResponse` — Request presigned URL
2. `confirmUpload_returnsResponse` — Confirm upload
3. `deleteResource_returnsResponse` — Delete resource
4. `gameMedia_returnsPaginatedResults` — SchemaMapping `game(id: 1) { media(first: 10) { ... } }`

**Key GraphQL documents:**

```graphql
mutation { requestUpload(input: { filename: "photo.jpg", mimeType: "image/jpeg", size: 1024, context: { gameMedia: { gameId: 1 } } }) { ... on RequestUploadResponse { uploadUrl resourceId } ... on InvalidUploadContextError { message } } }

mutation { confirmUpload(input: { resourceId: 1 }) { ... on ConfirmUploadResponse { resource { ... on ImageResource { id filename width height } } } ... on ResourceNotFoundError { message } } }
```

**Step 1-4:** Write, run, fix, commit: `"add ResourceControllerGraphQlTest"`

---

## Task 19: Final Verification and Cleanup

**Step 1: Run all tests**

Run: `./gradlew test`
Expected: ALL PASS

**Step 2: Verify old tests are deleted**

Confirm these files no longer exist:
- `src/test/java/com/wilton/playground/core/controller/PlayerControllerTest.java`
- `src/test/java/com/wilton/playground/user/controller/UserControllerTest.java`

Confirm this file STILL exists (kept intentionally):
- `src/test/java/com/wilton/playground/statistic/controller/AbstractStatisticControllerTest.java`

**Step 3: Run formatting**

Run: `./gradlew spotlessApply`

**Step 4: Final test run**

Run: `./gradlew test`
Expected: ALL PASS

**Step 5: Commit**

```bash
git add -A
git commit -m "format: spotlessApply after controller test migration"
```

---

## Important Notes for the Executing Agent

### ConversionService Mocking

The `ConversionService` is used by both controllers (domain conversion) and Spring GraphQL (argument binding). If mocking it via `@MockitoBean` breaks argument resolution:

**Fix:** Replace `@MockitoBean ConversionService` with a real `DefaultFormattingConversionService` wrapped with Mockito spy, or import the needed converters.

### GraphQL ID Type

In GraphQL, `ID` is a String. When asserting: `.path("player.id").entity(String.class).isEqualTo("1")` (String, not Long).

### Pagination (Window) Testing

For queries returning cursor-based connections, mock the service to return `Window.from(list, i -> ScrollPosition.offset(), hasNext)`:

```java
Window<Game> window = Window.from(List.of(game), i -> ScrollPosition.offset(), false);
when(gameService.getGames(any(), any(), any())).thenReturn(window);
```

Then assert the connection shape:
```java
.path("games.edges[0].node.id").entity(String.class).isEqualTo("1")
.path("games.pageInfo.hasNextPage").entity(Boolean.class).isEqualTo(false)
```

### Union Type Testing

Mutations return union types. The mock determines which branch the controller returns. For success: mock service to succeed. For error: mock service to throw the mapped exception. Assert the correct fragment fields.

### @PreAuthorize Not Enforced

`@GraphQlTest` does not load Spring Security method security. `@PreAuthorize("isAuthenticated()")` won't be enforced. Tests focus on controller logic, not authorization. This is by design.

### Subscription Testing

`HttpGraphQlTester` does not support `executeSubscription()`. Test subscription controllers by injecting the controller directly and verifying the returned `Flux` with `StepVerifier`.

### Multi-Controller Loading

When a test needs to trigger a SchemaMapping/BatchMapping that resolves a field on a type returned by another controller, load both controllers in `@GraphQlTest({ControllerA.class, ControllerB.class})` and mock ALL dependencies of BOTH controllers.
