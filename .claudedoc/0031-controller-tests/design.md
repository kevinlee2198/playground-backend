# Design: @GraphQlTest Controller Tests

## Summary

Replace 2 existing plain Mockito unit tests (PlayerControllerTest, UserControllerTest) with `@GraphQlTest` slice tests and create new `@GraphQlTest` tests for all remaining controllers. Keep `AbstractStatisticControllerTest` as a plain unit test since it tests shared protected methods (`batchMapPlayer`, `batchMapGame`) that future sport controllers will reuse. Each `@GraphQlTest` class loads one or more controllers, mocks dependencies, and sends real GraphQL documents via `HttpGraphQlTester` — validating schema binding, argument resolution, response shape, and union/interface type resolution.

## Decisions

| Decision | Choice | Rationale |
|----------|--------|-----------|
| Scope | All operation types (queries, mutations, schema/batch mappings, subscriptions) | Full API surface coverage |
| Authentication | Mock interceptor (test `WebGraphQlInterceptor` that bridges SecurityContext → GraphQL context) | Simpler than real JWT, keeps tests focused on controller logic |
| Existing tests | Replace PlayerControllerTest + UserControllerTest; keep AbstractStatisticControllerTest | AbstractStatisticControllerTest tests shared protected methods reused by future sport controllers |
| Test depth | Happy path + key error cases per operation | Practical balance of coverage vs effort |
| Approach | Per-controller `@GraphQlTest` with shared base class | Fast, isolated, standard Spring Boot pattern |

## Architecture

```
AbstractGraphQlTest (base class)
├── @Import(GraphQLConfig.class, TestGraphQlConfiguration.class)
├── Helper: createPrincipal(userId)
├── Helper: setAuthentication(principal) → sets SecurityContextHolder
├── @AfterEach: clears SecurityContext
│
├── PlayerControllerGraphQlTest extends AbstractGraphQlTest
│   ├── @GraphQlTest(PlayerController.class)
│   ├── @MockitoBean: PlayerService, ConversionService, BlockedUserContext
│   └── Tests: player, currentPlayer, createPlayer, updatePlayer, deletePlayer
│
├── GameControllerGraphQlTest extends AbstractGraphQlTest
│   ├── @GraphQlTest(GameController.class)
│   ├── @MockitoBean: GameService, GameLifecycleService, GameMetadataService, ...
│   └── Tests: game, games, createGame, updateGame, deleteGame, startGame, endGame, ...
│
└── ... (one per controller, 18 total)
```

## Key Components

### 1. TestGraphQlConfiguration

A `@TestConfiguration` that registers a test `WebGraphQlInterceptor`. This interceptor reads the `PlaygroundPrincipal` from `SecurityContextHolder` and puts it in the GraphQL context under key `"principal"` — mirroring what the real `AuthenticationGraphQlInterceptor` does, without JWT/Keycloak dependencies.

### 2. AbstractGraphQlTest

Base class providing:
- `@Import({GraphQLConfig.class, TestGraphQlConfiguration.class})` for custom scalars (DateTime, JSON, Long), type resolvers (unions/interfaces), and the test interceptor
- `@Autowired HttpGraphQlTester graphQlTester`
- `createPrincipal(userId)` factory method
- `setAuthentication(principal)` helper that sets `SecurityContextHolder`
- `@AfterEach` cleanup of SecurityContext

### 3. Per-Controller Test Classes

Each declares:
- `@GraphQlTest(XController.class)` to load only that controller
- `@MockitoBean` for every constructor dependency
- GraphQL document strings for queries/mutations tested
- Happy path + key error cases per operation

## What Each Test Verifies

- **Schema binding**: The GraphQL document parses and maps to the correct controller method
- **Argument resolution**: `@Argument`, `@AuthenticationPrincipal`, `ScrollSubrange` resolve correctly
- **Response shape**: JSON response matches expected fields and types
- **Union/interface resolution**: Mutation results return the correct concrete type (success vs error)
- **Error cases**: Service exceptions map to the correct GraphQL error type

## What Tests Do NOT Verify

- `@PreAuthorize` enforcement (Spring Security method security isn't loaded in the slice)
- Real database queries or service logic (mocked)
- Converter logic (tested separately in converter tests)

## Subscription Tests

For `ChatSubscriptionController` and `NotificationSubscriptionController`, use `WebSocketGraphQlTester` instead of `HttpGraphQlTester`. These test that the `@SubscriptionMapping` returns a `Flux` with the correct event types.

## Existing Tests Replaced

| Old Test | Action |
|----------|--------|
| `PlayerControllerTest.java` | **Replace** with `PlayerControllerGraphQlTest.java` |
| `UserControllerTest.java` | **Replace** with `UserControllerGraphQlTest.java` |
| `AbstractStatisticControllerTest.java` | **Keep** — tests shared `batchMapPlayer`/`batchMapGame` logic for all sport controllers |

## File Layout

```
src/test/java/com/wilton/playground/
├── common/graphql/
│   ├── AbstractGraphQlTest.java
│   └── TestGraphQlConfiguration.java
├── core/controller/
│   ├── PlayerControllerGraphQlTest.java
│   ├── FeedControllerGraphQlTest.java
│   ├── GameControllerGraphQlTest.java
│   ├── GameMemberControllerGraphQlTest.java
│   ├── GameParticipantControllerGraphQlTest.java
│   └── LivestreamControllerGraphQlTest.java
├── user/controller/
│   ├── UserControllerGraphQlTest.java
│   └── FriendControllerGraphQlTest.java
├── notification/controller/
│   ├── ChatMessageControllerGraphQlTest.java
│   ├── ChatRoomControllerGraphQlTest.java
│   ├── ChatSubscriptionControllerGraphQlTest.java
│   ├── NotificationControllerGraphQlTest.java
│   ├── NotificationSubscriptionControllerGraphQlTest.java
│   └── SystemChatMessageControllerGraphQlTest.java
├── statistic/controller/
│   └── BasketballBoxScoreControllerGraphQlTest.java
└── common/
    ├── api/geo/controller/LocationControllerGraphQlTest.java
    └── file/controller/ResourceControllerGraphQlTest.java
```
