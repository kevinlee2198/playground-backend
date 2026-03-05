# Resolvers — Spring GraphQL

> Reference for: GraphQL resolver implementation in this Spring Boot 4 project
> Load when: Implementing @QueryMapping, @SchemaMapping, @BatchMapping, type resolution, N+1 prevention

## Controller Annotations

Spring GraphQL maps schema operations to Java methods via annotations on `@RestController` classes:

| Annotation | Purpose |
|------------|---------|
| `@QueryMapping` | Root query fields |
| `@MutationMapping` | Root mutation fields |
| `@SubscriptionMapping` | Root subscription fields |
| `@SchemaMapping(typeName, field)` | Nested field resolution on a type |
| `@BatchMapping(typeName, field)` | Batched field resolution (N+1 prevention) |
| `@Argument` | Bind a GraphQL argument to a method parameter |
| `@AuthenticationPrincipal` | Inject `PlaygroundPrincipal` from security context |
| `@ContextValue` | Access values from GraphQL execution context |

## Query Resolution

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
}
```

## Nested Field Resolution with @SchemaMapping

For paginated child connections on a parent type:

```java
@SchemaMapping(typeName = "Game", field = "participants")
public Window<GameParticipantGraphQLDto> participants(
        GameGraphQLDto game, ScrollSubrange subrange) {
    ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
    Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
    // Resolve paginated field for this specific game
    return participantService.getParticipants(game.getId(), position, limit)
        .map(p -> conversionService.convert(p, GameParticipantGraphQLDto.class));
}
```

The first parameter is the parent DTO object — Spring injects the resolved parent automatically.

## N+1 Prevention with @BatchMapping

When a list of parent objects each need a child resolved, `@BatchMapping` batches all lookups into one call:

```java
@BatchMapping(typeName = "Game", field = "metadata")
public Map<GameGraphQLDto, GameMetadataGraphQLDto> gameMetadata(List<GameGraphQLDto> games) {
    List<Long> gameIds = games.stream().map(GameGraphQLDto::getId).toList();
    Map<Long, GameMetadata> metadataByGameId = metadataService.getMetadataForGames(gameIds);

    return games.stream().collect(Collectors.toMap(
        game -> game,
        game -> conversionService.convert(metadataByGameId.get(game.getId()), GameMetadataGraphQLDto.class)
    ));
}
```

The return type is `Map<ParentDto, ChildDto>` — Spring matches each parent to its child.

**When to use which:**
- `@SchemaMapping` — for paginated child connections (each parent gets its own `Window<T>`)
- `@BatchMapping` — for single-value or list fields where N+1 is a concern

## Window Pagination in Resolvers

```java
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
```

Spring GraphQL automatically maps `Window<T>` to the Relay `Connection` type in the schema.

## Type Resolution for Interfaces and Unions

Register type resolvers in `GraphQLConfig` using switch expressions over sealed classes:

```java
@Bean
public RuntimeWiringConfigurer runtimeWiringConfigurer() {
    return wiringBuilder -> wiringBuilder
        .type("ChatMessage", builder -> builder.typeResolver(env -> {
            Object obj = env.getObject();
            return switch (obj) {
                case TextChatMessageGraphQLDto ignored -> env.getSchema().getObjectType("TextChatMessage");
                case MediaChatMessageGraphQLDto ignored -> env.getSchema().getObjectType("MediaChatMessage");
                case MemberJoinedChatMessageGraphQLDto ignored -> env.getSchema().getObjectType("MemberJoinedChatMessage");
                default -> throw new IllegalStateException("Unknown ChatMessage type: " + obj.getClass());
            };
        }));
}
```

## Converter Pattern

Controllers never construct DTOs directly — they use Spring's `ConversionService`:

- **Input converters**: `*InputGraphQLDtoTo*Request` — GraphQL input DTO → service request
- **Output converters**: `*To*GraphQLDto` — domain model → GraphQL response DTO

```java
// Register as @Component implementing Converter<S, T>
@Component
public class GameToGameGraphQLDto implements Converter<Game, GameGraphQLDto> {
    @Override
    public GameGraphQLDto convert(Game source) {
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(source.id());
        dto.setTitle(source.title());
        dto.setSportType(source.sportType());
        return dto;
    }
}
```

## Mutation Pattern

```java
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
```

Mutations should always be annotated with `@PreAuthorize("isAuthenticated()")`.

## Best Practices

1. **One controller per domain** — `GameController`, `ChatRoomController`, `ChatMessageController`
2. **Use `@BatchMapping` for all non-paginated child fields** to prevent N+1 queries
3. **Use `@SchemaMapping` for paginated children** — each gets its own `Window<T>`
4. **Always use `ConversionService`** — never construct DTOs in controllers
5. **Inject `PlaygroundPrincipal`** via `@AuthenticationPrincipal` for user context
6. **Return domain objects from services, DTOs from controllers** — services don't know about GraphQL
