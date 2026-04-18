---
name: jpa-patterns
description: JPA/Hibernate patterns for this Spring Boot 4 project. Entity design with AbstractAuditingEntity, cursor-based Window pagination, derived query methods, relationships, transactions, Flyway migrations, and HikariCP pooling.
---

# JPA/Hibernate Patterns

Data modeling, repositories, and performance tuning for this project.

## Entity Design

All entities extend `AbstractAuditingEntity<T>` which provides `createdAt`, `updatedAt`, `createdBy`, `lastModifiedBy` audit fields via `@EntityListeners(AuditingEntityListener.class)`.

```java
@Entity
@Table(name = "games")
public class GameEntity extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    private GameStatus status = GameStatus.CREATED;
}
```

- Use `GenerationType.IDENTITY` for PostgreSQL BIGINT primary keys
- Use `@Enumerated(EnumType.STRING)` for enums
- User IDs are `String` (JWT `sub` claim), all others are `Long`

## Relationships and N+1 Prevention

```java
@OneToMany(mappedBy = "game", cascade = CascadeType.ALL, orphanRemoval = true)
private List<ParticipantEntity> participants = new ArrayList<>();
```

- Default to lazy loading; use `JOIN FETCH` in queries when needed
- Avoid `EAGER` on collections; use DTO projections for read paths
- Use `@BatchMapping` in GraphQL controllers to batch-load related entities

## Repository Patterns

**Prefer derived query methods** over `@Query` annotations. Only use `@Query` when derived queries cannot express the logic (complex joins, aggregations, native SQL).

```java
public interface GameRepository extends JpaRepository<GameEntity, Long> {
    // ✅ Derived query — preferred
    Optional<GameEntity> findByIdAndCreatedBy(Long id, String createdBy);
    List<GameEntity> findByStatusOrderByCreatedAtDesc(GameStatus status);
    Window<GameEntity> findByStatus(GameStatus status, ScrollPosition position, Limit limit, Sort sort);

    // ✅ @Query — only when derived cannot express it
    @Query("SELECT g FROM GameEntity g JOIN FETCH g.participants WHERE g.id = :id")
    Optional<GameEntity> findWithParticipants(@Param("id") Long id);
}
```

## Cursor-Based Window Pagination

This project uses `Window<T>` with `ScrollPosition` for cursor-based Relay pagination, not `Page<T>`.

```java
// Repository
Window<GameEntity> findByStatus(GameStatus status, ScrollPosition position, Limit limit, Sort sort);

// Service
public Window<Game> getGames(Scrollable scrollable) {
    return gameRepository.findByStatus(
        GameStatus.ACTIVE,
        scrollable.position(),
        scrollable.limit(),
        scrollable.sort()
    ).map(Game::from);
}
```

The `Scrollable` record bundles `ScrollPosition`, `Limit`, and `Sort` for convenience.

## Transactions

- Annotate service methods with `@Transactional`
- Use `@Transactional(readOnly = true)` for read paths
- Keep transactions short; avoid long-running operations inside them

```java
@Transactional
public Game createGame(CreateGameRequest request) {
    GameEntity entity = GameEntity.from(request);
    return Game.from(gameRepository.save(entity));
}
```

## Migrations (Flyway)

- Migrations live in `src/main/resources/db/migration/`
- Currently all schema changes go into the V1 migration
- Never rely on Hibernate auto-DDL; always use Flyway
- Use `timestamptz` for timestamps, `bigint` for IDs, `text` for strings

## Indexing and Performance

- Add indexes for common filters (status, foreign keys, created_at)
- Use composite indexes matching query patterns (`status, created_at`)
- Batch writes with `saveAll` and `hibernate.jdbc.batch_size`
- Use projections for lightweight queries

## Connection Pooling (HikariCP)

```properties
spring.datasource.hikari.maximum-pool-size=20
spring.datasource.hikari.minimum-idle=5
spring.datasource.hikari.connection-timeout=30000
```

## PostGIS / Spatial

This project uses `hibernate-spatial` for geographic data. Use `org.geolatte` or `org.locationtech.jts` geometry types in entities.

## Testing Data Access

- Use `@DataJpaTest` with the project's Testcontainers configuration
- Assert SQL efficiency with `logging.level.org.hibernate.SQL=DEBUG`
