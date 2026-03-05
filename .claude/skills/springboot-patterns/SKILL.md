---
name: springboot-patterns
description: Spring Boot 4 architecture patterns for this GraphQL sports app. Covers Spring Modulith module structure, GraphQL controllers (@QueryMapping, @MutationMapping, @SchemaMapping, @BatchMapping), converter pattern, Window pagination, service layer, Spring Events, caching, and async processing. Use for Java Spring Boot backend work.
---

# Spring Boot Development Patterns

Architecture and API patterns for this Spring Boot 4 GraphQL project.

## Module Structure (Spring Modulith)

Feature-based modules, each following `controller → service → repository → domain`:

```
src/main/java/com/wilton/playground/
  core/         # Game management, players, team instances, livestreams
  user/         # User management, friendships, authentication
  notification/ # Chat messaging, WebSocket subscriptions
  statistic/    # Sport-specific statistics
  common/       # Shared utilities, exceptions, security, base entities
  configuration/# Spring config, security, GraphQL setup
```

## GraphQL Controller Pattern

Controllers use `@RestController` with GraphQL mapping annotations (not `@Controller`):

```java
@RestController
public class GameController {
    private final GameService gameService;
    private final ConversionService conversionService;

    @Autowired
    public GameController(GameService gameService, ConversionService conversionService) {
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameService.getGameStrict(id, principal);
        return conversionService.convert(game, GameGraphQLDto.class);
    }

    @QueryMapping
    public Window<GameGraphQLDto> games(
            @Argument GameFilterInputGraphQLDto input,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id");
        Window<Game> window = gameService.getGames(
            conversionService.convert(input, QueryGameRequest.class),
            new Scrollable(position, limit, sort), principal);
        return window.map(g -> conversionService.convert(g, GameGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CreateGameResponseGraphQLDto createGame(
            @Argument CreateGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameService.createGame(
            conversionService.convert(input, CreateGameRequest.class), principal);
        CreateGameResponseGraphQLDto response = new CreateGameResponseGraphQLDto();
        response.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return response;
    }
}
```

### Nested Field Resolution

Use `@SchemaMapping` for child connections and `@BatchMapping` for batched N+1 prevention:

```java
@SchemaMapping(typeName = "Game", field = "participants")
public Window<GameParticipantGraphQLDto> participants(
        GameGraphQLDto game, ScrollSubrange subrange) {
    // Resolve nested paginated field
}

@BatchMapping(typeName = "Game", field = "metadata")
public Map<GameGraphQLDto, Object> gameMetadata(List<GameGraphQLDto> games) {
    // Batch-load metadata for all games in one query
}
```

## Converter Pattern

Use Spring's `ConversionService` with dedicated converter classes:

- **Input converters**: `*InputGraphQLDtoTo*Request` — GraphQL input → service request
- **Output converters**: `*To*GraphQLDto` — domain → GraphQL response

Register converters via `@Component` implementing `Converter<S, T>`.

## Window Pagination

Cursor-based Relay connections using `Window<T>`, `ScrollPosition`, and `Limit`:

- **Top-down (feed)**: Sort DESC, client uses `first`/`after`
- **Bottom-up (chat)**: Sort ASC, client uses `last`/`before`
- Never add `totalCount` to Connection types

## Service Layer

```java
@Service
public class GameService {
    private final GameRepository gameRepository;

    @Autowired
    public GameService(GameRepository gameRepository) {
        this.gameRepository = gameRepository;
    }

    @Transactional
    public Game createGame(CreateGameRequest request, PlaygroundPrincipal principal) {
        GameEntity entity = GameEntity.from(request);
        return Game.from(gameRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public Window<Game> getGames(QueryGameRequest query, Scrollable scrollable, PlaygroundPrincipal principal) {
        return gameRepository.findByFilters(query, scrollable).map(Game::from);
    }
}
```

## Spring Events (Modulith)

Use `ApplicationEventPublisher` for cross-module communication:

```java
// Publishing module
applicationEventPublisher.publishEvent(new GameCreatedEvent(game.getId()));

// Consuming module
@ApplicationModuleListener
public void onGameCreated(GameCreatedEvent event) {
    // Handle in notification module
}
```

## Logging (SLF4J)

```java
private static final Logger log = LoggerFactory.getLogger(GameService.class);
log.info("create_game userId={}", principal.getId());
```

## Production Defaults

- `@Autowired` constructor injection (never field injection)
- `@Transactional(readOnly = true)` for read operations
- GraphQL schemas in `src/main/resources/graphql/*.graphqls`
- Custom scalars: `DateTime`, `JSON`, `Long`
