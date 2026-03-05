---
name: springboot-test-driven-development
description: Test-driven development for this Spring Boot 4 project using JUnit 5, Mockito, Spring GraphQL testing (HttpGraphQlTester), Testcontainers, and Gradle. Use when adding features, fixing bugs, or refactoring.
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
@ExtendWith(MockitoExtension.class)
class GameServiceTest {
    @Mock GameRepository gameRepository;
    @InjectMocks GameService gameService;

    @Test
    void createsGame() {
        CreateGameRequest req = new CreateGameRequest("Pickup Basketball", SportType.BASKETBALL);
        when(gameRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Game result = gameService.createGame(req, mockPrincipal());

        assertThat(result.title()).isEqualTo("Pickup Basketball");
        verify(gameRepository).save(any());
    }
}
```

Patterns:
- Arrange-Act-Assert
- Avoid partial mocks; prefer explicit stubbing
- Use `@ParameterizedTest` for variants
- Prefer AssertJ (`assertThat`) over JUnit assertions

## GraphQL Controller Tests

Use `HttpGraphQlTester` for GraphQL endpoint testing:

```java
@GraphQlTest(GameController.class)
class GameControllerTest {
    @Autowired HttpGraphQlTester graphQlTester;
    @MockBean GameService gameService;

    @Test
    void returnsGame() {
        when(gameService.getGameStrict(eq(1L), any())).thenReturn(testGame());

        graphQlTester.document("""
                query {
                    game(id: 1) {
                        id
                        title
                    }
                }
            """)
            .execute()
            .path("game.title").entity(String.class).isEqualTo("Pickup Basketball");
    }
}
```

For mutations with authentication:

```java
@Test
void createsGame() {
    when(gameService.createGame(any(), any())).thenReturn(testGame());

    graphQlTester
        .mutate().header("Authorization", "Bearer test-token")
        .build()
        .document("""
            mutation {
                createGame(input: { title: "Test", sportType: BASKETBALL }) {
                    game { id title }
                }
            }
        """)
        .execute()
        .path("createGame.game.title").entity(String.class).isEqualTo("Test");
}
```

## Persistence Tests

```java
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class GameRepositoryTest {
    @Autowired GameRepository gameRepository;

    @Test
    void findsByStatus() {
        GameEntity entity = new GameEntity();
        entity.setTitle("Test");
        entity.setStatus(GameStatus.CREATED);
        gameRepository.save(entity);

        Window<GameEntity> result = gameRepository.findByStatus(
            GameStatus.CREATED, ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

        assertThat(result.getContent()).hasSize(1);
    }
}
```

## Integration Tests

```java
@SpringBootTest
@ActiveProfiles("test")
class GameIntegrationTest {
    @Autowired HttpGraphQlTester graphQlTester;

    @Test
    void fullGameLifecycle() {
        // Create, start, end game through GraphQL
    }
}
```

## Spring Modulith Tests

```java
@ApplicationModuleTest
class CoreModuleTest {
    @Test
    void moduleBootstraps(ApplicationModule module) {
        // Verifies module isolation and dependencies
    }
}
```

## Assertions

- Prefer AssertJ (`assertThat`) for readability
- For GraphQL: use `HttpGraphQlTester` path assertions
- For exceptions: `assertThatThrownBy(...).isInstanceOf(...)`
- For collections: `assertThat(list).hasSize(3).extracting("name").contains("test")`

## Commands

```bash
# Run all tests
./gradlew test

# Run single test class
./gradlew test --tests "com.wilton.playground.core.service.GameServiceTest"

# Run single method
./gradlew test --tests "com.wilton.playground.core.service.GameServiceTest.createsGame"
```
