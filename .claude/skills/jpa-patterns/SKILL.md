---
name: jpa-patterns
description: JPA/Hibernate patterns for this Spring Boot 4 project. Entity design with AbstractAuditingEntity, cursor-based Window pagination, derived query methods, relationships, transactions, Flyway migrations, and HikariCP pooling.
---

# JPA/Hibernate Patterns

Data modeling, repositories, and performance tuning for this project.

## Entity Design

Entities extend `AbstractAuditingEntity<T>` which provides `createdDate`, `lastModifiedDate`, `createdBy`, `lastModifiedBy` audit fields via `@EntityListeners(AuditingEntityListener.class)`, or `AbstractTimestampEntity<T>` with only the two dates where the row does not keep who wrote it.

```java
@Entity
@Table(name = "game")
public class Game extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_seq_gen")
    @SequenceGenerator(name = "game_seq_gen", sequenceName = "game_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "start_date")
    private Instant startDate;

    @NotNull
    @Column(name = "game_status")
    @Enumerated(value = EnumType.STRING)
    private GameStatus gameStatus = GameStatus.SCHEDULED;
}
```

- Use `GenerationType.SEQUENCE` with a sequence of the table's own (`INCREMENT BY 50`) for PostgreSQL BIGINT primary keys
- Use `@Enumerated(EnumType.STRING)` for enums
- IDs are `Long`, those of users too

## Relationships and N+1 Prevention

```java
@OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
private Set<TeamInstance> teamInstances = new HashSet<>();
```

- Default to lazy loading; use `JOIN FETCH` in queries when needed
- Avoid `EAGER` on collections; use DTO projections for read paths
- Use `@BatchMapping` in GraphQL controllers to batch-load related entities

## Repository Patterns

**Prefer derived query methods** over `@Query` annotations. Only use `@Query` when derived queries cannot express the logic (complex joins, aggregations, native SQL).

```java
public interface TeamInstanceRepository extends JpaRepository<TeamInstance, Long> {
    // ✅ Derived query — preferred
    Window<TeamInstance> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);
    Optional<TeamInstance> findByGame_IdAndRequestId(Long gameId, UUID requestId);

    // ✅ Derived query that loads a relation with it
    @EntityGraph(attributePaths = "guests")
    List<TeamInstance> findWithGuestsByIdIn(Set<Long> ids);

    // ✅ @Query — only when derived cannot express it
    @Query("select ti.id as teamInstanceId, count(g) as guestCount"
        + " from TeamInstance ti join ti.guests g where ti.game.id = :gameId group by ti.id")
    List<TeamGuestCount> findGuestCountsByGameId(@Param("gameId") Long gameId);
}
```

**Derived query names** put `_` at every step into a nested object (a relation of any kind, an embedded value or an embedded id) and nowhere else. Cut a property expression at its `_`s and each piece is exactly one property of the type it is read on; camelCase never steps into another object. The name then shows which conditions reach into another table, and because Spring Data cuts at `_` first and tries each piece as one whole property, a field added later cannot change how the name reads. `RepositoryQueryNamingConventionsTest` enforces this for every predicate part and `OrderBy` property, with no exemptions; each failure says what is wrong and, where a name breaks the rule but Spring Data can read it, the one spelling to write instead.

```java
// Relation hop: `_` at each step (game.id and user.id through the game and user relations)
// ✅
Optional<GameMember> findByGame_IdAndUser_Id(Long gameId, Long userId);
// ❌ camelCase steps into the relations: the test rejects it and suggests the name above
Optional<GameMember> findByGameIdAndUserId(Long gameId, Long userId);

// Plain scalar FK field: LeaguePlayer maps leagueId and userId as columns, not relations
// ✅ each piece is one property, so no `_`
Optional<LeaguePlayer> findByLeagueIdAndUserId(Long leagueId, Long userId);
// ❌ `_` inside one field's name: there is no `league` to step into
Optional<LeaguePlayer> findByLeague_IdAndUser_Id(Long leagueId, Long userId);

// Three-step path through a collection: one `_` per step (members.user.id)
// ✅
Window<DirectMessageChatRoom> findByMembers_User_Id(Long userId, ScrollPosition position, Limit limit, Sort sort);
// ❌ camelCase all the way
Window<DirectMessageChatRoom> findByMembersUserId(Long userId, ScrollPosition position, Limit limit, Sort sort);
// ❌ mixed: `_` at one step, camelCase at the other. Mixed names are what Spring Data 4.1.2's parser change
//    re-read: 4.1.1 silently took findByMembersId_UserId as members.user.id, 4.1.2 rejects it
Window<DirectMessageChatRoom> findByMembers_UserId(Long userId, ScrollPosition position, Limit limit, Sort sort);
Window<DirectMessageChatRoom> findByMembersId_UserId(Long userId, ScrollPosition position, Limit limit, Sort sort);

// OrderBy properties follow the same rule
// ✅
List<GameMember> findByGame_IdOrderByUser_UsernameAsc(Long gameId);

// A hypothetical `Ticket` entity with both a `game` relation and a plain `gameId` field (no entity has both today):
// each spelling reads one way
// ✅ the plain field
List<Ticket> findByGameId(Long gameId);
// ✅ the relation's id
List<Ticket> findByGame_Id(Long gameId);
```

## Cursor-Based Window Pagination

This project uses `Window<T>` with `ScrollPosition` for cursor-based Relay pagination, not `Page<T>`.

```java
// Repository
Window<Notification> findByUser_Id(Long userId, ScrollPosition position, Limit limit, Sort sort);

// Service
@Transactional(readOnly = true)
public Window<Notification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal) {
    return notificationRepository.findByUser_Id(
        principal.id(),
        scrollable.position(),
        scrollable.limit(),
        scrollable.sort()
    );
}
```

The `Scrollable` record bundles `ScrollPosition`, `Limit`, and `Sort` for convenience.

## Transactions

- Annotate service methods with `@Transactional`
- Use `@Transactional(readOnly = true)` for read paths
- Keep transactions short; avoid long-running operations inside them

```java
@Transactional
public List<Notification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal) {
    var s = Scrollable.ofSize(ids.size());
    List<Notification> notifications = notificationRepository
        .findByIdInAndUser_Id(ids, principal.id(), s.position(), s.limit(), s.sort())
        .getContent();
    notifications.forEach(Notification::read);
    return notificationRepository.saveAll(notifications);
}
```

## Migrations (Flyway)

- Migrations live in `src/main/resources/db/migration/`
- Currently all schema changes go into the V1 migration
- Never rely on Hibernate auto-DDL; always use Flyway
- Use `timestamptz` for timestamps, `bigint` for IDs, `text` for strings

## Indexing and Performance

- Add indexes for common filters (status, foreign keys, dates)
- Use composite indexes matching query patterns (`game_status, start_date`)
- Batch writes with `saveAll`; the project does not set `hibernate.jdbc.batch_size`, so the statements still go one by one
- Use projections for lightweight queries

## Connection Pooling (HikariCP)

The pool has Hikari's default size and timeouts. Only the lock timeout of each connection is set, in `application.yaml`:

```yaml
spring:
  datasource:
    hikari:
      connection-init-sql: "SET lock_timeout = '10s'"
```

## PostGIS / Spatial

This project uses `hibernate-spatial` for geographic data. Use `org.locationtech.jts` geometry types in entities; the build excludes `org.geolatte`.

## Testing Data Access

- Extend `AbstractDataJpaTest`, which is a `@DataJpaTest` with the project's Testcontainers configuration
- Assert SQL efficiency with `logging.level.org.hibernate.SQL=DEBUG`
