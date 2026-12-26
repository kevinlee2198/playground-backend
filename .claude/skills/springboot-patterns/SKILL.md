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
  core/         # Game management, participants, team instances, game media
  user/         # User management, follows, blocks, preferences
  league/       # Leagues, seasons, groups, organizations, invite links, calendar feeds
  notification/ # Chat messaging, notifications, WebSocket subscriptions
  statistic/    # Sport-specific statistics
  resource/     # Uploaded files (S3)
  common/       # Shared utilities, exceptions, security, base entities
  configuration/# Spring config, security, GraphQL setup
```

## GraphQL Controller Pattern

Controllers use `@RestController` with GraphQL mapping annotations (not `@Controller`):

```java
@RestController
class GameController {
    private final GameService gameService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GameController(
            GameService gameService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameService = gameService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @QueryMapping
    public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return gameGraphQLDtoFactory.create(gameService.getGameStrict(id, principal));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGame(
            @Argument @Valid CreateGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameService.createGame(
            conversionService.convert(input, CreateGameRequest.class), principal);
        return new CreateGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }
}
```

A paginated query builds a `Scrollable` from the `ScrollSubrange`:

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
    // Batch-load metadata for all games, one query per sport
}
```

## Converter Pattern

Use Spring's `ConversionService` with dedicated converter classes:

- **Input converters**: `*InputGraphQLDtoTo*Request` — GraphQL input → service request
- **Output converters**: `*To*GraphQLDto` — domain → GraphQL response

Converters implement `Converter<S, T>` and are registered in `WebConfiguration.addFormatters`, by name.

## Window Pagination

Cursor-based Relay connections using `Window<T>`, `ScrollPosition`, and `Limit`:

- **Top-down (feed)**: Sort DESC, client uses `first`/`after`
- **Bottom-up (chat)**: Sort ASC, client uses `last`/`before`
- Never add `totalCount` to Connection types

## Service Layer

```java
@Service
class NotificationServiceImpl implements NotificationService {
    private final NotificationRepository notificationRepository;

    @Autowired
    NotificationServiceImpl(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Notification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal) {
        return notificationRepository.findByUser_Id(
            principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public List<Notification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(ids.size());
        List<Notification> notifications = notificationRepository
            .findByIdInAndUser_Id(ids, principal.id(), s.position(), s.limit(), s.sort())
            .getContent();
        notifications.forEach(Notification::read);
        return notificationRepository.saveAll(notifications);
    }
}
```

## Spring Events

Use `ApplicationEventPublisher` to decouple communication — both across modules and within the same module to break circular dependencies. **Never use `@Lazy` to work around circular dependencies**; it is a code smell that masks the real problem. Instead, introduce a publisher interface + event listener to invert the dependency.

```java
// Publisher interface (same or different module)
public interface BulkFollowPublisher {
    void acceptAllFollowRequests(Long userId);
}

// Publisher implementation
@Service
class BulkFollowPublisherImpl implements BulkFollowPublisher {
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    BulkFollowPublisherImpl(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    public void acceptAllFollowRequests(Long userId) {
        applicationEventPublisher.publishEvent(new AcceptAllFollowRequestsEvent(userId));
    }
}

// Event record — minimal payload, only what the listener needs
public record AcceptAllFollowRequestsEvent(Long userId) {}

@Component
class BulkFollowEventListener {
    private final PendingFollowRequestApprover pendingFollowRequestApprover;

    @Autowired
    BulkFollowEventListener(PendingFollowRequestApprover pendingFollowRequestApprover) {
        this.pendingFollowRequestApprover = pendingFollowRequestApprover;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    public void onAcceptAllFollowRequests(AcceptAllFollowRequestsEvent event) {
        pendingFollowRequestApprover.approveAll(event.userId());
    }
}
```

## Logging (SLF4J)

```java
private static final Logger log = LoggerFactory.getLogger(GameService.class);
log.info("create_game userId={}", principal.id());
```

## Production Defaults

- `@Autowired` constructor injection (never field injection, never `@Lazy`)
- `@Transactional(readOnly = true)` for read operations
- GraphQL schemas in `src/main/resources/graphql/**/*.graphqls`
- Custom scalars: `DateTime`, `Long`, `Date`
