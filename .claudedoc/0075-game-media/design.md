# GameMedia Backend Design

## 1. Overview

This feature consolidates two separate systems -- the `Livestream` entity and the `Resource`-based game media gallery -- into a unified `GameMedia` model. Every piece of content associated with a game (uploaded photo, YouTube embed, Twitch livestream, Hudl film link, league recap article) becomes a `GameMedia` item. The gallery renders each item based on its concrete GraphQL type (`ImageMedia`, `VideoMedia`, `LivestreamMedia`, `LinkMedia`) and `source`.

### Interface-based GraphQL design

The GraphQL layer uses an interface (`GameMedia`) with four concrete types instead of a single type with nullable fields. The JPA entity remains a single `GameMedia` entity with a `mediaType` discriminator column -- the GraphQL `__resolveType` maps `mediaType` to the correct concrete type name.

**Why interfaces:**
- `__typename` replaces the `MediaType` enum as the type discriminator on persisted entities. The GraphQL runtime validates `__typename`; enums are unchecked.
- Type-specific fields (`embedUrl`/`embedWidth`/`embedHeight` on videos/livestreams, `description` on videos/livestreams/links) are only present on the types where they are valid, instead of being nullable on all items.
- `MediaStatus` is eliminated entirely. A `LivestreamMedia` is always live by definition. When a livestream ends, the backend changes `mediaType` from `LIVESTREAM` to `VIDEO`, and the GraphQL layer returns a `VideoMedia`. Status is implicit in `__typename`.
- The frontend uses plain `fetch()` with `json-to-graphql-query` (no normalized cache), so `__typename` changes during livestream-to-video transitions are free.

**Type resolution approach:** A single `GameMediaGraphQLDto` with a `mediaType` field drives `__resolveType` in `GraphQLConfig`. The `RuntimeWiringConfigurer` maps `mediaType` to the concrete type name (`IMAGE` -> `ImageMedia`, `VIDEO` -> `VideoMedia`, `LIVESTREAM` -> `LivestreamMedia`, `LINK` -> `LinkMedia`). This is simpler than maintaining four separate DTOs since the JPA entity is one table.

### What gets replaced

- The `Livestream` entity, repository, service, controller, DTOs, converters, Cerbos policy, and `livestream.graphqls` schema are all removed
- The `Game.media` connection return type changes from `ResourceConnection` to `GameMediaConnection`
- The `Game.livestreams` connection field is removed entirely
- The `LivestreamProvider`, `LivestreamStatus`, and `LivestreamNotFoundError` types are removed
- The `livestream_creator` derived role in `derived_roles_common.yaml` is replaced with `game_media_creator`
- The existing `GameNotificationListener.onGameEnd` call to `livestreamService.endLivestreamsByGame()` changes to call `gameMediaService.endLivestreamsByGame()`

### What stays

- The `Resource` / `ResourceMetadata` system remains intact for file uploads (profile pictures, chat media, game media uploads)
- The existing upload flow (`requestUpload` / `confirmUpload`) continues to work unchanged for `UPLOAD` source items
- `GameMedia` wraps `ResourceMetadata` via a nullable FK for upload-sourced items internally (the `Resource` type is not exposed to clients via the `GameMedia` GraphQL type)

## 2. JPA Entity Design

### `GameMedia` entity

Package: `com.wilton.playground.core.domain`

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

    // Standard getters and setters, including Optional.ofNullable() for nullable fields
}
```

**Key design decisions:**

- `addedBy` is a `PlaygroundUser` FK (not just `createdBy` audit field) so we can resolve the `GameMedia.addedBy: User!` GraphQL field via a `@BatchMapping`
- **`url` field dual semantics**: For `UPLOAD` source items, `url` stores the S3 resource key (e.g., `game-media/123/abc.jpg`). The `@SchemaMapping` resolver generates a presigned URL at query time from this key. For external sources, `url` stores the resolved external URL directly. This avoids storing ephemeral presigned URLs in the database while keeping a single non-null column for uniqueness constraints.
- `resource` is nullable -- only non-null for `UPLOAD` source items. Not exposed in the GraphQL schema; used internally for S3 operations (cascade delete of S3 objects when deleting upload-backed media).
- `lastHeartbeatAt` supports the livestream heartbeat mechanism. Null for non-livestream items. The orphan cleanup job queries `WHERE media_type = 'LIVESTREAM' AND last_heartbeat_at < threshold`.
- `embedUrl`, `embedWidth`, `embedHeight`, `thumbnailUrl`, `title`, `description` are all nullable (stored as fields, returned via `Optional.ofNullable()` from getters per project convention)
- **No `status` column.** Status is implicit in `mediaType`: `LIVESTREAM` means live, everything else is active. When a livestream ends, `mediaType` changes from `LIVESTREAM` to `VIDEO`.

### Relationship to `Game`

Add a `@OneToMany` on `Game` for cascade delete:

```java
// In Game.java
@OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
private Set<GameMedia> gameMediaItems = new HashSet<>();
```

Remove the existing `Set<Livestream> livestreams` field from `Game`.

## 3. Enums

Package: `com.wilton.playground.common.core`

### `MediaType`

```java
public enum MediaType {
    IMAGE,
    VIDEO,
    LIVESTREAM,
    LINK
}
```

This enum is used as the JPA discriminator column (`media_type`) and drives GraphQL `__resolveType`. It is NOT exposed as a GraphQL field on any concrete type -- `__typename` is the client-facing discriminator. The `MediaType` enum only appears in the `ResolveUrlResponse.type` GraphQL field for preview purposes.

### `MediaSource`

```java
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

### Removed enums

- `LivestreamProvider` -- replaced by `MediaSource.YOUTUBE` / `MediaSource.TWITCH`
- `LivestreamStatus` -- eliminated. Status is implicit in `MediaType`: `LIVESTREAM` = live, `VIDEO` = active.
- `MediaStatus` -- not needed. There is no `MediaStatus` Java enum.

## 4. Database Schema / Flyway Migration

Since all changes go into the V1 migration (per CLAUDE.md), the existing `livestream` table is replaced by the `game_media` table.

### Remove from V1

- `livestream_seq` sequence
- `livestream` table and its indexes

### Add to V1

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
    description         TEXT,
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

**Index and constraint rationale:**

- `game_media_game_id_idx` -- paginated `Game.media` connection queries
- `game_media_game_type_idx` -- finding LIVESTREAM items for a game (pin-to-top query, orphan cleanup)
- `game_media_heartbeat_idx` -- partial index on `last_heartbeat_at` filtered to `media_type = 'LIVESTREAM'` for the orphan livestream cleanup job. Only LIVESTREAM items need heartbeat lookups, so a partial index avoids bloat from the much larger set of non-livestream items.
- `game_media_url_game_uniq` -- unique constraint preventing duplicate URLs within a game. The service layer catches `DataIntegrityViolationException` and returns `DuplicateMediaError`.
- `game_media_live_per_game_uniq` -- partial unique index enforcing at most one active livestream (`media_type = 'LIVESTREAM'`) per game at the database level. Concurrent `startLivestream` calls for the same game will fail with `DataIntegrityViolationException`.
- `CHECK (length(url) <= 2048)` -- prevents excessively long URLs from being stored. Also validated in the service layer before reaching the database.
- `resource_id` uses `ON DELETE CASCADE` (not `SET NULL`) to ensure that if a `ResourceMetadata` is deleted, the associated `GameMedia` is also removed. However, the proper deletion path is always through `deleteGameMedia`, which handles S3 cleanup. Direct deletion of resources linked to `GameMedia` is rejected by `ResourceServiceImpl.deleteResource()`.

## 5. Repository Layer

Package: `com.wilton.playground.core.repository`

```java
public interface GameMediaRepository extends JpaRepository<GameMedia, Long>, JpaSpecificationExecutor<GameMedia> {

    Window<GameMedia> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameMedia> findByGame_IdAndType(
            Long gameId, MediaType type, ScrollPosition position, Limit limit, Sort sort);

    Optional<GameMedia> findByUrlAndGame_Id(String url, Long gameId);

    List<GameMedia> findByTypeAndCreatedDateBefore(MediaType type, Instant threshold);

    Optional<GameMedia> findByAddedBy_IdAndGame_IdAndType(String userId, Long gameId, MediaType type);

    Optional<GameMedia> findByResource_Id(Long resourceId);
}
```

**Notes:**

- All query methods use Spring Data JPA derived queries per project convention (no `@Query`)
- `JpaSpecificationExecutor` is needed for Cerbos PlanResources-based filtering (blocked user exclusion)
- `findByUrlAndGame_Id` supports duplicate URL detection
- `findByTypeAndCreatedDateBefore` supports the orphan cleanup job for max-duration enforcement (finding `LIVESTREAM` items older than 4 hours). Heartbeat-based cleanup uses a bulk `UPDATE` query instead of load-modify-save (see section 9).
- `findByGame_IdAndType` replaces `findByGame_IdAndStatus` -- used to find livestream items for a game

## 6. Service Layer

### `GameMediaService` interface

Package: `com.wilton.playground.core.service`

```java
public interface GameMediaService {

    // --- URL resolution ---
    UrlResolutionResult resolveUrl(String rawUrl, Long gameId, PlaygroundPrincipal principal);

    // --- Link media ---
    GameMedia addGameMediaLink(String url, Long gameId, PlaygroundPrincipal principal);

    // --- Upload media ---
    GameMedia createGameMediaForUpload(ResourceMetadata resource, Long gameId, PlaygroundPrincipal principal);

    // --- Delete ---
    void deleteGameMedia(Long id, PlaygroundPrincipal principal);

    // --- Livestream lifecycle ---
    GameMedia startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal);
    GameMedia endLivestream(Long id, PlaygroundPrincipal principal);
    GameMedia updateLivestream(UpdateLivestreamRequest request, PlaygroundPrincipal principal);
    GameMedia livestreamHeartbeat(Long id, PlaygroundPrincipal principal);

    // --- Batch operations ---
    void endLivestreamsByGame(Long gameId);

    // --- Read ---
    Window<GameMedia> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);
}
```

### `GameMediaServiceImpl`

Package: `com.wilton.playground.core.service.impl`

Key implementation details:

**URL resolution flow (`resolveUrl`):**
1. Look up the game by ID, return `GameNotFoundError` if not found
2. **Check game status**: verify `game.getGameStatus()` is `IN_PROGRESS` or `COMPLETE`. Return `GameNotInProgressError` otherwise.
3. **Authorize via Cerbos**: verify the caller has a `create` action on the game_media resource (must be a participant, editor, or owner). This prevents unauthorized users from using the resolution service to probe URLs.
4. Validate rate limits via in-memory rate limiter (see section 8)
5. Delegate to `UrlResolutionService.resolve(rawUrl)` which handles SSRF validation, redirect following, provider detection, and oEmbed/OpenGraph fetching
6. Check for duplicates via `gameMediaRepository.findByUrlAndGame_Id(resolvedUrl, gameId)`
7. Return `UrlResolutionResult` with detected type, source, metadata

**Link creation (`addGameMediaLink`):**
1. Look up the game by ID, return `GameNotFoundError` if not found
2. **Check game status**: verify `game.getGameStatus()` is `IN_PROGRESS` or `COMPLETE`. Return `GameNotInProgressError` otherwise.
3. **Authorize via Cerbos**: `create` action check on game_media resource
4. **Lightweight re-validation** (not full re-resolution): validate URL scheme is `https`, perform SSRF check on the already-resolved URL (no redirect following, no oEmbed/OpenGraph re-fetch)
5. Re-check rate limits
6. Re-check duplicates (catch `DataIntegrityViolationException` from the unique index as a fallback)
7. Create and save `GameMedia` entity

**Upload media creation (`createGameMediaForUpload`):**
1. Called from the `confirmUpload` flow when the upload context is `gameMedia`
2. Must execute within the same `@Transactional` boundary as the resource confirmation to ensure atomicity
3. Determine `MediaType` from MIME type (image/* -> IMAGE, video/* -> VIDEO)
4. Create `GameMedia` with `source = UPLOAD`, `type = IMAGE` or `VIDEO`, `resource` FK pointing to the confirmed `ResourceMetadata`
5. The `url` field is set to the resource key (presigned URL is generated lazily at query time by the `@SchemaMapping` resolver)
6. The `thumbnailUrl` is auto-generated for uploads so the gallery can show thumbnails without any additional resolution

**Delete (`deleteGameMedia`):**
1. Look up `GameMedia` by ID
2. Authorize via Cerbos (game_media_creator, game_owner, or game_editor can delete)
3. If `source == UPLOAD` and `resource != null`, also delete the underlying `ResourceMetadata` and S3 object via `ResourceService.deleteResource()`
4. Delete the `GameMedia` record

**`ResourceServiceImpl.deleteResource()` guard:**
When `deleteResource()` is called directly (not through `deleteGameMedia`), check if the resource is linked to a `GameMedia` record. If so, reject the deletion and throw an exception directing the caller to use `deleteGameMedia` instead. This prevents orphaned `GameMedia` records or bypassing the proper cleanup flow.

**Livestream lifecycle:**
- `startLivestream`: creates a `GameMedia` with `type = LIVESTREAM`, `lastHeartbeatAt = Instant.now()`. **Check game status** is `IN_PROGRESS`. The partial unique index `game_media_live_per_game_uniq` enforces one LIVESTREAM per game -- catch `DataIntegrityViolationException` and return an appropriate error.
- `endLivestream`: transitions `type -> VIDEO`, clears `lastHeartbeatAt`. If the item is already `VIDEO` (e.g., due to a race between manual end and heartbeat timeout), return the entity as-is without error.
- `livestreamHeartbeat`: uses an atomic `UPDATE game_media SET last_heartbeat_at = ? WHERE id = ? AND media_type = 'LIVESTREAM'` to avoid TOCTOU races. If the update affects 0 rows, the livestream has already ended.
- `endLivestreamsByGame`: finds all LIVESTREAM items for the game and transitions them (called on game completion). Uses a bulk `UPDATE` query.

**Cerbos integration for reads (`getGameMedia`):**
Uses the same `PlanResources` + `JpaQueryPlanAdapter` pattern as the existing `ResourceServiceImpl.getGameMedia()` and `LivestreamServiceImpl.getLivestreamsForGame()` to filter out media added by blocked users.

## 7. URL Resolution Service

### `UrlResolutionService` interface

Package: `com.wilton.playground.core.service`

```java
public interface UrlResolutionService {
    UrlResolutionResult resolve(String rawUrl);
}
```

### `UrlResolutionResult`

```java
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

### `UrlResolutionServiceImpl`

Package: `com.wilton.playground.core.service.impl`

**Step-by-step flow:**

1. **URL length validation**: Reject URLs longer than 2048 characters.

2. **Scheme validation**: Only `https://` allowed. Reject all other schemes. Return `UrlResolutionError` with `errorCode = INVALID_SCHEME`.

3. **URL normalization**: Normalize the URL before processing:
   - For known providers, extract canonical IDs (e.g., YouTube video ID -> `https://www.youtube.com/watch?v={id}`, various `youtu.be/{id}` short links -> canonical form)
   - Remove URL fragments (`#...`)
   - Sort query parameters alphabetically
   - Strip tracking parameters (`utm_*`, `feature`, `ref`, `si`, `fbclid`, `gclid`)
   - Normalize `www` prefixes (e.g., `https://youtube.com` -> `https://www.youtube.com`)

4. **DNS resolution + private IP blocking + IP pinning**: Before connecting, resolve the hostname via `InetAddress.getByName()`. Reject if the resolved IP falls in any private/reserved range:
   - `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16` (RFC 1918)
   - `169.254.0.0/16` (link-local)
   - `127.0.0.0/8` (loopback)
   - IPv6 equivalents (`::1`, `fc00::/7`, `fe80::/10`)

   Return `UrlResolutionError` with `errorCode = SSRF_BLOCKED` if blocked.

   **IP pinning**: After DNS resolution, connect to the resolved IP directly with the `Host` header set to the original hostname. This prevents DNS rebinding attacks where a hostname resolves to a safe IP on the first lookup but resolves to a private IP on subsequent lookups (e.g., during redirect following or when the HTTP client re-resolves). Use a custom `ClientHttpRequestFactory` that pins the connection to the initially resolved IP.

5. **Redirect following**: Follow up to 3 redirects. On each redirect, re-resolve the destination hostname and re-check against private IP ranges (with IP pinning on each hop). Use a `RestClient` with:
   - 5 second total timeout
   - Redirect following disabled (manual redirect handling for IP validation at each hop)
   - No cookie jar

   Return `UrlResolutionError` with `errorCode = TIMEOUT` on timeout, `errorCode = UNREACHABLE` if the host is unreachable or DNS fails.

6. **Provider detection**: Match the final URL's domain against a registry of known providers:
   - `youtube.com`, `youtu.be`, `www.youtube.com` -> `YOUTUBE`
   - `twitch.tv`, `www.twitch.tv` -> `TWITCH`
   - `hudl.com`, `www.hudl.com` -> `HUDL`
   - `vimeo.com`, `www.vimeo.com`, `player.vimeo.com` -> `VIMEO`
   - `tiktok.com`, `www.tiktok.com` -> `TIKTOK`
   - `instagram.com`, `www.instagram.com` -> `INSTAGRAM`
   - Everything else -> `CUSTOM_URL`

7. **oEmbed fetch** (for supported providers): Query the provider's oEmbed endpoint. Use Spring `@Cacheable` with a short TTL (e.g., 5 minutes) to avoid redundant calls for the same URL during the resolve-then-confirm flow.
   - YouTube: `https://www.youtube.com/oembed?url={url}&format=json`
   - Vimeo: `https://vimeo.com/api/oembed.json?url={url}`
   - TikTok: `https://www.tiktok.com/oembed?url={url}`
   - Instagram: `https://graph.facebook.com/v18.0/instagram_oembed?url={url}&access_token={token}` (requires Facebook App Token, see section 7.1)
   - Extract: `title`, `thumbnail_url`, embed URL from `html` field (regex extract `src="..."` from the iframe tag), `width`, `height`
   - Do NOT store raw `html` field
   - **Fallback on oEmbed failure**: If the oEmbed request fails for a known provider (timeout, 4xx, 5xx, parse error), fall back to OpenGraph extraction. If both fail, allow the link with the detected type but null metadata fields. Log the failure at WARN level.

8. **OpenGraph fallback** (for `CUSTOM_URL`, providers without oEmbed like Hudl, and oEmbed failures): Fetch the HTML `<head>` only (stop after `</head>` or 100KB). Extract:
   - `og:title` -> `title`
   - `og:description` -> `description`
   - `og:image` -> `thumbnailUrl`

9. **Type detection**:
   - YouTube: check if the URL matches a live format (`/live/`, `/watch?v=` with `?feature=livestream` etc.) -- default to `VIDEO` since live detection requires an API call. The `startLivestream` mutation is the primary flow for live content.
   - Twitch: similar logic, default to `VIDEO`
   - Vimeo, TikTok, Instagram: `VIDEO`
   - Hudl: `VIDEO`
   - Custom URL: `LINK`

### 7.1 Instagram Token Configuration

The Instagram oEmbed endpoint requires a Facebook App Token. Configure via:

```yaml
playground:
  media:
    instagram:
      app-token: ${INSTAGRAM_APP_TOKEN:}
```

**When not configured** (empty or absent): the service falls back to OpenGraph extraction for Instagram URLs and logs a warning at startup:

```
WARN  UrlResolutionServiceImpl - Instagram App Token not configured. Instagram oEmbed will fall back to OpenGraph extraction. Set playground.media.instagram.app-token to enable rich embeds.
```

**How to obtain the token**: Create a Facebook App at `developers.facebook.com`, add the oEmbed product, and generate an App Token. The token does not expire and does not require user authentication.

### Implementation approach

Use a `RestClient` (Spring Boot 4.x) configured with:
- `connectTimeout(Duration.ofSeconds(2))`
- `readTimeout(Duration.ofSeconds(3))`
- Custom `ClientHttpRequestFactory` that pins connections to resolved IPs (SSRF + DNS rebinding prevention)

The private IP validation uses `InetAddress.getByName()` before the HTTP request, checking `InetAddress.isSiteLocalAddress()`, `isLoopbackAddress()`, `isLinkLocalAddress()`, and manual CIDR checks for ranges not covered by the JDK methods.

## 8. Rate Limiting

### `LinkSubmissionRateLimiter`

Package: `com.wilton.playground.core.service`

**Approach**: Database-backed counting using the `game_media` table itself for `addGameMediaLink`. No separate rate limit store needed.

```java
public interface LinkSubmissionRateLimiter {
    void checkRateLimit(String userId, Long gameId);
}
```

Implementation queries:
- Per-game per-user per-hour: `COUNT(*) FROM game_media WHERE user_id = ? AND game_id = ? AND media_source != 'UPLOAD' AND created_date > (now - 1 hour)` -- must be <= 10
- Per-user per-day: `COUNT(*) FROM game_media WHERE user_id = ? AND media_source != 'UPLOAD' AND created_date > (now - 24 hours)` -- must be <= 30

These queries use `@Query` annotations since they involve aggregation with time-based conditions that cannot be expressed as derived queries.

Throws a `RateLimitExceededException` (with `retryAfterSeconds`) if either limit is exceeded.

### `ResolveUrlRateLimiter`

**Approach**: In-memory rate limiter using Bucket4j for `resolveUrl` calls. This prevents abuse of the URL resolution service (which performs external HTTP requests) without the user ever confirming the link.

```java
public interface ResolveUrlRateLimiter {
    void checkRateLimit(String userId);
}
```

Configuration:
- Per-user: 20 requests per minute, 100 per hour
- Uses `ConcurrentHashMap<String, Bucket>` keyed by user ID
- Buckets are evicted after 1 hour of inactivity to prevent memory leaks

The `resolveUrl` query checks this rate limiter before performing any external HTTP requests. Returns `RateLimitedError` with `retryAfterSeconds` if exceeded.

## 9. Quartz Jobs

### `OrphanLivestreamCleanupJob`

Package: `com.wilton.playground.core.job`

Replaces the need for a separate heartbeat-timeout mechanism. Runs every 60 seconds.

```java
public class OrphanLivestreamCleanupJob implements Job {
    @Override
    public void execute(JobExecutionContext context) {
        // 1. Heartbeat timeout: bulk UPDATE to transition stale LIVESTREAM items
        //    Uses atomic UPDATE ... WHERE to avoid load-modify-save races
        Instant heartbeatThreshold = Instant.now().minus(Duration.ofMinutes(3));
        int transitionedByHeartbeat = gameMediaRepository.transitionStaleLivestreams(
            heartbeatThreshold);

        // 2. Max duration: find LIVESTREAM items older than 4 hours
        Instant maxDurationThreshold = Instant.now().minus(Duration.ofHours(4));
        int transitionedByAge = gameMediaRepository.transitionOldLivestreams(
            maxDurationThreshold);

        if (transitionedByHeartbeat + transitionedByAge > 0) {
            log.info("Transitioned {} orphan livestreams (heartbeat: {}, max-duration: {})",
                transitionedByHeartbeat + transitionedByAge,
                transitionedByHeartbeat, transitionedByAge);
        }
    }
}
```

The repository methods use bulk `UPDATE` queries:

```java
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
```

These bulk `UPDATE` queries use `@Query` because they involve updates with conditions that cannot be expressed as derived queries. The `WHERE media_type = 'LIVESTREAM'` condition ensures atomic state transitions without load-modify-save TOCTOU races. Note: there is no `status` column -- transitioning `type` from `LIVESTREAM` to `VIDEO` is the only change needed.

### Quartz Configuration additions

In `QuartzConfiguration.java`:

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

## 10. GraphQL Controller

### `GameMediaController`

Package: `com.wilton.playground.core.controller`

Replaces `LivestreamController`. Also takes over the `Game.media` schema mapping from `ResourceController`.

```java
@RestController
public class GameMediaController {
    private final GameMediaService gameMediaService;
    private final ConversionService conversionService;

    // --- Game.media connection (replaces ResourceController.gameMedia) ---
    // Sorts by id DESCENDING for top-down pagination (newest first)
    @SchemaMapping(typeName = "Game", field = "media")
    public Window<GameMediaGraphQLDto> gameMedia(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        // Uses Sort.by("id").descending() for top-down pagination
    }

    // --- Batch mappings for each concrete type ---
    // Since all four concrete types share the same DTO (GameMediaGraphQLDto),
    // batch mappings must be registered for each concrete type name.

    @BatchMapping(typeName = "ImageMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> imageMediaAddedBy(List<GameMediaGraphQLDto> mediaItems) { ... }

    @BatchMapping(typeName = "VideoMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> videoMediaAddedBy(List<GameMediaGraphQLDto> mediaItems) { ... }

    @BatchMapping(typeName = "LivestreamMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> livestreamMediaAddedBy(List<GameMediaGraphQLDto> mediaItems) { ... }

    @BatchMapping(typeName = "LinkMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> linkMediaAddedBy(List<GameMediaGraphQLDto> mediaItems) { ... }

    // --- Field resolvers for each concrete type ---
    // url and thumbnailUrl resolvers must be registered per concrete type since
    // UPLOAD source items need presigned URL generation.

    @SchemaMapping(typeName = "ImageMedia", field = "url")
    public String imageMediaUrl(GameMediaGraphQLDto media) { ... }

    @SchemaMapping(typeName = "VideoMedia", field = "url")
    public String videoMediaUrl(GameMediaGraphQLDto media) { ... }

    @SchemaMapping(typeName = "LivestreamMedia", field = "url")
    public String livestreamMediaUrl(GameMediaGraphQLDto media) { ... }

    @SchemaMapping(typeName = "LinkMedia", field = "url")
    public String linkMediaUrl(GameMediaGraphQLDto media) { ... }

    // thumbnailUrl resolvers follow the same pattern per concrete type

    // --- Query ---

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Object resolveUrl(@Argument ResolveUrlInputGraphQLDto input, ...) { ... }

    // --- Mutations ---

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameMediaLink(@Argument AddGameMediaLinkInputGraphQLDto input, ...) { ... }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteGameMedia(@Argument DeleteGameMediaInputGraphQLDto input, ...) { ... }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object startLivestream(@Argument StartLivestreamInputGraphQLDto input, ...) { ... }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endLivestream(@Argument EndLivestreamInputGraphQLDto input, ...) { ... }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLivestream(@Argument UpdateLivestreamInputGraphQLDto input, ...) { ... }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object livestreamHeartbeat(@Argument LivestreamHeartbeatInputGraphQLDto input, ...) { ... }
}
```

**Field resolver registration for interface types:**
Because Spring GraphQL resolves `@SchemaMapping` and `@BatchMapping` by `typeName`, and the concrete types (`ImageMedia`, `VideoMedia`, etc.) are what the GraphQL runtime dispatches to, resolvers must be registered per concrete type -- not on the `GameMedia` interface. Each concrete type gets its own `addedBy`, `url`, and `thumbnailUrl` resolver methods. These delegate to shared private methods to avoid duplication.

**`url` field resolver:**
For `UPLOAD` source items, the stored `url` is the S3 resource key. The resolver generates a presigned download URL on-the-fly via `ResourceService.generateDownloadUrl()`. For external sources, it returns the stored URL directly.

**`thumbnailUrl` field resolver:**
For `UPLOAD` source items, generates a presigned URL for the auto-generated thumbnail. For external sources, returns the stored `thumbnailUrl` directly.

**`resolveUrl` is a `@QueryMapping`:**
URL resolution is a read-only operation -- it resolves a URL and returns metadata without creating any server-side state. This makes it a Query per GraphQL semantics, even though it involves external HTTP requests. The `addGameMediaLink` mutation is what actually creates the `GameMedia` record.

### Type resolution in `GraphQLConfig`

The `RuntimeWiringConfigurer` must register a `TypeResolver` for the `GameMedia` interface:

```java
builder.type("GameMedia", typeWiring -> typeWiring.typeResolver(env -> {
    GameMediaGraphQLDto dto = env.getObject();
    return switch (dto.type()) {
        case IMAGE -> env.getSchema().getObjectType("ImageMedia");
        case VIDEO -> env.getSchema().getObjectType("VideoMedia");
        case LIVESTREAM -> env.getSchema().getObjectType("LivestreamMedia");
        case LINK -> env.getSchema().getObjectType("LinkMedia");
    };
}));
```

This maps the internal `MediaType` enum to the concrete GraphQL type. The `GameMediaGraphQLDto` carries a `type` field (the `MediaType` enum) that is used solely for type resolution -- it is not exposed as a GraphQL field on the concrete types.

### Changes to `ResourceController`

- Remove the `gameMedia()` schema mapping method (moved to `GameMediaController`)
- The `confirmUpload` mutation is updated: when the upload context is `gameMedia`, after confirming the resource, also create a `GameMedia` entity and return `ConfirmGameMediaUploadResponse` instead of `ConfirmUploadResponse`. Both operations must be in the same `@Transactional` boundary.

### Changes to `ResourceServiceImpl`

- `deleteResource()`: Add a guard that rejects deletion of resources linked to a `GameMedia` record. Query `gameMediaRepository.findByResource_Id(resourceId)` and if present, throw an exception directing the caller to use `deleteGameMedia` instead.

## 11. Converter Pattern

### New DTOs

All in `com.wilton.playground.core.controller.dto`:

| DTO | Purpose |
|-----|---------|
| `GameMediaGraphQLDto` | Main output DTO. Record with fields: `id`, `gameId`, `userId`, `type` (MediaType, for __resolveType only), `source`, `url`, `embedUrl`, `embedWidth`, `embedHeight`, `thumbnailUrl`, `title`, `description`, `createdAt`, `updatedAt`. The `type` field is NOT exposed as a GraphQL field -- it drives `__resolveType` only. |
| `ResolveUrlInputGraphQLDto` | Input for `resolveUrl` query |
| `ResolveUrlResponseGraphQLDto` | URL resolution preview data (includes `type: MediaType` for preview) |
| `AddGameMediaLinkInputGraphQLDto` | Input for `addGameMediaLink` |
| `AddGameMediaLinkResponseGraphQLDto` | Wraps `GameMediaGraphQLDto` |
| `DeleteGameMediaInputGraphQLDto` | Input for `deleteGameMedia` |
| `DeleteGameMediaResponseGraphQLDto` | Returns deleted ID |
| `StartLivestreamInputGraphQLDto` | Input (replaces existing) -- adds `embedUrl` field, uses `LivestreamSource` enum |
| `StartLivestreamResponseGraphQLDto` | Wraps `GameMediaGraphQLDto` (replaces existing) |
| `EndLivestreamInputGraphQLDto` | Input (reused) |
| `EndLivestreamResponseGraphQLDto` | Wraps `GameMediaGraphQLDto` (replaces existing) |
| `UpdateLivestreamInputGraphQLDto` | Input (reused) |
| `UpdateLivestreamResponseGraphQLDto` | Wraps `GameMediaGraphQLDto` (replaces existing) |
| `LivestreamHeartbeatInputGraphQLDto` | New input for heartbeat |
| `LivestreamHeartbeatResponseGraphQLDto` | Wraps `GameMediaGraphQLDto` |
| `ConfirmGameMediaUploadResponseGraphQLDto` | For confirmUpload when context is gameMedia |

**Note:** `GameMediaGraphQLDto` no longer has a `resourceId` field -- the `Resource` is an internal concern not exposed in the GraphQL schema. The `type` field (`MediaType` enum) is present on the DTO for `__resolveType` dispatch but is not mapped to any GraphQL field on the concrete types.

### New service DTOs

All in `com.wilton.playground.core.service.dto`:

| DTO | Purpose |
|-----|---------|
| `UrlResolutionResult` | Record returned by `UrlResolutionService` |
| `StartLivestreamRequest` | Updated to include `embedUrl`, uses `MediaSource` instead of `LivestreamProvider` |
| `UpdateLivestreamRequest` | Reused (same fields) |

### New converters

All in `com.wilton.playground.core.controller.converter`:

| Converter | Source -> Target |
|-----------|-----------------|
| `GameMediaToGameMediaGraphQLDto` | `GameMedia -> GameMediaGraphQLDto` |
| `StartLivestreamInputGraphQLDtoToStartLivestreamRequest` | Updated from existing |
| `UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest` | Reused from existing |
| `ResolveUrlInputGraphQLDtoToResolveUrlRequest` | New if needed |

### Removed converters

| Converter | Reason |
|-----------|--------|
| `LivestreamToLivestreamGraphQLDto` | Replaced by `GameMediaToGameMediaGraphQLDto` |
| `EndLivestreamInputGraphQLDtoToEndLivestreamRequest` | Simplified -- only has an `id` field |

### Error DTOs

In `com.wilton.playground.common.controller.dto.error`:

| DTO | Purpose |
|-----|---------|
| `DuplicateMediaError` | `message` + `existingGameMediaId` |
| `UrlResolutionError` | `message` + `errorCode` (enum: `INVALID_SCHEME`, `SSRF_BLOCKED`, `TIMEOUT`, `UNREACHABLE`, `UNSUPPORTED_FORMAT`) |
| `RateLimitedError` | `message` + `retryAfterSeconds` |
| `GameMediaNotFoundError` | `message` only (replaces `LivestreamNotFoundError`) |
| `GameNotInProgressError` | `message` only |

## 12. Cerbos Authorization

### New policy: `game_media.yaml`

Replaces `livestream.yaml`. Uses the same `game_roles` and `common_roles` derived role sets.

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
    # Anyone can read (respects game visibility, filtered by blocked users)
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

    # Participants and editors can add media (upload, link)
    - actions:
        - create
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_editor
        - game_participant

    # Start livestream -- participants only (not editors who aren't participants)
    # Game must be IN_PROGRESS, enforced in service layer
    - actions:
        - start_livestream
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_participant

    # Creator can update their own media (e.g., update livestream title)
    - actions:
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_media_creator

    # Creator can delete their own media
    - actions:
        - delete
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_media_creator

    # Game organizers can delete any media
    - actions:
        - delete
        - end_livestream
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_editor

    # Creator or organizers can end a livestream
    - actions:
        - end_livestream
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_media_creator

    # Heartbeat -- only the creator can heartbeat their own livestream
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

**Note on `start_livestream` permissions:** The `game_editor` role is intentionally excluded from `start_livestream`. Editors who are not game participants should not be able to start streams. The `game_owner` role is included because the game owner is always a participant.

### Updated derived role: `derived_roles_common.yaml`

Replace `livestream_creator`:

```yaml
- name: game_media_creator
  parentRoles: ["user"]
  condition:
    match:
      expr: request.resource.attr.game_media_creator_id == request.principal.id
```

### Policy removed

- `livestream.yaml`

### Resource attribute enrichers

The service layer provides these attributes to Cerbos:

| Attribute | Source |
|-----------|--------|
| `game_media_creator_id` | `gameMedia.getCreatedBy()` |
| `game_owner_id` | from `GameOwnershipResolver` |
| `game_editor_ids` | from `GameOwnershipResolver` |
| `game_participant_ids` | from `GameParticipantUserIdResolver` |

## 13. Spring Events

### Game completion triggers livestream cleanup

The existing `GameNotificationListener.onGameEnd()` method changes from calling `livestreamService.endLivestreamsByGame()` to `gameMediaService.endLivestreamsByGame()`:

```java
@ApplicationModuleListener
public void onGameEnd(GameEndedEvent event) {
    log.info("Game finished: {}", event.gameId());
    gameMediaService.endLivestreamsByGame(event.gameId());
}
```

This transitions all `LIVESTREAM` `GameMedia` items for the game to `type = VIDEO` (clearing `lastHeartbeatAt`).

The `livestreamHeartbeat` service uses an atomic `UPDATE ... WHERE id = ? AND media_type = 'LIVESTREAM'`, so if the game completion event fires concurrently with a heartbeat, the heartbeat will silently no-op (0 rows affected) and the transition will already be done.

### No new events needed for v1

The subscription events (`GameMediaAddedEvent`, `GameMediaRemovedEvent`, `GameMediaTypeChangedEvent`) are deferred to a future iteration, as noted in the GraphQL schema (commented out). When implemented, they would follow the same `GameEventPublisher.publishAfterCommit()` pattern used by existing game events.

## 14. Changes to `confirmUpload` flow

When a game media upload is confirmed, the `confirmUpload` mutation needs to return a `ConfirmGameMediaUploadResponse` instead of a `ConfirmUploadResponse`. The flow:

1. Client calls `requestUpload` with `context: { gameMedia: { gameId: 123 } }` -- unchanged
2. Client uploads to S3 -- unchanged
3. Client calls `confirmUpload(resourceId: ...)` -- unchanged input
4. Backend confirms the resource (existing logic)
5. **New**: Backend detects the owner type is `GAME`, creates a `GameMedia` entity wrapping the confirmed `ResourceMetadata`. **Both the resource confirmation and `GameMedia` creation must be in the same `@Transactional` boundary** to ensure atomicity.
6. **New**: Returns `ConfirmGameMediaUploadResponse { gameMedia }` instead of `ConfirmUploadResponse { resource }`

The `ConfirmUploadResult` union in `resource.graphqls` is updated to include `ConfirmGameMediaUploadResponse`:

```graphql
union ConfirmUploadResult = ConfirmUploadResponse | ConfirmGameMediaUploadResponse | ResourceNotFoundError
```

## 15. What Gets Removed

### Java files to delete

| File | Replacement |
|------|-------------|
| `core/domain/Livestream.java` | `core/domain/GameMedia.java` |
| `core/repository/LivestreamRepository.java` | `core/repository/GameMediaRepository.java` |
| `core/service/LivestreamService.java` | Merged into `GameMediaService` |
| `core/service/impl/LivestreamServiceImpl.java` | Merged into `GameMediaServiceImpl` |
| `core/controller/LivestreamController.java` | Merged into `GameMediaController` |
| `core/controller/dto/LivestreamGraphQLDto.java` | `GameMediaGraphQLDto` |
| `core/controller/dto/StartLivestreamInputGraphQLDto.java` | New version in GameMedia DTOs |
| `core/controller/dto/StartLivestreamResponseGraphQLDto.java` | New version |
| `core/controller/dto/EndLivestreamInputGraphQLDto.java` | New version |
| `core/controller/dto/EndLivestreamResponseGraphQLDto.java` | New version |
| `core/controller/dto/UpdateLivestreamInputGraphQLDto.java` | Reused with new name |
| `core/controller/dto/UpdateLivestreamResponseGraphQLDto.java` | New version |
| `core/controller/converter/LivestreamToLivestreamGraphQLDto.java` | `GameMediaToGameMediaGraphQLDto` |
| `core/controller/converter/StartLivestreamInputGraphQLDtoToStartLivestreamRequest.java` | Updated |
| `core/controller/converter/EndLivestreamInputGraphQLDtoToEndLivestreamRequest.java` | Simplified |
| `core/controller/converter/UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest.java` | Updated |
| `core/service/dto/StartLivestreamRequest.java` | Updated |
| `core/service/dto/EndLivestreamRequest.java` | Simplified |
| `core/service/dto/UpdateLivestreamRequest.java` | Reused |
| `core/service/dto/LivestreamSaveRequest.java` | Removed |
| `common/core/LivestreamProvider.java` | Replaced by `MediaSource` |
| `common/core/LivestreamStatus.java` | Replaced by `MediaStatus` -- no, `MediaStatus` is also removed. Just delete. |
| `common/controller/dto/error/LivestreamNotFoundError.java` | Replaced by `GameMediaNotFoundError` |

### GraphQL files

| File | Action |
|------|--------|
| `livestream.graphqls` | Delete entirely |
| `game.graphqls` | Remove `Game.livestreams` field, change `Game.media` return type |
| `errors.graphqls` | Remove `LivestreamNotFoundError`, add `GameMediaNotFoundError`, `DuplicateMediaError`, `UrlResolutionError`, `RateLimitedError`, `GameNotInProgressError` |
| `schema.graphqls` | Add `resolveUrl` to Query type, update Mutation list, remove old livestream mutations |

### Cerbos policies

| File | Action |
|------|--------|
| `livestream.yaml` | Delete, replaced by `game_media.yaml` |
| `derived_roles_common.yaml` | Replace `livestream_creator` with `game_media_creator` |

### Database migration

| Object | Action |
|--------|--------|
| `livestream_seq` | Remove from V1, replaced by `game_media_seq` |
| `livestream` table | Remove from V1, replaced by `game_media` |

### Changes to `Game.java`

- Remove: `Set<Livestream> livestreams` field and getter/setter
- Add: `Set<GameMedia> gameMediaItems` field for cascade delete

### Changes to `ResourceController.java`

- Remove: `gameMedia()` schema mapping method (moved to `GameMediaController`)
- Update: `confirmUpload()` to detect game media context and return `ConfirmGameMediaUploadResponse`

### Changes to `ResourceServiceImpl.java`

- Add: guard in `deleteResource()` to reject deletion of resources linked to `GameMedia`

### Changes to `GameNotificationListener.java`

- Remove: `LivestreamService` dependency
- Add: `GameMediaService` dependency
- Update: `onGameEnd()` to call `gameMediaService.endLivestreamsByGame()`

### Changes to `GraphQLConfig.java`

- Remove: `LivestreamGraphQLDto` type mapping
- Add: `GameMediaGraphQLDto` type mapping for all four concrete types (`ImageMedia`, `VideoMedia`, `LivestreamMedia`, `LinkMedia`)
- Add: `TypeResolver` for the `GameMedia` interface (maps `MediaType` enum to concrete type name)
- Add: New error type mappings (`DuplicateMediaError`, `UrlResolutionError`, `RateLimitedError`, `GameMediaNotFoundError`, `GameNotInProgressError`)

## 16. Testing Strategy

### Unit tests

**`GameMediaServiceImplTest`:**
- URL resolution flow: mock `UrlResolutionService`, verify duplicate check, rate limit check, **authorization check**, **game status check**
- Link creation: verify entity creation with correct fields, verify **lightweight re-validation** (no full re-resolution)
- Upload creation: verify `GameMedia` wraps `ResourceMetadata` correctly, verify **transactional boundary**
- Delete: verify cascade to `ResourceService` for uploads, no cascade for external
- Livestream lifecycle: start/end/heartbeat state transitions
- `endLivestream` handles already-`VIDEO` gracefully (returns entity as-is)
- `livestreamHeartbeat` uses atomic update, handles 0-row-affected case
- Concurrent `startLivestream` catches `DataIntegrityViolationException`
- `endLivestreamsByGame`: batch transition
- Game status validation: verify `GameNotInProgressError` for invalid statuses
- Use `MockitoAnnotations.openMocks(this)` + constructor injection per project convention

**`UrlResolutionServiceImplTest`:**
- SSRF prevention: private IPs rejected, scheme validation, **DNS rebinding with IP pinning**
- URL normalization: canonical IDs, fragment removal, query param sorting, tracking param stripping
- Redirect following: max 3 redirects, IP check on each hop
- Provider detection: domain -> source mapping for all providers
- oEmbed parsing: extract embedUrl, title, thumbnail from response
- **oEmbed fallback**: if oEmbed fails, fall back to OpenGraph
- OpenGraph parsing: extract og:title, og:description, og:image from HTML
- Timeout handling: 5 second limit
- URL length validation: reject URLs > 2048 characters
- Granular error codes: verify correct `UrlResolutionErrorCode` for each failure mode

**`LinkSubmissionRateLimiterTest`:**
- Per-game per-user hourly limit (10)
- Per-user daily limit (30)
- Throws `RateLimitExceededException` with correct `retryAfterSeconds`

**`ResolveUrlRateLimiterTest`:**
- Per-user per-minute limit (20)
- Per-user per-hour limit (100)
- Bucket eviction after inactivity

**`OrphanLivestreamCleanupJobTest`:**
- Heartbeat timeout: bulk UPDATE transitions stale LIVESTREAM items
- Max duration: LIVESTREAM items > 4 hours are transitioned
- Already-VIDEO items are not affected

### GraphQL controller tests

**`GameMediaControllerGraphQlTest`** (extends `AbstractGraphQlTest`):
- `resolveUrl` **query**: success, duplicate, rate limited, SSRF error, game not in progress
- `addGameMediaLink` mutation: success, duplicate, rate limited, game not in progress
- `deleteGameMedia` mutation: success (own media), success (organizer), not found
- `startLivestream` mutation: success, game not found, game not in progress, concurrent start error
- `endLivestream` mutation: success, already ended (returns as-is), not found
- `updateLivestream` mutation: success, not found
- `livestreamHeartbeat` mutation: success, not found
- `Game.media` connection: returns `GameMediaConnection` with correct types via `__typename`, **sorted descending by id**
- `confirmUpload` with game media context: returns `ConfirmGameMediaUploadResponse`
- Type resolution: verify `__typename` is `ImageMedia` / `VideoMedia` / `LivestreamMedia` / `LinkMedia` based on `mediaType`

### Integration tests

**`GameMediaIntegrationTest`** (extends `AbstractIntegrationTest`):
- Full upload flow: `requestUpload` -> upload to S3 -> `confirmUpload` -> verify `GameMedia` created with correct `__typename`
- Full link flow: `resolveUrl` -> `addGameMediaLink` -> verify in `Game.media` with correct `__typename`
- Duplicate link detection: add same URL twice -> `DuplicateMediaError`
- Delete own media: verify removed from gallery
- Delete as organizer: verify allowed
- Livestream lifecycle: start -> heartbeat -> end -> verify `__typename` transitions from `LivestreamMedia` to `VideoMedia`
- Game.media connection returns both uploads and links with correct `__typename` values
- Blocked user filtering: media from blocked users is excluded
- Authorization: non-participants cannot add media, non-participants cannot resolve URLs
- Rate limiting: verify limits are enforced
- Game status check: verify operations fail on games that are not IN_PROGRESS or COMPLETE

### Repository tests

**`GameMediaRepositoryTest`** (extends `AbstractDataJpaTest`):
- `findByUrlAndGame_Id`: duplicate detection
- Unique index `game_media_url_game_uniq`: verify `DataIntegrityViolationException` on duplicate URL+game
- Partial unique index `game_media_live_per_game_uniq`: verify only one LIVESTREAM per game
- `findByGame_Id`: pagination, **verify descending order**
- `findByGame_IdAndType`: filtered pagination for LIVESTREAM items
- `findByTypeAndCreatedDateBefore`: orphan livestream detection
