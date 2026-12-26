---
name: java-best-practice
description: "Java 25 coding standards for this Spring Boot 4 project: naming, immutability, records, sealed classes, pattern matching, unnamed variables, Optional, streams, exceptions, and Spring Modulith package layout. Formatted with Palantir Java Format."
---

# Java Coding Standards

Standards for readable, maintainable Java 25 code in this Spring Boot 4 project.

## Core Principles

- Clarity over cleverness
- Immutable by default; minimize shared mutable state
- Fail fast with meaningful exceptions
- Consistent naming and Spring Modulith package structure
- Never import `*`

## Formatting

This project uses **Palantir Java Format** via Spotless. Run `./gradlew spotlessApply` before committing. Spotless auto-runs before compilation.

## Naming

```java
// Classes/Records: PascalCase
public interface GameService {}
public record StatsSaveRequest(Long gameId, UUID requestId, List<StatsChange> changes) {}

// Methods/fields: camelCase
private final GameRepository gameRepository;
public Optional<Game> findById(Long id) {}

// Constants: UPPER_SNAKE_CASE
private static final int MAX_PAGE_SIZE = 100;

// GraphQL DTOs: *GraphQLDto, *InputGraphQLDto
// Converters: *InputGraphQLDtoTo*Request, *To*GraphQLDto
```

## Java 25 Features

### Records

```java
// ✅ Use records for DTOs and value objects
public record StatsSaveRequest(Long gameId, UUID requestId, List<StatsChange> changes) {}
public record Scrollable(ScrollPosition position, Limit limit, Sort sort) {}
```

### Sealed Classes

```java
// ✅ Use sealed classes for type hierarchies
public sealed interface GameMetadataEntity permits
    BasketballGameMetadata, TennisGameMetadata, FootballGameMetadata,
    PickleballGameMetadata, BaseballGameMetadata, VolleyballGameMetadata {}
```

### Pattern Matching

```java
// ✅ Switch expressions with pattern matching
return switch (metadata) {
    case BasketballGameMetadata m -> conversionService.convert(m, BasketballGameMetadataGraphQLDto.class);
    case TennisGameMetadata m -> conversionService.convert(m, TennisGameMetadataGraphQLDto.class);
    case FootballGameMetadata m -> conversionService.convert(m, FootballGameMetadataGraphQLDto.class);
    case PickleballGameMetadata m -> conversionService.convert(m, PickleballGameMetadataGraphQLDto.class);
    case BaseballGameMetadata m -> conversionService.convert(m, BaseballGameMetadataGraphQLDto.class);
    case VolleyballGameMetadata m -> conversionService.convert(m, VolleyballGameMetadataGraphQLDto.class);
};

// ✅ Pattern matching instanceof (avoid separate casts)
if (error instanceof BearerTokenError bearerTokenError) {
    problemDetail = ProblemDetail.forStatusAndDetail(bearerTokenError.getHttpStatus(), e.getMessage());
}
```

### Unnamed Variables

```java
// ✅ Use _ for intentionally unused lambda parameters, catch variables, and for-each variables
return _ -> {};
return _ -> supplier.get();
```

## Immutability

- Use records for DTOs and request/response objects
- Use `final` fields on classes
- Return `List.of()`, `Map.of()` for immutable collections
- Use `Collections.unmodifiableList()` when wrapping mutable lists

## Optional Usage

```java
// ✅ Return Optional from find* methods
Optional<Game> game = gameRepository.findById(id);

// ✅ Map/orElseThrow instead of get()
return game
    .map(gameGraphQLDtoFactory::create)
    .orElseThrow(() -> new ResourceNotFoundException("game", "id", id));
```

## Null Handling

- **No null annotations.** Never add `@Nullable`, `@NonNull`, `@NullMarked` or any other nullness annotation from `org.jspecify`, `org.springframework.lang`, `jakarta.annotation` or `javax.annotation`. The code base has none, on purpose. Bean Validation constraints such as `jakarta.validation.constraints.NotNull` are input validation, not nullness annotations, and stay.
- When Spring has to know that a value may be missing, use the framework's own switch, for example `@ContextValue(required = false)`.
- Use Spring's helpers for the checks: `CollectionUtils.isEmpty(collection)` for null-or-empty collections, `StringUtils.hasText(string)` for null-or-blank strings, `StringUtils.hasLength(string)` for null-or-empty strings. Default a possibly-null value with `Objects.requireNonNullElse(value, fallback)`. Do not add Apache Commons for this.
- Keep an existing null-or-empty guard. Do not remove one on the argument that the value can never be null.

## Streams

```java
// ✅ Short pipelines for transformations
List<Long> gameIds = games.stream()
    .map(GameGraphQLDto::getId)
    .toList();

// ❌ Avoid deeply nested or complex streams; prefer loops for clarity
```

## Exceptions

- Use unchecked exceptions for domain errors
- Create a domain-specific exception only if a screen shows something different for it or needs data it carries
- Avoid broad `catch (Exception ex)` unless rethrowing/logging centrally

## Logging

```java
private static final Logger log = LoggerFactory.getLogger(GameService.class);
log.info("create_game userId={}", principal.id());
log.error("create_game_failed userId={}", principal.id(), ex);
```

## Project Structure (Spring Modulith)

```
src/main/java/com/wilton/playground/
  core/
    controller/     # GraphQL controllers + DTOs
    service/        # Service interfaces + service DTOs
      impl/         # Business logic
    repository/     # Spring Data JPA repositories
    domain/         # JPA entities + domain objects
  user/
    controller/
    service/
    repository/
    domain/
  league/
  notification/
  statistic/
  resource/
  common/           # Shared utilities, exceptions, security, base entities
  configuration/    # Spring config, security, GraphQL setup
```

## Code Smells to Avoid

- Long parameter lists → use records/DTOs
- Deep nesting → early returns
- Magic numbers → named constants
- Static mutable state → dependency injection
- Silent catch blocks → log and rethrow
- Field `@Autowired` → `@Autowired` constructor injection
