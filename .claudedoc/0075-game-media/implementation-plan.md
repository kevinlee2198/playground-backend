# GameMedia Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Consolidate the separate `Livestream` entity and `Resource`-based game media gallery into a unified `GameMedia` model with an interface-based GraphQL design (`ImageMedia`, `VideoMedia`, `LivestreamMedia`, `LinkMedia`). Add URL resolution for external links, rate limiting, oEmbed/OpenGraph metadata extraction, SSRF-safe redirect following, and orphan livestream cleanup via Quartz.

**Architecture:** A single `GameMedia` JPA entity with a `mediaType` discriminator replaces the `Livestream` entity. The GraphQL layer uses the `GameMedia` interface with four concrete types -- `__typename` is the type discriminator. The `Game.media` connection changes from `ResourceConnection` to `GameMediaConnection`, and `Game.livestreams` is removed. A new `UrlResolutionService` handles external URL resolution with SSRF prevention, DNS rebinding protection via IP pinning, and oEmbed/OpenGraph metadata extraction.

**Tech Stack:** Java 25, Spring Boot 4, Spring Data JPA, Spring GraphQL, PostgreSQL 18, Bucket4j (in-memory rate limiting), Quartz, JUnit 5 + Mockito, Testcontainers, AssertJ

---

## Reference Documents

- **Design:** `.claudedoc/0075-game-media/design.md`
- **GraphQL Schema:** `.claudedoc/0075-game-media/game-media-schema.graphqls`
- **Project Conventions:** `CLAUDE.md`

These documents contain the complete specification. Read them in full before starting any task.

---

## File Map

### Files to Create

| # | File | Purpose |
|---|------|---------|
| 1 | `src/main/java/com/wilton/playground/common/core/MediaType.java` | MediaType enum (IMAGE, VIDEO, LIVESTREAM, LINK) |
| 2 | `src/main/java/com/wilton/playground/common/core/MediaSource.java` | MediaSource enum (UPLOAD, YOUTUBE, TWITCH, HUDL, VIMEO, TIKTOK, INSTAGRAM, CUSTOM_URL) |
| 2a | `src/main/java/com/wilton/playground/common/core/LivestreamSource.java` | LivestreamSource enum (YOUTUBE, TWITCH) — restricted subset for livestream-capable providers |
| 3 | `src/main/java/com/wilton/playground/core/domain/GameMedia.java` | GameMedia JPA entity |
| 4 | `src/main/java/com/wilton/playground/core/repository/GameMediaRepository.java` | GameMedia data access |
| 5 | `src/main/java/com/wilton/playground/core/service/GameMediaService.java` | GameMedia service interface |
| 6 | `src/main/java/com/wilton/playground/core/service/impl/GameMediaServiceImpl.java` | GameMedia service implementation |
| 7 | `src/main/java/com/wilton/playground/core/service/UrlResolutionService.java` | URL resolution service interface |
| 8 | `src/main/java/com/wilton/playground/core/service/impl/UrlResolutionServiceImpl.java` | URL resolution with SSRF prevention, oEmbed, OpenGraph |
| 9 | `src/main/java/com/wilton/playground/core/service/dto/UrlResolutionResult.java` | Result record from URL resolution |
| 10 | `src/main/java/com/wilton/playground/core/service/dto/StartLivestreamRequest.java` | Updated request DTO (replaces existing) |
| 11 | `src/main/java/com/wilton/playground/core/service/LinkSubmissionRateLimiter.java` | DB-backed rate limiter interface |
| 12 | `src/main/java/com/wilton/playground/core/service/impl/LinkSubmissionRateLimiterImpl.java` | DB-backed rate limiter impl |
| 13 | `src/main/java/com/wilton/playground/core/service/ResolveUrlRateLimiter.java` | In-memory rate limiter interface |
| 14 | `src/main/java/com/wilton/playground/core/service/impl/ResolveUrlRateLimiterImpl.java` | Bucket4j in-memory rate limiter impl |
| 15 | `src/main/java/com/wilton/playground/core/service/exception/RateLimitExceededException.java` | Rate limit exception with retryAfterSeconds |
| 16 | `src/main/java/com/wilton/playground/core/service/exception/DuplicateMediaException.java` | Duplicate media exception with existingGameMediaId |
| 17 | `src/main/java/com/wilton/playground/core/service/exception/UrlResolutionException.java` | URL resolution exception with errorCode |
| 18 | `src/main/java/com/wilton/playground/core/service/exception/GameNotInProgressException.java` | Game status validation exception |
| 19 | `src/main/java/com/wilton/playground/core/job/OrphanLivestreamCleanupJob.java` | Quartz job for orphan livestream cleanup |
| 20 | `src/main/java/com/wilton/playground/core/controller/GameMediaController.java` | GraphQL controller for game media |
| 21 | `src/main/java/com/wilton/playground/core/controller/dto/GameMediaGraphQLDto.java` | Main output DTO with `type` field for __resolveType |
| 22 | `src/main/java/com/wilton/playground/core/controller/dto/ResolveUrlInputGraphQLDto.java` | Input DTO |
| 23 | `src/main/java/com/wilton/playground/core/controller/dto/ResolveUrlResponseGraphQLDto.java` | URL resolution preview response |
| 24 | `src/main/java/com/wilton/playground/core/controller/dto/AddGameMediaLinkInputGraphQLDto.java` | Input DTO |
| 25 | `src/main/java/com/wilton/playground/core/controller/dto/AddGameMediaLinkResponseGraphQLDto.java` | Response DTO wrapping GameMediaGraphQLDto |
| 26 | `src/main/java/com/wilton/playground/core/controller/dto/DeleteGameMediaInputGraphQLDto.java` | Input DTO |
| 27 | `src/main/java/com/wilton/playground/core/controller/dto/DeleteGameMediaResponseGraphQLDto.java` | Response DTO with deleted ID |
| 28 | `src/main/java/com/wilton/playground/core/controller/dto/StartLivestreamInputGraphQLDto.java` | Updated input DTO (replaces existing) |
| 29 | `src/main/java/com/wilton/playground/core/controller/dto/StartLivestreamResponseGraphQLDto.java` | Updated response DTO (replaces existing) |
| 30 | `src/main/java/com/wilton/playground/core/controller/dto/EndLivestreamInputGraphQLDto.java` | Updated input DTO (replaces existing) |
| 31 | `src/main/java/com/wilton/playground/core/controller/dto/EndLivestreamResponseGraphQLDto.java` | Updated response DTO (replaces existing) |
| 32 | `src/main/java/com/wilton/playground/core/controller/dto/UpdateLivestreamInputGraphQLDto.java` | Updated input DTO (replaces existing) |
| 33 | `src/main/java/com/wilton/playground/core/controller/dto/UpdateLivestreamResponseGraphQLDto.java` | Updated response DTO (replaces existing) |
| 34 | `src/main/java/com/wilton/playground/core/controller/dto/LivestreamHeartbeatInputGraphQLDto.java` | New input DTO |
| 35 | `src/main/java/com/wilton/playground/core/controller/dto/LivestreamHeartbeatResponseGraphQLDto.java` | New response DTO |
| 36 | `src/main/java/com/wilton/playground/core/controller/dto/ConfirmGameMediaUploadResponseGraphQLDto.java` | For confirmUpload when context is gameMedia |
| 37 | `src/main/java/com/wilton/playground/core/controller/converter/GameMediaToGameMediaGraphQLDto.java` | Entity-to-DTO converter |
| 38 | `src/main/java/com/wilton/playground/core/controller/converter/StartLivestreamInputGraphQLDtoToStartLivestreamRequest.java` | Updated converter (replaces existing) |
| 39 | `src/main/java/com/wilton/playground/common/controller/dto/error/DuplicateMediaError.java` | Error DTO (message + existingGameMediaId) |
| 40 | `src/main/java/com/wilton/playground/common/controller/dto/error/UrlResolutionError.java` | Error DTO (message + errorCode) |
| 41 | `src/main/java/com/wilton/playground/common/controller/dto/error/RateLimitedError.java` | Error DTO (message + retryAfterSeconds) |
| 42 | `src/main/java/com/wilton/playground/common/controller/dto/error/GameMediaNotFoundError.java` | Error DTO (message) |
| 43 | `src/main/java/com/wilton/playground/common/controller/dto/error/GameNotInProgressError.java` | Error DTO (message) |
| 44 | `src/main/java/com/wilton/playground/common/core/UrlResolutionErrorCode.java` | Enum (INVALID_SCHEME, SSRF_BLOCKED, TIMEOUT, UNREACHABLE, UNSUPPORTED_FORMAT) |
| 45 | `src/main/resources/graphql/game-media.graphqls` | New GraphQL schema file |
| 46 | `cerbos/policies/game_media.yaml` | Cerbos policy for game_media resource |
| 47 | `src/test/java/com/wilton/playground/core/service/impl/GameMediaServiceImplTest.java` | Service unit tests |
| 48 | `src/test/java/com/wilton/playground/core/service/impl/UrlResolutionServiceImplTest.java` | URL resolution unit tests |
| 49 | `src/test/java/com/wilton/playground/core/service/impl/LinkSubmissionRateLimiterImplTest.java` | Rate limiter unit tests |
| 50 | `src/test/java/com/wilton/playground/core/service/impl/ResolveUrlRateLimiterImplTest.java` | Rate limiter unit tests |
| 51 | `src/test/java/com/wilton/playground/core/job/OrphanLivestreamCleanupJobTest.java` | Quartz job unit tests |
| 52 | `src/test/java/com/wilton/playground/core/controller/GameMediaControllerGraphQlTest.java` | GraphQL controller tests |
| 53 | `src/test/java/com/wilton/playground/core/repository/GameMediaRepositoryTest.java` | Repository data JPA tests |
| 54 | `src/test/java/com/wilton/playground/integration/GameMediaIntegrationTest.java` | Integration tests |

### Files to Modify

| # | File | Change |
|---|------|--------|
| 55 | `src/main/resources/db/migration/V1__initial_schema.sql` | Remove livestream DDL, add game_media DDL |
| 56 | `src/main/java/com/wilton/playground/core/domain/Game.java` | Remove `Set<Livestream> livestreams`, add `Set<GameMedia> gameMediaItems` |
| 57 | `src/main/resources/graphql/game.graphqls` | Remove `Game.livestreams`, change `Game.media` to `GameMediaConnection!` |
| 58 | `src/main/resources/graphql/schema.graphqls` | Add `resolveUrl` query, add/update mutations |
| 59 | `src/main/resources/graphql/errors.graphqls` | Remove `LivestreamNotFoundError`, add new error types |
| 60 | `src/main/resources/graphql/resource.graphqls` | Update `ConfirmUploadResult` union |
| 61 | `cerbos/policies/derived_roles_common.yaml` | Replace `livestream_creator` with `game_media_creator` |
| 62 | `src/main/java/com/wilton/playground/configuration/graphql/GraphQLConfig.java` | Add `GameMedia` interface type resolver |
| 63 | `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java` | Remove livestream unions, add game media unions |
| 64 | `src/main/java/com/wilton/playground/configuration/QuartzConfiguration.java` | Add orphan cleanup job beans |
| 65 | `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java` | Replace `LivestreamService` with `GameMediaService` |
| 66 | `src/main/java/com/wilton/playground/common/file/controller/ResourceController.java` | Remove `gameMedia()` schema mapping, update `confirmUpload()` |
| 67 | `src/main/java/com/wilton/playground/common/file/service/impl/ResourceServiceImpl.java` | Add guard in `deleteResource()` for game media-linked resources |

### Files to Delete

| # | File |
|---|------|
| 68 | `src/main/java/com/wilton/playground/core/domain/Livestream.java` |
| 69 | `src/main/java/com/wilton/playground/core/repository/LivestreamRepository.java` |
| 70 | `src/main/java/com/wilton/playground/core/service/LivestreamService.java` |
| 71 | `src/main/java/com/wilton/playground/core/service/impl/LivestreamServiceImpl.java` |
| 72 | `src/main/java/com/wilton/playground/core/controller/LivestreamController.java` |
| 73 | `src/main/java/com/wilton/playground/core/controller/dto/LivestreamGraphQLDto.java` |
| 74 | `src/main/java/com/wilton/playground/core/controller/converter/LivestreamToLivestreamGraphQLDto.java` |
| 75 | `src/main/java/com/wilton/playground/core/controller/converter/EndLivestreamInputGraphQLDtoToEndLivestreamRequest.java` |
| ~~76~~ | ~~`UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest.java`~~ | **RETAINED** — reused as-is, not deleted |
| 77 | `src/main/java/com/wilton/playground/core/service/dto/EndLivestreamRequest.java` |
| 78 | `src/main/java/com/wilton/playground/core/service/dto/LivestreamSaveRequest.java` |
| 79 | `src/main/java/com/wilton/playground/common/core/LivestreamProvider.java` |
| 80 | `src/main/java/com/wilton/playground/common/core/LivestreamStatus.java` |
| 81 | `src/main/java/com/wilton/playground/common/controller/dto/error/LivestreamNotFoundError.java` |
| 82 | `src/main/resources/graphql/livestream.graphqls` |
| 83 | `cerbos/policies/livestream.yaml` |
| 84 | `src/test/java/com/wilton/playground/core/service/impl/LivestreamServiceImplTest.java` |
| 85 | `src/test/java/com/wilton/playground/core/controller/LivestreamControllerGraphQlTest.java` |

---

## Key Patterns (for implementers)

Read the design document sections referenced in each task. Additionally:

- **Constructor injection**: All Spring beans use `@Autowired` on the constructor
- **Converters**: Implement `org.springframework.core.convert.converter.Converter<S, T>`, annotated `@Component`
- **Error handling**: Mutations return `Object`, catch domain exceptions, return error record DTOs. Record class name minus "GraphQLDto" suffix must match the GraphQL type name exactly (e.g., `GameMediaNotFoundError` Java record -> `GameMediaNotFoundError` GraphQL type)
- **Batch mappings**: Use `HashMap` (not `Collectors.toMap`) when values can be null. Extract IDs into a `Set`, make batch service call, build result map
- **Nullable fields**: Store nullable types as fields, return `Optional.ofNullable()` from getters
- **Input DTOs**: Records with `@NotEmpty` on `String` fields, `@NotNull` on others
- **Imports**: Never use `*` imports
- **Base entity**: `GameMedia` extends `AbstractAuditingEntity<Long>` (has `createdBy`/`lastModifiedBy` semantics for the `addedBy` relationship)
- **Tests**: Unit tests use `MockitoAnnotations.openMocks(this)` + manual constructor injection. GraphQL tests extend `AbstractGraphQlTest`. Integration tests extend `AbstractIntegrationTest`
- **Type resolution**: `GameMediaGraphQLDto` carries a `type` field (`MediaType` enum) used solely for `__resolveType` in `GraphQLConfig` -- NOT exposed as a GraphQL field on concrete types
- **`@SchemaMapping` per concrete type**: Because Spring GraphQL resolves `@SchemaMapping` and `@BatchMapping` by `typeName`, resolvers for `addedBy`, `url`, `thumbnailUrl` must be registered per concrete type (`ImageMedia`, `VideoMedia`, `LivestreamMedia`, `LinkMedia`), not on the `GameMedia` interface
- **@Skill `springboot-verification`**: Run after each task to verify build + format + tests pass

---

## Tasks

### Task 1: Database Migration & Enums

**Reference:** Design doc sections 3, 4

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
- Create: `src/main/java/com/wilton/playground/common/core/MediaType.java`
- Create: `src/main/java/com/wilton/playground/common/core/MediaSource.java`
- Create: `src/main/java/com/wilton/playground/common/core/UrlResolutionErrorCode.java`
- Create: `src/main/java/com/wilton/playground/common/core/LivestreamSource.java`

- [ ] **Step 1: Read the current V1 migration**

Read `src/main/resources/db/migration/V1__initial_schema.sql` and locate the `livestream` table DDL, its sequence, and all indexes.

- [ ] **Step 2: Replace `livestream` DDL with `game_media` DDL**

Remove from V1:
- `CREATE SEQUENCE livestream_seq ...`
- `CREATE TABLE livestream ...`
- `CREATE INDEX livestream_game_id_idx ...`
- `CREATE INDEX livestream_user_id_idx ...`
- `CONSTRAINT uq_livestream_game_user ...`

Add to V1 (in the same position where livestream was):

```sql
CREATE SEQUENCE game_media_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE game_media
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_media_seq'),
    game_id            BIGINT      NOT NULL,
    user_id            TEXT        NOT NULL,
    media_type         TEXT        NOT NULL,
    media_source       TEXT        NOT NULL,
    url                TEXT        NOT NULL CHECK (length(url) <= 2048),
    embed_url          TEXT,
    embed_width        INTEGER,
    embed_height       INTEGER,
    thumbnail_url      TEXT,
    title              TEXT,
    description        TEXT,
    resource_id        BIGINT,
    last_heartbeat_at  TIMESTAMPTZ,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_game_media_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_media_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_media_resource FOREIGN KEY (resource_id) REFERENCES resource_metadata (id) ON DELETE CASCADE
);

CREATE INDEX game_media_game_id_idx ON game_media (game_id);
CREATE INDEX game_media_game_type_idx ON game_media (game_id, media_type);
CREATE INDEX game_media_heartbeat_idx ON game_media (last_heartbeat_at) WHERE media_type = 'LIVESTREAM';
CREATE UNIQUE INDEX game_media_url_game_uniq ON game_media (url, game_id);
CREATE UNIQUE INDEX game_media_live_per_game_uniq ON game_media (game_id) WHERE media_type = 'LIVESTREAM';
```

Also move the `game_media_seq` entry into the sequence section at the top of the file (alongside `livestream_seq` which is being removed).

- [ ] **Step 3: Create `MediaType` enum**

```java
package com.wilton.playground.common.core;

public enum MediaType {
    IMAGE,
    VIDEO,
    LIVESTREAM,
    LINK
}
```

- [ ] **Step 4: Create `MediaSource` enum**

```java
package com.wilton.playground.common.core;

public enum MediaSource {
    UPLOAD,
    YOUTUBE,
    TWITCH,
    HUDL,
    VIMEO,
    TIKTOK,
    INSTAGRAM,
    CUSTOM_URL
}
```

- [ ] **Step 5: Create `UrlResolutionErrorCode` enum**

```java
package com.wilton.playground.common.core;

public enum UrlResolutionErrorCode {
    INVALID_SCHEME,
    SSRF_BLOCKED,
    TIMEOUT,
    UNREACHABLE,
    UNSUPPORTED_FORMAT
}
```

- [ ] **Step 6: Create `LivestreamSource` enum**

```java
package com.wilton.playground.common.core;

public enum LivestreamSource {
    YOUTUBE,
    TWITCH
}
```

Restricted subset of `MediaSource` for providers that support livestreaming. Used by `StartLivestreamInput`.

- [ ] **Step 7: Commit**

```
feat(core): replace livestream DDL with game_media DDL and add media enums
```

---

### Task 2: GameMedia Entity & Repository

**Reference:** Design doc sections 2, 5

**Files:**
- Create: `src/main/java/com/wilton/playground/core/domain/GameMedia.java`
- Create: `src/main/java/com/wilton/playground/core/repository/GameMediaRepository.java`

- [ ] **Step 1: Read existing entity and repository for patterns**

Read `src/main/java/com/wilton/playground/core/domain/Livestream.java` and `src/main/java/com/wilton/playground/core/repository/LivestreamRepository.java` to understand the entity/repository pattern.

- [ ] **Step 2: Create `GameMedia` entity**

```java
@Entity
@Table(
    name = "game_media",
    indexes = {
        @Index(name = "game_media_game_id_idx", columnList = "game_id"),
        @Index(name = "game_media_game_type_idx", columnList = "game_id, media_type")
    }
)
public class GameMedia extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_media_seq_gen")
    @SequenceGenerator(name = "game_media_seq_gen", sequenceName = "game_media_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private PlaygroundUser addedBy;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "media_type")
    private MediaType type;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "media_source")
    private MediaSource source;

    @NotNull
    @Column(name = "url", length = 2048)
    private String url;

    @Column(name = "embed_url")
    private String embedUrl;

    @Column(name = "embed_width")
    private Integer embedWidth;

    @Column(name = "embed_height")
    private Integer embedHeight;

    @Column(name = "thumbnail_url")
    private String thumbnailUrl;

    @Column(name = "title")
    private String title;

    @Column(name = "description", length = 1000)
    private String description;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resource_id")
    private ResourceMetadata resource;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    // Standard getters/setters. Optional.ofNullable() for nullable getters.
}
```

Match the annotation style from `Livestream.java` (same imports, `@Entity`, `@Table`, `@SequenceGenerator` pattern). Use `Optional.ofNullable()` from getters for nullable fields: `embedUrl`, `embedWidth`, `embedHeight`, `thumbnailUrl`, `title`, `description`, `resource`, `lastHeartbeatAt`.

- [ ] **Step 3: Create `GameMediaRepository`**

```java
public interface GameMediaRepository extends JpaRepository<GameMedia, Long>, JpaSpecificationExecutor<GameMedia> {

    Window<GameMedia> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameMedia> findByGame_IdAndType(
            Long gameId, MediaType type, ScrollPosition position, Limit limit, Sort sort);

    Optional<GameMedia> findByUrlAndGame_Id(String url, Long gameId);

    List<GameMedia> findByTypeAndCreatedDateBefore(MediaType type, Instant threshold);

    Optional<GameMedia> findByAddedBy_IdAndGame_IdAndType(String userId, Long gameId, MediaType type);

    Optional<GameMedia> findByResource_Id(Long resourceId);

    @Modifying
    @Query("UPDATE GameMedia gm SET gm.type = com.wilton.playground.common.core.MediaType.VIDEO, " +
           "gm.lastHeartbeatAt = null " +
           "WHERE gm.type = com.wilton.playground.common.core.MediaType.LIVESTREAM " +
           "AND gm.lastHeartbeatAt < :threshold")
    int transitionStaleLivestreams(@Param("threshold") Instant threshold);

    @Modifying
    @Query("UPDATE GameMedia gm SET gm.type = com.wilton.playground.common.core.MediaType.VIDEO, " +
           "gm.lastHeartbeatAt = null " +
           "WHERE gm.type = com.wilton.playground.common.core.MediaType.LIVESTREAM " +
           "AND gm.createdDate < :threshold")
    int transitionOldLivestreams(@Param("threshold") Instant threshold);

    @Modifying
    @Query("UPDATE GameMedia gm SET gm.lastHeartbeatAt = :now " +
           "WHERE gm.id = :id AND gm.type = com.wilton.playground.common.core.MediaType.LIVESTREAM")
    int updateHeartbeat(@Param("id") Long id, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE GameMedia gm SET gm.type = com.wilton.playground.common.core.MediaType.VIDEO, " +
           "gm.lastHeartbeatAt = null " +
           "WHERE gm.game.id = :gameId AND gm.type = com.wilton.playground.common.core.MediaType.LIVESTREAM")
    int endLivestreamsByGameId(@Param("gameId") Long gameId);

    @Query("SELECT COUNT(gm) FROM GameMedia gm WHERE gm.addedBy.id = :userId AND gm.game.id = :gameId " +
           "AND gm.source <> com.wilton.playground.common.core.MediaSource.UPLOAD AND gm.createdDate > :since")
    long countLinksPerGamePerUserSince(@Param("userId") String userId, @Param("gameId") Long gameId, @Param("since") Instant since);

    @Query("SELECT COUNT(gm) FROM GameMedia gm WHERE gm.addedBy.id = :userId " +
           "AND gm.source <> com.wilton.playground.common.core.MediaSource.UPLOAD AND gm.createdDate > :since")
    long countLinksPerUserSince(@Param("userId") String userId, @Param("since") Instant since);
}
```

Note: the `@Modifying` `@Query` methods are used because they involve bulk updates and conditions that cannot be expressed as derived queries. The rate limit count queries use `@Query` because they involve aggregation with time-based conditions.

- [ ] **Step 4: Commit**

```
feat(core): add GameMedia JPA entity and GameMediaRepository
```

---

### Task 3: Update Game Entity

**Reference:** Design doc section 2 (Relationship to `Game`)

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/domain/Game.java`

- [ ] **Step 1: Read current Game entity**

Read `src/main/java/com/wilton/playground/core/domain/Game.java` and locate the `Set<Livestream> livestreams` field and its getter/setter.

- [ ] **Step 2: Replace `Set<Livestream> livestreams` with `Set<GameMedia> gameMediaItems`**

Remove:
```java
@OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
private Set<Livestream> livestreams = new HashSet<>();
```
and its getter/setter.

Add:
```java
@OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
private Set<GameMedia> gameMediaItems = new HashSet<>();
```
with getter/setter.

Remove the `Livestream` import and add the `GameMedia` import.

- [ ] **Step 3: Commit**

```
feat(core): replace Livestream relationship with GameMedia on Game entity
```

---

### Task 4: Cerbos Policy & Derived Roles

**Reference:** Design doc section 12

**Files:**
- Create: `cerbos/policies/game_media.yaml`
- Modify: `cerbos/policies/derived_roles_common.yaml`

- [ ] **Step 1: Read existing Cerbos files**

Read `cerbos/policies/livestream.yaml`, `cerbos/policies/derived_roles_common.yaml`, and `cerbos/policies/derived_roles_game.yaml`.

- [ ] **Step 2: Update `derived_roles_common.yaml`**

Replace `livestream_creator` with `game_media_creator`:

```yaml
- name: game_media_creator
  parentRoles: ["user"]
  condition:
    match:
      expr: request.resource.attr.game_media_creator_id == request.principal.id
```

- [ ] **Step 3: Create `game_media.yaml` policy**

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - common_roles
    - game_roles
  resource: "game_media"
  rules:
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: |-
            !has(request.principal.attr.blocked_user_ids) ||
            size(request.principal.attr.blocked_user_ids) == 0 ||
            !(request.resource.attr.game_media_creator_id in request.principal.attr.blocked_user_ids)

    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous

    - actions:
        - create
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_editor
        - game_participant

    - actions:
        - start_livestream
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_participant

    - actions:
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_media_creator

    - actions:
        - delete
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_media_creator

    - actions:
        - delete
        - end_livestream
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_editor

    - actions:
        - end_livestream
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_media_creator

    - actions:
        - heartbeat
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_media_creator

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

- [ ] **Step 4: Commit**

```
feat(cerbos): add game_media policy and replace livestream_creator derived role
```

---

### Task 5: Service Exceptions & DTOs

**Reference:** Design doc sections 6, 7

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/exception/RateLimitExceededException.java`
- Create: `src/main/java/com/wilton/playground/core/service/exception/DuplicateMediaException.java`
- Create: `src/main/java/com/wilton/playground/core/service/exception/UrlResolutionException.java`
- Create: `src/main/java/com/wilton/playground/core/service/exception/GameNotInProgressException.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/UrlResolutionResult.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/StartLivestreamRequest.java`

- [ ] **Step 1: Read existing exception pattern**

Read an existing exception (e.g., `src/main/java/com/wilton/playground/user/exception/SelfActionException.java`) and an existing service DTO (e.g., `src/main/java/com/wilton/playground/core/service/dto/StartLivestreamRequest.java`) for patterns.

- [ ] **Step 2: Create `RateLimitExceededException`**

```java
package com.wilton.playground.core.service.exception;

public class RateLimitExceededException extends RuntimeException {
    private final int retryAfterSeconds;

    public RateLimitExceededException(String message, int retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
```

- [ ] **Step 3: Create `DuplicateMediaException`**

```java
package com.wilton.playground.core.service.exception;

public class DuplicateMediaException extends RuntimeException {
    private final Long existingGameMediaId;

    public DuplicateMediaException(String message, Long existingGameMediaId) {
        super(message);
        this.existingGameMediaId = existingGameMediaId;
    }

    public Long getExistingGameMediaId() {
        return existingGameMediaId;
    }
}
```

- [ ] **Step 4: Create `UrlResolutionException`**

```java
package com.wilton.playground.core.service.exception;

import com.wilton.playground.common.core.UrlResolutionErrorCode;

public class UrlResolutionException extends RuntimeException {
    private final UrlResolutionErrorCode errorCode;

    public UrlResolutionException(String message, UrlResolutionErrorCode errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    public UrlResolutionErrorCode getErrorCode() {
        return errorCode;
    }
}
```

- [ ] **Step 5: Create `GameNotInProgressException`**

```java
package com.wilton.playground.core.service.exception;

public class GameNotInProgressException extends RuntimeException {
    public GameNotInProgressException(String message) {
        super(message);
    }
}
```

- [ ] **Step 6: Create `UrlResolutionResult` record**

```java
package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;

public record UrlResolutionResult(
    MediaType type,
    MediaSource source,
    String resolvedUrl,
    String title,
    String description,
    String thumbnailUrl,
    String embedUrl,
    Integer embedWidth,
    Integer embedHeight
) {}
```

- [ ] **Step 7: Update `StartLivestreamRequest`**

Read the existing `StartLivestreamRequest.java`. Update it to include `embedUrl` and use `MediaSource` instead of `LivestreamProvider`:

```java
public record StartLivestreamRequest(
    Long gameId,
    MediaSource source,
    String title,
    String description,
    String url,
    String embedUrl
) {}
```

- [ ] **Step 8: Commit**

```
feat(core): add game media service exceptions and DTOs
```

---

### Task 6: GameMediaService Interface

**Reference:** Design doc section 6

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/GameMediaService.java`

- [ ] **Step 1: Read existing service interface for patterns**

Read `src/main/java/com/wilton/playground/core/service/LivestreamService.java`.

- [ ] **Step 2: Create `GameMediaService` interface**

```java
package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import org.springframework.data.domain.Window;

public interface GameMediaService {

    UrlResolutionResult resolveUrl(String rawUrl, Long gameId, PlaygroundPrincipal principal);

    GameMedia addGameMediaLink(String url, Long gameId, PlaygroundPrincipal principal);

    GameMedia createGameMediaForUpload(ResourceMetadata resource, Long gameId, PlaygroundPrincipal principal);

    void deleteGameMedia(Long id, PlaygroundPrincipal principal);

    GameMedia startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal);
    GameMedia endLivestream(Long id, PlaygroundPrincipal principal);
    GameMedia updateLivestream(UpdateLivestreamRequest request, PlaygroundPrincipal principal);
    GameMedia livestreamHeartbeat(Long id, PlaygroundPrincipal principal);

    void endLivestreamsByGame(Long gameId);

    Window<GameMedia> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);
}
```

- [ ] **Step 3: Commit**

```
feat(core): add GameMediaService interface
```

---

### Task 7: URL Resolution Service

**Reference:** Design doc section 7

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/UrlResolutionService.java`
- Create: `src/main/java/com/wilton/playground/core/service/impl/UrlResolutionServiceImpl.java`
- Create: `src/test/java/com/wilton/playground/core/service/impl/UrlResolutionServiceImplTest.java`

- [ ] **Step 1: Create `UrlResolutionService` interface**

```java
package com.wilton.playground.core.service;

import com.wilton.playground.core.service.dto.UrlResolutionResult;

public interface UrlResolutionService {
    UrlResolutionResult resolve(String rawUrl);
}
```

- [ ] **Step 2: Write failing tests for `UrlResolutionServiceImpl`**

Test cases with `MockitoAnnotations.openMocks(this)` + manual constructor injection. The impl uses a `RestClient` for HTTP requests -- mock the `RestClient.Builder` or use a test HTTP server (e.g., `MockWebServer`) for integration-like unit tests.

`@Nested class SchemeValidation`:
1. Rejects `http://` URLs -> `UrlResolutionException` with `INVALID_SCHEME`
2. Rejects `ftp://` URLs -> `UrlResolutionException` with `INVALID_SCHEME`
3. Accepts `https://` URLs

`@Nested class SsrfPrevention`:
1. Rejects `127.0.0.1` -> `UrlResolutionException` with `SSRF_BLOCKED`
2. Rejects `10.x.x.x` -> `UrlResolutionException` with `SSRF_BLOCKED`
3. Rejects `192.168.x.x` -> `UrlResolutionException` with `SSRF_BLOCKED`
4. Rejects `172.16.x.x` -> `UrlResolutionException` with `SSRF_BLOCKED`
5. Rejects `169.254.x.x` (link-local) -> `UrlResolutionException` with `SSRF_BLOCKED`

`@Nested class ProviderDetection`:
1. `youtube.com` -> `YOUTUBE`
2. `youtu.be` -> `YOUTUBE`
3. `twitch.tv` -> `TWITCH`
4. `hudl.com` -> `HUDL`
5. `vimeo.com` -> `VIMEO`
6. `tiktok.com` -> `TIKTOK`
7. `instagram.com` -> `INSTAGRAM`
8. `example.com` -> `CUSTOM_URL`

`@Nested class UrlNormalization`:
1. Strips URL fragments
2. Sorts query parameters alphabetically
3. Strips tracking parameters (`utm_*`, `fbclid`, `gclid`, etc.)
4. Normalizes `www` prefixes

`@Nested class UrlLengthValidation`:
1. Rejects URLs longer than 2048 characters

- [ ] **Step 3: Run tests to verify they fail**

```bash
./gradlew test --tests "com.wilton.playground.core.service.impl.UrlResolutionServiceImplTest"
```

- [ ] **Step 4a: Implement validation and normalization**

Implement the first three steps of the design doc section 7 flow:
1. URL length validation (reject > 2048 chars)
2. Scheme validation (only `https://` allowed)
3. URL normalization: canonical IDs for known providers (YouTube video ID extraction), fragment removal, query param sorting, tracking param stripping (`utm_*`, `feature`, `ref`), www prefix normalization

- [ ] **Step 4b: Implement DNS resolution, SSRF prevention, and IP pinning**

Implement design doc section 7 steps 4-5:
4. DNS resolution via `InetAddress.getByName()` + private IP blocking (`isSiteLocalAddress()`, `isLoopbackAddress()`, `isLinkLocalAddress()`, manual CIDR checks)
5. IP pinning: connect to the resolved IP directly with `Host` header set to original hostname (prevents DNS rebinding)
6. Redirect following (max 3 hops) with IP re-validation at each hop

Use `RestClient` with `connectTimeout(Duration.ofSeconds(2))` and `readTimeout(Duration.ofSeconds(3))`.

- [ ] **Step 4c: Implement provider detection and oEmbed fetching**

Implement design doc section 7 steps 6-7:
6. Provider detection: domain → `MediaSource` mapping for all known providers
7. oEmbed fetching for YouTube, Vimeo, TikTok, Instagram (with Facebook App Token). Extract `embedUrl` from `html` field via regex. Cache responses with `@Cacheable` (5-min TTL).

Instagram token configuration:
```yaml
playground:
  media:
    instagram:
      app-token: ${INSTAGRAM_APP_TOKEN:}
```

If Instagram token is not configured, fall back to OpenGraph extraction and log a warning at startup.

- [ ] **Step 4d: Implement OpenGraph fallback and type detection**

Implement design doc section 7 steps 8-9:
8. OpenGraph fallback: fetch HTML `<head>` only (stop after `</head>` or 100KB), extract `og:title`, `og:description`, `og:image`
9. Type detection: video providers → `VIDEO`, custom URLs → `LINK`. If oEmbed fails for a known provider, fall back to OpenGraph. If both fail, allow with null metadata.

- [ ] **Step 5: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.core.service.impl.UrlResolutionServiceImplTest"
```

- [ ] **Step 6: Commit**

```
feat(core): implement UrlResolutionService with SSRF prevention and oEmbed/OpenGraph
```

---

### Task 8: Rate Limiting

**Reference:** Design doc section 8

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/LinkSubmissionRateLimiter.java`
- Create: `src/main/java/com/wilton/playground/core/service/impl/LinkSubmissionRateLimiterImpl.java`
- Create: `src/main/java/com/wilton/playground/core/service/ResolveUrlRateLimiter.java`
- Create: `src/main/java/com/wilton/playground/core/service/impl/ResolveUrlRateLimiterImpl.java`
- Create: `src/test/java/com/wilton/playground/core/service/impl/LinkSubmissionRateLimiterImplTest.java`
- Create: `src/test/java/com/wilton/playground/core/service/impl/ResolveUrlRateLimiterImplTest.java`

- [ ] **Step 1: Write failing tests for `LinkSubmissionRateLimiterImpl`**

Test cases (`@Nested class PerGamePerUserHourlyLimit`):
1. Under limit (9 links in past hour) does not throw
2. At limit (10 links in past hour) throws `RateLimitExceededException`

Test cases (`@Nested class PerUserDailyLimit`):
1. Under limit (29 links in past 24h) does not throw
2. At limit (30 links in past 24h) throws `RateLimitExceededException`

Mock `GameMediaRepository` for the count queries.

- [ ] **Step 2: Implement `LinkSubmissionRateLimiter` interface and `LinkSubmissionRateLimiterImpl`**

```java
public interface LinkSubmissionRateLimiter {
    void checkRateLimit(String userId, Long gameId);
}
```

Implementation queries `GameMediaRepository`:
- Per-game per-user per-hour: `countLinksPerGamePerUserSince(userId, gameId, now - 1 hour)` <= 10
- Per-user per-day: `countLinksPerUserSince(userId, now - 24 hours)` <= 30

- [ ] **Step 3: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.core.service.impl.LinkSubmissionRateLimiterImplTest"
```

- [ ] **Step 4: Write failing tests for `ResolveUrlRateLimiterImpl`**

Test cases:
1. Under per-minute limit (19 requests) does not throw
2. At per-minute limit (20 requests) throws `RateLimitExceededException`
3. At per-hour limit (100 requests) throws `RateLimitExceededException`

- [ ] **Step 5: Implement `ResolveUrlRateLimiter` interface and `ResolveUrlRateLimiterImpl`**

```java
public interface ResolveUrlRateLimiter {
    void checkRateLimit(String userId);
}
```

Uses Bucket4j with `ConcurrentHashMap<String, Bucket>` keyed by user ID:
- Per-user: 20 requests per minute, 100 per hour
- Buckets evicted after 1 hour of inactivity

**Note:** Add Bucket4j dependency to `build.gradle`:
```gradle
implementation 'com.bucket4j:bucket4j_jdk17-core:8.14.0'
```

- [ ] **Step 6: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.core.service.impl.ResolveUrlRateLimiterImplTest"
```

- [ ] **Step 7: Commit**

```
feat(core): add link submission and URL resolution rate limiters
```

---

### Task 9: GameMediaServiceImpl

**Reference:** Design doc section 6

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/impl/GameMediaServiceImpl.java`
- Create: `src/test/java/com/wilton/playground/core/service/impl/GameMediaServiceImplTest.java`

- [ ] **Step 1: Write failing tests for `resolveUrl`**

Test cases (`@Nested class ResolveUrl`):
1. Game not found -> throws `ResourceNotFoundException`
2. Game not IN_PROGRESS or COMPLETE -> throws `GameNotInProgressException`
3. Cerbos denies create action -> throws `AccessDeniedException`
4. Rate limit exceeded -> throws `RateLimitExceededException`
5. Duplicate URL found -> throws `DuplicateMediaException`
6. Success -> returns `UrlResolutionResult`

Use `MockitoAnnotations.openMocks(this)` + manual constructor injection. Mock `GameService`, `GameMediaRepository`, `UrlResolutionService`, `ResolveUrlRateLimiter`, `LinkSubmissionRateLimiter`, and Cerbos dependencies.

- [ ] **Step 2: Write failing tests for `addGameMediaLink`**

Test cases (`@Nested class AddGameMediaLink`):
1. Game not found -> throws `ResourceNotFoundException`
2. Game not IN_PROGRESS or COMPLETE -> throws `GameNotInProgressException`
3. Rate limit exceeded -> throws `RateLimitExceededException`
4. Duplicate URL (from unique index) -> throws `DuplicateMediaException`
5. Success -> creates and returns `GameMedia` with correct fields
6. Lightweight re-validation: SSRF check on URL (no redirect following)

- [ ] **Step 3: Write failing tests for `createGameMediaForUpload`**

Test cases (`@Nested class CreateGameMediaForUpload`):
1. Image MIME type -> `GameMedia` with `type = IMAGE`, `source = UPLOAD`
2. Video MIME type -> `GameMedia` with `type = VIDEO`, `source = UPLOAD`
3. `url` set to resource key, `resource` FK set to `ResourceMetadata`

- [ ] **Step 4: Write failing tests for `deleteGameMedia`**

Test cases (`@Nested class DeleteGameMedia`):
1. Not found -> throws `ResourceNotFoundException`
2. Cerbos denies delete -> throws `AccessDeniedException`
3. Upload source -> deletes GameMedia and calls `ResourceService.deleteResource()`
4. External source -> deletes only GameMedia record

- [ ] **Step 5: Write failing tests for livestream lifecycle**

Test cases (`@Nested class LivestreamLifecycle`):
1. `startLivestream`: success -> creates `GameMedia` with `type = LIVESTREAM`, `lastHeartbeatAt = now`
2. `startLivestream`: game not IN_PROGRESS -> throws `GameNotInProgressException`
3. `startLivestream`: concurrent start (catches `DataIntegrityViolationException`) -> returns error
4. `endLivestream`: success -> transitions `type` to `VIDEO`, clears `lastHeartbeatAt`
5. `endLivestream`: already VIDEO -> returns entity as-is without error
6. `endLivestream`: not found -> throws `ResourceNotFoundException`
7. `updateLivestream`: success -> updates title/description
8. `updateLivestream`: not found -> throws `ResourceNotFoundException`
9. `livestreamHeartbeat`: success -> atomic UPDATE returns 1 row
10. `livestreamHeartbeat`: already ended (0 rows affected) -> throws `ResourceNotFoundException`
11. `endLivestreamsByGame`: calls bulk UPDATE query

- [ ] **Step 6: Run tests to verify they fail**

```bash
./gradlew test --tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest"
```

- [ ] **Step 7a: Implement `GameMediaServiceImpl` — constructor and URL resolution methods**

`@Service` with `@Autowired` constructor. Dependencies:
- `GameMediaRepository`, `GameRepository`, `PlaygroundUserRepository`
- `UrlResolutionService`, `ResolveUrlRateLimiter`, `LinkSubmissionRateLimiter`
- `ResourceService`
- Cerbos dependencies (`PermissionService`, `GameParticipantUserIdResolver`, `GameOwnershipResolver`)

Implement:
- `resolveUrl`: rate limit → game lookup → game status check → Cerbos auth → URL resolution → duplicate check
- `addGameMediaLink`: game lookup → game status check → Cerbos auth → lightweight re-validation (scheme + SSRF, no redirect following) → rate limit → duplicate check (catch `DataIntegrityViolationException`) → create entity

- [ ] **Step 7b: Implement upload and delete methods**

Implement:
- `createGameMediaForUpload`: determine MediaType from MIME, create entity with `source = UPLOAD`, `url = resource key`
- `deleteGameMedia`: lookup → Cerbos auth → if UPLOAD source, delegate resource deletion via `ResourceService` → delete entity

- [ ] **Step 7c: Implement livestream lifecycle methods**

Implement:
- `startLivestream`: game status check (IN_PROGRESS only) → Cerbos auth (`start_livestream`) → create entity, catch `DataIntegrityViolationException` for one-live-per-game constraint
- `endLivestream`: lookup → Cerbos auth (`end_livestream`) → if already VIDEO, return as-is → transition `type` from LIVESTREAM to VIDEO, clear `lastHeartbeatAt`
- `updateLivestream`: lookup → Cerbos auth (`update`) → update title/description
- `livestreamHeartbeat`: atomic `UPDATE ... WHERE media_type = 'LIVESTREAM'`, check affected rows (0 = already ended)
- `endLivestreamsByGame`: bulk transition via repository method

- [ ] **Step 7d: Implement `getGameMedia` with Cerbos integration**

Implement:
- `getGameMedia`: use `PlanResources` + `JpaQueryPlanAdapter` pattern for blocked user filtering, same approach as existing `LivestreamServiceImpl.getLivestreamsForGame()`
- Define `GAME_MEDIA_ATTR_MAP` with `game_media_creator_id` mapping

- [ ] **Step 8: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest"
```

- [ ] **Step 9: Commit**

```
feat(core): implement GameMediaServiceImpl with full CRUD and livestream lifecycle
```

---

### Task 10: Quartz Orphan Cleanup Job

**Reference:** Design doc section 9

**Files:**
- Create: `src/main/java/com/wilton/playground/core/job/OrphanLivestreamCleanupJob.java`
- Modify: `src/main/java/com/wilton/playground/configuration/QuartzConfiguration.java`
- Create: `src/test/java/com/wilton/playground/core/job/OrphanLivestreamCleanupJobTest.java`

- [ ] **Step 1: Write failing tests for `OrphanLivestreamCleanupJob`**

Test cases:
1. Heartbeat timeout: calls `transitionStaleLivestreams` with 3-minute threshold
2. Max duration: calls `transitionOldLivestreams` with 4-hour threshold
3. Logs count when transitions > 0
4. Does not log when transitions == 0

Mock `GameMediaRepository`.

- [ ] **Step 2: Run tests to verify they fail**

```bash
./gradlew test --tests "com.wilton.playground.core.job.OrphanLivestreamCleanupJobTest"
```

- [ ] **Step 3: Implement `OrphanLivestreamCleanupJob`**

```java
package com.wilton.playground.core.job;

import com.wilton.playground.core.repository.GameMediaRepository;
import java.time.Duration;
import java.time.Instant;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OrphanLivestreamCleanupJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(OrphanLivestreamCleanupJob.class);

    private final GameMediaRepository gameMediaRepository;

    @Autowired
    public OrphanLivestreamCleanupJob(GameMediaRepository gameMediaRepository) {
        this.gameMediaRepository = gameMediaRepository;
    }

    @Override
    @Transactional
    public void execute(JobExecutionContext context) {
        Instant heartbeatThreshold = Instant.now().minus(Duration.ofMinutes(3));
        int transitionedByHeartbeat = gameMediaRepository.transitionStaleLivestreams(heartbeatThreshold);

        Instant maxDurationThreshold = Instant.now().minus(Duration.ofHours(4));
        int transitionedByAge = gameMediaRepository.transitionOldLivestreams(maxDurationThreshold);

        if (transitionedByHeartbeat + transitionedByAge > 0) {
            log.info("Transitioned {} orphan livestreams (heartbeat: {}, max-duration: {})",
                transitionedByHeartbeat + transitionedByAge,
                transitionedByHeartbeat, transitionedByAge);
        }
    }
}
```

- [ ] **Step 4: Add Quartz beans to `QuartzConfiguration`**

```java
@Bean
public JobDetail orphanLivestreamCleanupJobDetail() {
    return JobBuilder.newJob(OrphanLivestreamCleanupJob.class)
            .withIdentity("orphanLivestreamCleanupJob")
            .storeDurably()
            .build();
}

@Bean
public Trigger orphanLivestreamCleanupTrigger(JobDetail orphanLivestreamCleanupJobDetail) {
    return TriggerBuilder.newTrigger()
            .forJob(orphanLivestreamCleanupJobDetail)
            .withIdentity("orphanLivestreamCleanupTrigger")
            .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                    .withIntervalInSeconds(60)
                    .repeatForever())
            .build();
}
```

Add necessary imports: `org.quartz.SimpleScheduleBuilder`.

- [ ] **Step 5: Run tests to verify they pass**

```bash
./gradlew test --tests "com.wilton.playground.core.job.OrphanLivestreamCleanupJobTest"
```

- [ ] **Step 6: Commit**

```
feat(core): add OrphanLivestreamCleanupJob with Quartz scheduling
```

---

### Task 11: GraphQL Schema

**Reference:** Design doc sections 10, 15; `.claudedoc/0075-game-media/game-media-schema.graphqls`

**Files:**
- Create: `src/main/resources/graphql/game-media.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`
- Modify: `src/main/resources/graphql/game.graphqls`
- Modify: `src/main/resources/graphql/errors.graphqls`
- Modify: `src/main/resources/graphql/resource.graphqls`

- [ ] **Step 1: Read all existing GraphQL schema files**

Read `schema.graphqls`, `game.graphqls`, `errors.graphqls`, `resource.graphqls`, and `livestream.graphqls`.

- [ ] **Step 2: Create `game-media.graphqls`**

Copy the contents of `.claudedoc/0075-game-media/game-media-schema.graphqls` into `src/main/resources/graphql/game-media.graphqls`. This includes:
- `MediaType` and `MediaSource` enums
- `GameMedia` interface and 4 concrete types (`ImageMedia`, `VideoMedia`, `LivestreamMedia`, `LinkMedia`)
- `GameMediaEdge`, `GameMediaConnection`
- `ResolveUrlInput`, `ResolveUrlResponse`, `ResolveUrlResult` union
- `AddGameMediaLinkInput`, `AddGameMediaLinkResponse`, `AddGameMediaLinkResult` union
- `DeleteGameMediaInput`, `DeleteGameMediaResponse`, `DeleteGameMediaResult` union
- `LivestreamSource` enum
- All livestream inputs/responses/unions (`StartLivestream*`, `EndLivestream*`, `UpdateLivestream*`, `LivestreamHeartbeat*`)
- `ConfirmGameMediaUploadResponse`

Do NOT include the commented-out subscription events or the "Changes to existing schema files" comments.

- [ ] **Step 3: Update `schema.graphqls`**

In `Query` type, add:
```graphql
"""
Resolve a URL to determine its type, provider, and metadata.
Returns a preview for the user to confirm before creating a GameMedia item.
"""
resolveUrl(input: ResolveUrlInput!): ResolveUrlResult!
```

In `Mutation` type:
- Update existing livestream mutations to use new result types (they already reference `StartLivestreamResult`, `EndLivestreamResult`, `UpdateLivestreamResult` which will now come from `game-media.graphqls`)
- Add new mutations:
```graphql
"""
Add a link as game media after URL resolution preview was confirmed.
"""
addGameMediaLink(input: AddGameMediaLinkInput!): AddGameMediaLinkResult!
"""
Delete a game media item.
"""
deleteGameMedia(input: DeleteGameMediaInput!): DeleteGameMediaResult!
"""
Send a heartbeat for an active livestream to prevent auto-cleanup.
"""
livestreamHeartbeat(input: LivestreamHeartbeatInput!): LivestreamHeartbeatResult!
```

- [ ] **Step 4: Update `game.graphqls`**

Remove the `livestreams` field from the `Game` type:
```graphql
# REMOVE:
livestreams(
  first: Int
  after: String
  last: Int
  before: String
): LivestreamConnection!
```

Change `Game.media` return type from `ResourceConnection!` to `GameMediaConnection!`:
```graphql
media(
  first: Int
  after: String
  last: Int
  before: String
): GameMediaConnection!
```

- [ ] **Step 5: Update `errors.graphqls`**

Remove:
```graphql
# ============================================================================
# Livestream Errors
# ============================================================================

type LivestreamNotFoundError implements Error {
  message: String!
  livestreamId: ID!
}
```

Add (in the Game Errors section or a new Game Media Errors section):
```graphql
# ============================================================================
# Game Media Errors
# ============================================================================

type GameMediaNotFoundError implements Error {
  message: String!
}

"""
The game is not in a valid status for this operation (must be IN_PROGRESS or COMPLETE).
"""
type GameNotInProgressError implements Error {
  message: String!
}
```

Note: `DuplicateMediaError`, `UrlResolutionError`, `RateLimitedError`, and `UrlResolutionErrorCode` are defined in `game-media.graphqls`.

- [ ] **Step 6: Update `resource.graphqls`**

Update the `ConfirmUploadResult` union to include `ConfirmGameMediaUploadResponse`:
```graphql
union ConfirmUploadResult = ConfirmUploadResponse | ConfirmGameMediaUploadResponse | ResourceNotFoundError
```

- [ ] **Step 7: Commit**

```
feat(graphql): add game media schema and update existing schemas
```

---

### Task 12: DTOs & Converters

**Reference:** Design doc section 11

**Files:**
- Create all DTO files listed in the file map (#21-36)
- Create all converter files listed in the file map (#37-38)
- Create all error DTO files listed in the file map (#39-43)

- [ ] **Step 1: Read existing DTOs and converters for patterns**

Read existing DTOs: `LivestreamGraphQLDto.java`, `StartLivestreamInputGraphQLDto.java`, `StartLivestreamResponseGraphQLDto.java`. Read existing converters: `LivestreamToLivestreamGraphQLDto.java`, `StartLivestreamInputGraphQLDtoToStartLivestreamRequest.java`. Read existing error DTOs: `LivestreamNotFoundError.java`.

- [ ] **Step 2: Create `GameMediaGraphQLDto`**

A class (not record) that implements `HasUserGraphQLDto` (or a similar interface for batch user loading). Fields: `id` (Long), `gameId` (Long), `userId` (String), `type` (MediaType -- for `__resolveType` only), `source` (MediaSource), `url` (String), `embedUrl` (String), `embedWidth` (Integer), `embedHeight` (Integer), `thumbnailUrl` (String), `title` (String), `description` (String), `createdAt` (Instant), `updatedAt` (Instant). Standard getters/setters.

**Important:** The `type` field is NOT exposed as a GraphQL field on concrete types -- it drives `__resolveType` only.

- [ ] **Step 3: Create input DTOs**

All are records:
- `ResolveUrlInputGraphQLDto(String url, Long gameId)` -- `@NotEmpty` on `url`, `@NotNull` on `gameId`
- `AddGameMediaLinkInputGraphQLDto(String url, Long gameId)` -- `@NotEmpty` on `url`, `@NotNull` on `gameId`
- `DeleteGameMediaInputGraphQLDto(Long id)` -- `@NotNull` on `id`
- `StartLivestreamInputGraphQLDto(Long gameId, LivestreamSource source, String title, String description, String url, String embedUrl)` -- replaces existing
- `EndLivestreamInputGraphQLDto(Long id)` -- replaces existing
- `UpdateLivestreamInputGraphQLDto(Long id, String title, String description)` -- replaces existing
- `LivestreamHeartbeatInputGraphQLDto(Long id)` -- new

Note: `LivestreamSource` is a separate Java enum (file #2a) matching the GraphQL `enum LivestreamSource { YOUTUBE, TWITCH }`. The input DTO uses `LivestreamSource` directly. The `StartLivestreamInputGraphQLDtoToStartLivestreamRequest` converter maps `LivestreamSource.YOUTUBE` → `MediaSource.YOUTUBE` (and same for TWITCH).

- [ ] **Step 4: Create response DTOs**

All are records:
- `ResolveUrlResponseGraphQLDto(MediaType type, MediaSource source, String resolvedUrl, String title, String description, String thumbnailUrl, String embedUrl, Integer embedWidth, Integer embedHeight)`
- `AddGameMediaLinkResponseGraphQLDto(GameMediaGraphQLDto gameMedia)`
- `DeleteGameMediaResponseGraphQLDto(Long id)` -- implements `DeleteResponse` equivalent
- `StartLivestreamResponseGraphQLDto(GameMediaGraphQLDto gameMedia)` -- replaces existing
- `EndLivestreamResponseGraphQLDto(GameMediaGraphQLDto gameMedia)` -- replaces existing
- `UpdateLivestreamResponseGraphQLDto(GameMediaGraphQLDto gameMedia)` -- replaces existing
- `LivestreamHeartbeatResponseGraphQLDto(GameMediaGraphQLDto gameMedia)` -- new
- `ConfirmGameMediaUploadResponseGraphQLDto(GameMediaGraphQLDto gameMedia)` -- new

- [ ] **Step 5: Create error DTOs**

All are records in `com.wilton.playground.common.controller.dto.error`:
- `DuplicateMediaError(String message, Long existingGameMediaId)`
- `UrlResolutionError(String message, UrlResolutionErrorCode errorCode)`
- `RateLimitedError(String message, int retryAfterSeconds)`
- `GameMediaNotFoundError(String message)`
- `GameNotInProgressError(String message)`

- [ ] **Step 6: Create `GameMediaToGameMediaGraphQLDto` converter**

`@Component` implementing `Converter<GameMedia, GameMediaGraphQLDto>`. Maps entity fields to DTO fields. `userId` comes from `gameMedia.getAddedBy().getId()`. `gameId` comes from `gameMedia.getGame().getId()`.

- [ ] **Step 7: Create updated `StartLivestreamInputGraphQLDtoToStartLivestreamRequest` converter**

Maps from the new `StartLivestreamInputGraphQLDto` to the updated `StartLivestreamRequest`. Maps `LivestreamSource` to `MediaSource` (YOUTUBE -> YOUTUBE, TWITCH -> TWITCH).

- [ ] **Step 8: Commit**

```
feat(core): add game media DTOs, converters, and error types
```

---

### Task 13: GraphQL Controller

**Reference:** Design doc section 10

**Files:**
- Create: `src/main/java/com/wilton/playground/core/controller/GameMediaController.java`
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/GraphQLConfig.java`
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java`

- [ ] **Step 1: Read existing controller for patterns**

Read `src/main/java/com/wilton/playground/core/controller/LivestreamController.java` for the exact annotation, exception-catching, and batch mapping patterns.

- [ ] **Step 2a: Create `GameMediaController` — schema mappings and batch mappings**

`@RestController` with `@Autowired` constructor. Dependencies: `GameMediaService`, `ConversionService`, `PlaygroundUserService`, `ResourceService` (for presigned URL generation).

**Schema mapping:**
- `@SchemaMapping(typeName = "Game", field = "media")` — replaces `ResourceController.gameMedia()`. Sort by `id` DESCENDING for top-down pagination.

**Batch mappings (per concrete type):**
- `@BatchMapping(typeName = "ImageMedia", field = "addedBy")`
- `@BatchMapping(typeName = "VideoMedia", field = "addedBy")`
- `@BatchMapping(typeName = "LivestreamMedia", field = "addedBy")`
- `@BatchMapping(typeName = "LinkMedia", field = "addedBy")`

All four delegate to a shared `resolveAddedBy(List<GameMediaGraphQLDto>)` private method. Use `HashMap` for the result map (values can be null due to blocked user filtering).

- [ ] **Step 2b: Add field resolvers for `url` and `thumbnailUrl`**

**Field resolvers (per concrete type) for `url`:**
- `@SchemaMapping(typeName = "ImageMedia", field = "url")` — for UPLOAD source, generate presigned URL from resource key via `ResourceService`; for external, return stored URL
- Same for `VideoMedia`, `LivestreamMedia`, `LinkMedia`

**Field resolvers (per concrete type) for `thumbnailUrl`:**
- Same pattern as `url` — for UPLOAD source, generate presigned thumbnail URL; for external, return stored thumbnailUrl

- [ ] **Step 2c: Add query and mutation mappings**

**Query:**
- `@PreAuthorize("isAuthenticated()")` `@QueryMapping` `resolveUrl(@Argument ResolveUrlInputGraphQLDto input, ...)` — catches `ResourceNotFoundException` → `GameNotFoundError`, `GameNotInProgressException` → `GameNotInProgressError`, `DuplicateMediaException` → `DuplicateMediaError`, `UrlResolutionException` → `UrlResolutionError`, `RateLimitExceededException` → `RateLimitedError`

**Mutations:**
- `addGameMediaLink` -- same exception catching pattern
- `deleteGameMedia` -- catches `ResourceNotFoundException` -> `GameMediaNotFoundError`
- `startLivestream` -- catches `ResourceNotFoundException` -> `GameNotFoundError`, `GameNotInProgressException` -> `GameNotInProgressError`
- `endLivestream` -- catches `ResourceNotFoundException` -> `GameMediaNotFoundError`
- `updateLivestream` -- catches `ResourceNotFoundException` -> `GameMediaNotFoundError`
- `livestreamHeartbeat` -- catches `ResourceNotFoundException` -> `GameMediaNotFoundError`

All mutations use `@PreAuthorize("isAuthenticated()")`.

- [ ] **Step 3: Add `GameMedia` interface type resolver to `GraphQLConfig`**

```java
.type("GameMedia", typeWiring -> typeWiring.typeResolver(env -> {
    Object javaObject = env.getObject();
    if (javaObject instanceof GameMediaGraphQLDto dto) {
        return switch (dto.getType()) {
            case IMAGE -> env.getSchema().getObjectType("ImageMedia");
            case VIDEO -> env.getSchema().getObjectType("VideoMedia");
            case LIVESTREAM -> env.getSchema().getObjectType("LivestreamMedia");
            case LINK -> env.getSchema().getObjectType("LinkMedia");
        };
    }
    return null;
}))
```

Add the import for `GameMediaGraphQLDto`.

Also **remove** the old `Livestream` / `LivestreamGraphQLDto` type mapping from `GraphQLConfig` (if one exists for the `Livestream` type or `HasUser` resolver referencing `LivestreamGraphQLDto`).

- [ ] **Step 4: Update `ResultUnionTypeResolverConfiguration`**

Remove:
```java
// Livestream unions
wiringBuilder.type("StartLivestreamResult", b -> b.typeResolver(resolver));
wiringBuilder.type("EndLivestreamResult", b -> b.typeResolver(resolver));
wiringBuilder.type("UpdateLivestreamResult", b -> b.typeResolver(resolver));
```

Add:
```java
// Game media unions
wiringBuilder.type("ResolveUrlResult", b -> b.typeResolver(resolver));
wiringBuilder.type("AddGameMediaLinkResult", b -> b.typeResolver(resolver));
wiringBuilder.type("DeleteGameMediaResult", b -> b.typeResolver(resolver));
wiringBuilder.type("StartLivestreamResult", b -> b.typeResolver(resolver));
wiringBuilder.type("EndLivestreamResult", b -> b.typeResolver(resolver));
wiringBuilder.type("UpdateLivestreamResult", b -> b.typeResolver(resolver));
wiringBuilder.type("LivestreamHeartbeatResult", b -> b.typeResolver(resolver));
```

- [ ] **Step 5: Commit**

```
feat(core): add GameMediaController and configure GraphQL type resolvers
```

---

### Task 14: Update ResourceController

**Reference:** Design doc sections 10, 14

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/file/controller/ResourceController.java`
- Modify: `src/main/java/com/wilton/playground/common/file/service/impl/ResourceServiceImpl.java`

- [ ] **Step 1: Read current `ResourceController` and `ResourceServiceImpl`**

Read both files. Focus on `confirmUpload()` and `gameMedia()` methods, and `deleteResource()`.

- [ ] **Step 2: Remove `gameMedia()` schema mapping from `ResourceController`**

Delete the entire `gameMedia()` method -- this is now handled by `GameMediaController`.

- [ ] **Step 3: Update `confirmUpload()` to handle game media context**

After confirming the resource, detect if the owner type is `GAME`. If so, create a `GameMedia` entity via `gameMediaService.createGameMediaForUpload()` and return `ConfirmGameMediaUploadResponseGraphQLDto` instead of `ConfirmUploadResponseGraphQLDto`.

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public Object confirmUpload(
        @Argument ConfirmUploadInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
    try {
        ResourceMetadata resourceMetadata = resourceService.confirmUpload(input.resourceId(), principal);

        if (resourceMetadata.getOwnerType() == ResourceOwnerType.GAME) {
            Long gameId = Long.parseLong(resourceMetadata.getOwnerEntityId());
            GameMedia gameMedia = gameMediaService.createGameMediaForUpload(resourceMetadata, gameId, principal);
            GameMediaGraphQLDto dto = conversionService.convert(gameMedia, GameMediaGraphQLDto.class);
            return new ConfirmGameMediaUploadResponseGraphQLDto(dto);
        }

        return new ConfirmUploadResponseGraphQLDto(
                conversionService.convert(resourceMetadata, ResourceGraphQLDto.class));
    } catch (ResourceNotFoundException e) {
        return new ResourceNotFoundError(e.getMessage());
    }
}
```

Add `GameMediaService` to the constructor dependencies.

- [ ] **Step 4: Add guard in `ResourceServiceImpl.deleteResource()`**

Before deleting a resource, check if it's linked to a `GameMedia`:

```java
Optional<GameMedia> linkedMedia = gameMediaRepository.findByResource_Id(resourceId);
if (linkedMedia.isPresent()) {
    throw new IllegalStateException(
        "Resource " + resourceId + " is linked to GameMedia " + linkedMedia.get().getId()
        + ". Use deleteGameMedia instead.");
}
```

Add `GameMediaRepository` to the constructor dependencies.

- [ ] **Step 5: Commit**

```
feat(core): update ResourceController for game media upload flow and add deletion guard
```

**Testing note:** The `confirmUpload()` game media path and the `deleteResource()` guard should be covered in Task 19 (GraphQL controller tests) for the `ConfirmGameMediaUploadResponse` union member, and in Task 20 (integration tests) for the full upload → confirmUpload → GameMedia creation flow. Add test cases for:
- `confirmUpload` returns `ConfirmGameMediaUploadResponse` when owner type is GAME
- `deleteResource` throws when resource is linked to a GameMedia
- `confirmUpload` + `GameMedia` creation are in the same `@Transactional` boundary

---

### Task 15: Spring Events Integration

**Reference:** Design doc section 13

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java`

- [ ] **Step 1: Read current `GameNotificationListener`**

Read `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java`.

- [ ] **Step 2: Replace `LivestreamService` with `GameMediaService`**

Change the dependency from `LivestreamService livestreamService` to `GameMediaService gameMediaService`. Update the constructor accordingly.

Update `onGameEnd()`:
```java
@ApplicationModuleListener
public void onGameEnd(GameEndedEvent event) {
    log.info("Game finished: {}", event.gameId());
    gameMediaService.endLivestreamsByGame(event.gameId());
}
```

Note: `endLivestreamsByGame` on `GameMediaService` does not take a `PlaygroundPrincipal` parameter -- it's a system-level operation.

- [ ] **Step 3: Commit**

```
feat(core): update GameNotificationListener to use GameMediaService
```

---

### Task 16: Delete Old Livestream Code

**Files:**
- Delete all files listed in the "Files to Delete" section of the file map (#68-85)

- [ ] **Step 1: Delete livestream domain files**

Delete: `Livestream.java`, `LivestreamProvider.java`, `LivestreamStatus.java`

- [ ] **Step 2: Delete livestream repository**

Delete: `LivestreamRepository.java`

- [ ] **Step 3: Delete livestream service files**

Delete: `LivestreamService.java`, `LivestreamServiceImpl.java`, `LivestreamSaveRequest.java`, `EndLivestreamRequest.java`

**RETAIN:** `UpdateLivestreamRequest.java` — reused as-is (same fields). Do NOT delete.

- [ ] **Step 4: Delete livestream controller and DTOs**

Delete: `LivestreamController.java`, `LivestreamGraphQLDto.java`, and the old versions of `StartLivestreamInputGraphQLDto.java`, `StartLivestreamResponseGraphQLDto.java`, `EndLivestreamInputGraphQLDto.java`, `EndLivestreamResponseGraphQLDto.java`, `UpdateLivestreamInputGraphQLDto.java`, `UpdateLivestreamResponseGraphQLDto.java`

**Important:** Only delete these old DTOs if the new replacements from Task 12 have been created. The new DTOs have the same names but are in the same package with different field signatures.

- [ ] **Step 5: Delete livestream converters**

Delete: `LivestreamToLivestreamGraphQLDto.java`, `EndLivestreamInputGraphQLDtoToEndLivestreamRequest.java`, and the old `StartLivestreamInputGraphQLDtoToStartLivestreamRequest.java`

**Important:** Only delete the old `StartLivestreamInputGraphQLDtoToStartLivestreamRequest.java` if the new version from Task 12 has been created.

**RETAIN:** `UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest.java` — reused as-is (same fields). Do NOT delete.

- [ ] **Step 6: Delete livestream error DTO**

Delete: `LivestreamNotFoundError.java`

- [ ] **Step 7: Delete livestream GraphQL schema**

Delete: `livestream.graphqls`

- [ ] **Step 8: Delete livestream Cerbos policy**

Delete: `cerbos/policies/livestream.yaml`

- [ ] **Step 9: Delete livestream test files**

Delete: `LivestreamServiceImplTest.java`, `LivestreamControllerGraphQlTest.java`

- [ ] **Step 10: Commit**

```
refactor: delete all livestream model code
```

---

### Task 17: Build Verification + Fix Compilation

**Reference:** @Skill `springboot-verification`

- [ ] **Step 1: Run `spotlessApply`**

```bash
./gradlew spotlessApply
```

- [ ] **Step 2: Run build**

```bash
./gradlew build
```

- [ ] **Step 3: Fix any compilation errors**

After deleting the livestream code and adding the game media code, there may be remaining references. Search for:
- Any imports of deleted classes (`Livestream`, `LivestreamService`, `LivestreamProvider`, `LivestreamStatus`, `LivestreamGraphQLDto`, etc.)
- Any remaining references to deleted livestream types
- Missing imports in modified files
- Any references to `Game.getLivestreams()` or `Game.setLivestreams()`

Fix all issues.

- [ ] **Step 4: Run tests**

```bash
./gradlew test
```

Fix any test failures.

- [ ] **Step 5: Commit**

```
fix: resolve compilation errors from livestream-to-game-media migration
```

---

### Task 18: Repository Data JPA Tests

**Reference:** Test patterns from `AbstractDataJpaTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/core/repository/GameMediaRepositoryTest.java`

- [ ] **Step 1: Read `AbstractDataJpaTest`**

Read `src/test/java/com/wilton/playground/common/repository/AbstractDataJpaTest.java` to understand the `@DataJpaTest` pattern.

- [ ] **Step 2: Write tests for derived query methods**

`@Nested class DerivedQueries`:
1. `findByUrlAndGame_Id` -- returns entity when exists, empty when not
2. `findByGame_Id` -- returns paginated results, verify descending order
3. `findByGame_IdAndType` -- returns only LIVESTREAM items
4. `findByAddedBy_IdAndGame_IdAndType` -- returns entity for specific user/game/type
5. `findByResource_Id` -- returns entity linked to resource

- [ ] **Step 3: Write tests for unique index enforcement**

`@Nested class UniqueConstraints`:
1. `game_media_url_game_uniq` -- verify `DataIntegrityViolationException` on duplicate URL+game
2. `game_media_live_per_game_uniq` -- verify only one LIVESTREAM per game (second insert throws `DataIntegrityViolationException`)
3. Same URL in different games is allowed

- [ ] **Step 4: Write tests for bulk update queries**

`@Nested class BulkUpdates`:
1. `transitionStaleLivestreams` -- transitions LIVESTREAM with old heartbeat to VIDEO
2. `transitionOldLivestreams` -- transitions LIVESTREAM older than threshold to VIDEO
3. `endLivestreamsByGameId` -- transitions all LIVESTREAM items for a game to VIDEO
4. `updateHeartbeat` -- updates lastHeartbeatAt for LIVESTREAM, returns 1; returns 0 for VIDEO

- [ ] **Step 5: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.core.repository.GameMediaRepositoryTest"
```

- [ ] **Step 6: Commit**

```
test(core): add GameMediaRepositoryTest
```

---

### Task 19: GraphQL Controller Tests

**Reference:** Test patterns from `AbstractGraphQlTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/core/controller/GameMediaControllerGraphQlTest.java`

- [ ] **Step 1: Read `AbstractGraphQlTest` and an existing controller test**

Read `src/test/java/com/wilton/playground/common/graphql/AbstractGraphQlTest.java` and an existing controller test (e.g., `GameControllerGraphQlTest.java`) to understand the pattern.

- [ ] **Step 2: Write tests for `resolveUrl` query**

Test cases (`@Nested class ResolveUrl`):
1. Success -- returns `ResolveUrlResponse` with correct fields
2. Duplicate URL -- returns `DuplicateMediaError` with `existingGameMediaId`
3. Rate limited -- returns `RateLimitedError` with `retryAfterSeconds`
4. SSRF blocked -- returns `UrlResolutionError` with `errorCode = SSRF_BLOCKED`
5. Game not in progress -- returns `GameNotInProgressError`
6. Game not found -- returns `GameNotFoundError`

- [ ] **Step 3: Write tests for `addGameMediaLink` mutation**

Test cases (`@Nested class AddGameMediaLink`):
1. Success -- returns `AddGameMediaLinkResponse` with `gameMedia`
2. Duplicate URL -- returns `DuplicateMediaError`
3. Rate limited -- returns `RateLimitedError`
4. Game not in progress -- returns `GameNotInProgressError`

- [ ] **Step 4: Write tests for `deleteGameMedia` mutation**

Test cases:
1. Success (own media) -- returns `DeleteGameMediaResponse` with `id`
2. Not found -- returns `GameMediaNotFoundError`

- [ ] **Step 5: Write tests for livestream mutations**

`startLivestream`, `endLivestream`, `updateLivestream`, `livestreamHeartbeat` -- success and error cases.

- [ ] **Step 6: Write tests for `Game.media` connection**

Test the schema mapping returns `GameMediaConnection` with correct types via `__typename`.

- [ ] **Step 7: Write tests for type resolution**

Verify `__typename` is `ImageMedia` / `VideoMedia` / `LivestreamMedia` / `LinkMedia` based on `mediaType`.

- [ ] **Step 8: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.core.controller.GameMediaControllerGraphQlTest"
```

- [ ] **Step 9: Commit**

```
test(core): add GameMediaControllerGraphQlTest
```

---

### Task 20: Integration Tests

**Reference:** Test patterns from `AbstractIntegrationTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/GameMediaIntegrationTest.java`

- [ ] **Step 1: Read `AbstractIntegrationTest`**

Read `src/test/java/com/wilton/playground/integration/AbstractIntegrationTest.java` to understand the Testcontainers setup, `authenticatedTester()`, and data setup patterns.

- [ ] **Step 2: Write link flow tests**

`@Nested class LinkFlow`:
1. `resolveUrl` returns preview data for a YouTube URL
2. `addGameMediaLink` creates `VideoMedia` for YouTube URL
3. Duplicate link detection: add same URL twice -> `DuplicateMediaError`
4. `Game.media` connection returns the added link with correct `__typename`

- [ ] **Step 3: Write livestream lifecycle tests**

`@Nested class LivestreamLifecycle`:
1. `startLivestream` -> `livestreamHeartbeat` -> `endLivestream` -> verify `__typename` transitions from `LivestreamMedia` to `VideoMedia`
2. Game not in progress -> `GameNotInProgressError`
3. Second concurrent livestream -> error

- [ ] **Step 4: Write delete tests**

`@Nested class DeleteGameMedia`:
1. Delete own media -> removed from gallery
2. Delete as organizer -> allowed

- [ ] **Step 5: Write authorization tests**

`@Nested class Authorization`:
1. Non-participant cannot add media
2. Non-participant cannot resolve URLs
3. Blocked user media is excluded from `Game.media`

- [ ] **Step 6: Write game status check tests**

`@Nested class GameStatusCheck`:
1. Operations fail on SCHEDULED games
2. Operations succeed on IN_PROGRESS games
3. Operations succeed on COMPLETE games (for link/media, not startLivestream)

- [ ] **Step 7: Run all integration tests**

```bash
./gradlew test --tests "com.wilton.playground.integration.GameMediaIntegrationTest"
```

- [ ] **Step 8: Commit**

```
test(integration): add GameMediaIntegrationTest
```

---

### Task 21: Final Verification

**Reference:** @Skill `springboot-verification`

- [ ] **Step 1: Format code**

```bash
./gradlew spotlessApply
```

- [ ] **Step 2: Full build**

```bash
./gradlew build
```

- [ ] **Step 3: Full test suite**

```bash
./gradlew test
```

- [ ] **Step 4: Review diff**

```bash
git diff main --stat
```

Verify:
- No remaining references to `Livestream`, `LivestreamService`, `LivestreamController`, etc. in non-test code (except imports of new `LivestreamSource` enum if used)
- No deleted files accidentally still imported
- All GraphQL schema types have corresponding Java DTOs and vice versa
- The `GameMedia` interface type resolver covers all four concrete types
- Batch mappings are registered for all four concrete types (`ImageMedia`, `VideoMedia`, `LivestreamMedia`, `LinkMedia`)
- `Game.media` returns `GameMediaConnection` (not `ResourceConnection`)
- `Game.livestreams` field is removed
- Cerbos `livestream.yaml` is deleted and `game_media.yaml` is in its place
- `derived_roles_common.yaml` has `game_media_creator` (not `livestream_creator`)

- [ ] **Step 5: Commit any final fixes**

```
chore: final cleanup for game media migration
```
