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
class ChatRoomController {
    private final ChatRoomService chatRoomService;
    private final ConversionService conversionService;

    @Autowired
    ChatRoomController(ChatRoomService chatRoomService, ConversionService conversionService) {
        this.chatRoomService = chatRoomService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public ChatRoomGraphQLDto chatRoom(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return conversionService.convert(chatRoomService.getChatRoomStrict(id, principal), ChatRoomGraphQLDto.class);
    }
}
```

## Nested Field Resolution with @SchemaMapping

For paginated child connections on a parent type:

```java
@SchemaMapping(typeName = "ChatRoom", field = "members")
public Window<ChatRoomMemberGraphQLDto> members(
        ChatRoomGraphQLDto chatRoom,
        ScrollSubrange subrange,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
    Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
    Sort sort = Sort.by("createdDate").ascending().and(Sort.by("id").ascending());
    // Resolve paginated field for this specific chat room
    return chatRoomService.getChatRoomMembers(chatRoom.getId(), new Scrollable(position, limit, sort), principal)
        .map(member -> conversionService.convert(member, ChatRoomMemberGraphQLDto.class));
}
```

The first parameter is the parent DTO object — Spring injects the resolved parent automatically.

## N+1 Prevention with @BatchMapping

When a list of parent objects each need a child resolved, `@BatchMapping` batches all lookups into one call:

```java
@BatchMapping(typeName = "Game", field = "metadata")
public Map<GameGraphQLDto, Object> gameMetadata(List<GameGraphQLDto> games) {
    // A HashMap filled in a loop: Collectors.toMap throws on a null value
    Map<GameGraphQLDto, Object> result = new HashMap<>();
    games.stream()
        .collect(Collectors.groupingBy(GameGraphQLDto::getSportType))
        .forEach((sportType, gamesForSport) -> {
            List<Long> gameIds = gamesForSport.stream().map(GameGraphQLDto::getId).toList();
            Map<Long, GameMetadataEntity> metadataById = gameMetadataService
                .getGameMetadata(gameIds, sportType, Scrollable.ofSize(gameIds.size())).getContent().stream()
                .collect(Collectors.toMap(GameMetadataEntity::getId, Function.identity()));
            for (GameGraphQLDto game : gamesForSport) {
                GameMetadataEntity metadata = metadataById.get(game.getId());
                result.put(game, metadata != null ? convertGameMetadata(metadata) : null);
            }
        });
    return result;
}
```

The return type is `Map<ParentDto, ChildDto>` — Spring matches each parent to its child.

**When to use which:**
- `@SchemaMapping` — for paginated child connections (each parent gets its own `Window<T>`)
- `@BatchMapping` — for single-value or list fields where N+1 is a concern

## Window Pagination in Resolvers

```java
@PreAuthorize("isAuthenticated()")
@QueryMapping
public Window<NotificationGraphQLDto> notifications(
        ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
    Sort sort = Sort.by("createdDate").descending().and(Sort.by("id").descending());
    ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
    Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
    Window<Notification> notifications =
        notificationService.getNotifications(new Scrollable(position, limit, sort), principal);
    return notifications.map(n -> conversionService.convert(n, NotificationGraphQLDto.class));
}
```

Spring GraphQL automatically maps `Window<T>` to the Relay `Connection` type in the schema.

## Type Resolution for Interfaces and Unions

Register type resolvers in `GraphQLConfig` using switch expressions over the GraphQL DTO classes:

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
                case MemberLeftChatMessageGraphQLDto ignored -> env.getSchema().getObjectType("MemberLeftChatMessage");
                case null, default -> null;
            };
        }));
}
```

## Converter Pattern

Controllers convert domain objects with Spring's `ConversionService`, and construct only the response record around the result:

- **Input converters**: `*InputGraphQLDtoTo*Request` — GraphQL input DTO → service request
- **Output converters**: `*To*GraphQLDto` — domain model → GraphQL response DTO

```java
// Register in WebConfiguration.addFormatters: registry.addConverter(new GameToGameGraphQLDto());
public class GameToGameGraphQLDto implements Converter<Game, GameGraphQLDto> {
    @Override
    public GameGraphQLDto convert(Game source) {
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(source.getId());
        dto.setDescription(source.getDescription());
        dto.setSportType(source.getSportType());
        return dto;
    }
}
```

## Mutation Pattern

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public Object createGame(
        @Argument @Valid CreateGameInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    Game game = gameService.createGame(
        conversionService.convert(input, CreateGameRequest.class), principal);
    return new CreateGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
}
```

The return type is `Object`: `RefusalInterceptor` turns a refusal into a member of the result union only then.

Mutations should always be annotated with `@PreAuthorize("isAuthenticated()")`.

## Best Practices

1. **One controller per domain** — `GameController`, `ChatRoomController`, `ChatMessageController`
2. **Use `@BatchMapping` for all non-paginated child fields** to prevent N+1 queries
3. **Use `@SchemaMapping` for paginated children** — each gets its own `Window<T>`
4. **Always use `ConversionService`** — never map a domain object by hand in a controller
5. **Inject `PlaygroundPrincipal`** via `@AuthenticationPrincipal` for user context
6. **Return domain objects from services, DTOs from controllers** — services don't know about GraphQL
