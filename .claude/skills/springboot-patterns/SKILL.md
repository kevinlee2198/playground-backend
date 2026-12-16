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
  core/         # Game management, participants, team instances, livestreams
  user/         # User management, follows, authentication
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

## Spring Events

Use `ApplicationEventPublisher` to decouple communication — both across modules and within the same module to break circular dependencies. **Never use `@Lazy` to work around circular dependencies**; it is a code smell that masks the real problem. Instead, introduce a publisher interface + event listener to invert the dependency.

```java
// Publisher interface (same or different module)
public interface BulkFollowPublisher {
    void acceptAllFollowRequests(String userId);
}

// Publisher implementation
@Service
public class BulkFollowPublisherImpl implements BulkFollowPublisher {
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    public BulkFollowPublisherImpl(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    public void acceptAllFollowRequests(String userId) {
        applicationEventPublisher.publishEvent(new AcceptAllFollowRequestsEvent(userId));
    }
}

// Event record — minimal payload, only what the listener needs
public record AcceptAllFollowRequestsEvent(String userId) {}

// Event listener — no surrounding transaction; each chunk commits on its own
@Component
public class BulkFollowEventListener {
    private static final int CHUNK_SIZE = 100;

    private final FollowRequestService followRequestService;

    @Autowired
    public BulkFollowEventListener(FollowRequestService followRequestService) {
        this.followRequestService = followRequestService;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    public void onAcceptAllFollowRequests(AcceptAllFollowRequestsEvent event) {
        ChunkCursor cursor = followRequestService.approveNextChunk(event.userId(), null, CHUNK_SIZE);
        while (cursor != null) {
            cursor = followRequestService.approveNextChunk(event.userId(), cursor, CHUNK_SIZE);
        }
    }
}
```

## Logging (SLF4J)

```java
private static final Logger log = LoggerFactory.getLogger(GameService.class);
log.info("create_game userId={}", principal.getId());
```

## Production Defaults

- `@Autowired` constructor injection (never field injection, never `@Lazy`)
- `@Transactional(readOnly = true)` for read operations
- GraphQL schemas in `src/main/resources/graphql/*.graphqls`
- Custom scalars: `DateTime`, `JSON`, `Long`
