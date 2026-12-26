---
name: springboot-test-driven-development
description: Test-driven development for this Spring Boot 4 project using JUnit 5, Mockito, Spring GraphQL testing (WebGraphQlTester, HttpGraphQlTester), Testcontainers, and Gradle. Use when adding features, fixing bugs, or refactoring.
---

# Spring Boot TDD Workflow

TDD guidance for this Spring Boot 4 GraphQL project.

## Workflow

1. Write tests first (they should fail)
2. Implement minimal code to pass
3. Refactor with tests green
4. Run `./gradlew test` to verify

## Unit Tests (JUnit 5 + Mockito)

```java
class NotificationServiceImplTest {
    private NotificationServiceImpl service;

    @Mock
    private NotificationRepository notificationRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new NotificationServiceImpl(notificationRepository);
    }

    @Nested
    class GetNotifications {
        @Test
        void returnsAllNotifications() {
            Notification notification = new Notification();
            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(notification), _ -> ScrollPosition.keyset(), false));

            Window<Notification> result =
                service.getNotifications(Scrollable.ofSize(10), TestConstants.principal(1L));

            assertThat(result.getContent()).containsExactly(notification);
        }
    }
}
```

Patterns:
- Arrange-Act-Assert
- Avoid partial mocks; prefer explicit stubbing
- Use `@ParameterizedTest` for variants
- Prefer AssertJ (`assertThat`) over JUnit assertions

## GraphQL Controller Tests

Extend `AbstractGraphQlTest`, which provides the `WebGraphQlTester` as `graphQlTester`:

```java
@GraphQlTest(GameController.class)
class GameControllerGraphQlTest extends AbstractGraphQlTest {
    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    // ... a @MockitoBean for every other constructor parameter of the controller

    @Test
    void game_returnsGame() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        Game game = testGame();
        when(gameService.getGameStrict(eq(1L), eq(principal), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(testGameDto());

        graphQlTester.document("""
                query {
                    game(id: 1) {
                        id
                        sportType
                    }
                }
            """)
            .execute()
            .path("game.sportType").entity(String.class).isEqualTo("BASKETBALL");
    }
}
```

For mutations, `setAuthentication` signs the person in as well:

```java
@Test
void createGame_returnsResponse() {
    var principal = TestConstants.principal(1L);
    setAuthentication(principal);
    Game game = testGame();
    when(conversionService.convert(any(), eq(CreateGameRequest.class))).thenReturn(new CreateGameRequest());
    when(gameService.createGame(any(CreateGameRequest.class), eq(principal))).thenReturn(game);
    when(gameGraphQLDtoFactory.create(game)).thenReturn(testGameDto());

    graphQlTester.document("""
            mutation {
                createGame(input: { basketball: {
                    requestId: "%s"
                    startDate: "2026-03-09T10:00:00Z"
                    metadata: { format: FIVE_ON_FIVE }
                }}) {
                    ... on CreateGameResponse { game { id sportType } }
                }
            }
        """.formatted(UUID.randomUUID()))
        .execute()
        .path("createGame.game.sportType").entity(String.class).isEqualTo("BASKETBALL");
}
```

## Persistence Tests

```java
class GameRepositoryTest extends AbstractDataJpaTest {
    @Autowired
    private GameRepository gameRepository;

    @Test
    void findsByIds() {
        Game game = new Game();
        game.setSportType(SportType.BASKETBALL);
        game.setStartDate(Instant.parse("2026-06-01T12:00:00Z"));
        Game saved = gameRepository.save(game);

        Window<Game> result = gameRepository.findByIdIn(
            Set.of(saved.getId()), ScrollPosition.keyset(), Limit.of(10), Sort.by("id"));

        assertThat(result.getContent()).containsExactly(saved);
    }
}
```

## Integration Tests

```java
class GameIntegrationTest extends AbstractIntegrationTest {
    @Test
    void fullGameLifecycle() {
        HttpGraphQlTester tester = authenticatedTester("integ-game-lifecycle");
        // Create, start, end game through GraphQL
    }
}
```

## Spring Modulith Tests

```java
class ModularityTests {
    @Test
    void verifyModularity() {
        // Verifies module isolation and dependencies
        ApplicationModules.of(PlaygroundApplication.class, ApplicationModules.Filters.withoutModule("configuration"))
            .verify();
    }
}
```

## Assertions

- Prefer AssertJ (`assertThat`) for readability
- For GraphQL: use the tester's path assertions
- For exceptions: `assertThatThrownBy(...).isInstanceOf(...)`
- For collections: `assertThat(list).hasSize(3).extracting("name").contains("test")`

## Commands

```bash
# Run all tests
./gradlew test

# Run single test class
./gradlew test --tests "com.wilton.playground.core.controller.GameControllerGraphQlTest"

# Run single method
./gradlew test --tests "com.wilton.playground.core.controller.GameControllerGraphQlTest.game_returnsGame"
```
