# Design: File/Resource CRUD (0007)

## 1. Overview

Resources (files) follow a two-phase presigned-URL upload pattern for S3 (REMOTE) storage and a direct-save path for LOCAL storage. The `common.file` subpackage owns all resource metadata and storage orchestration. Other modules (core, notification, user) reference resources by owner type and owner entity ID.

### Upload Flow (REMOTE / S3)

```
Client                        Server                           S3
  |-- requestUpload() -------->|                                |
  |                            |-- generate S3 key              |
  |                            |-- save ResourceMetadata        |
  |                            |   (status=REQUESTED)           |
  |<-- presigned PUT URL + key |                                |
  |                            |                                |
  |-- PUT file bytes -------------------------------->|         |
  |<-------------------------------------- 200 OK ---|         |
  |                            |                                |
  |-- confirmUpload(key) ----->|                                |
  |                            |-- (optional) headObject ------>|
  |                            |<----- object exists -----------|
  |                            |-- status -> PERMANENT          |
  |<-- ResourceMetadata -------|                                |
```

### Upload Flow (LOCAL)

For LOCAL storage the client sends file bytes through a REST multipart endpoint (not GraphQL). The server writes the file to the configured local directory and saves metadata as PERMANENT immediately. This is intended only for local/dev environments.

### Cleanup

A `@Scheduled` job runs periodically and deletes ResourceMetadata rows (and their S3 objects) where `resource_status = REQUESTED` and `created_date` is older than a configurable threshold (default: 1 hour). The composite index `(resource_status, created_date)` supports this query efficiently — equality column first, range column second.

---

## 2. Module Placement

**Module:** `common.file` (subpackage of `common`)

This is intentionally in `common` because resources are a cross-cutting concern. Games, chat messages, and user profiles all attach files. Placing it in `common` avoids circular module dependencies. Other modules interact with `ResourceMetadataService` directly (it is in the same `common` module boundary, so no cross-module event publishing is needed for basic CRUD).

### Package Structure

```
com.wilton.playground.common.file
  /domain
    ResourceMetadata.java          (entity - exists, needs changes)
    ResourceOwnerType.java         (enum - exists)
    ResourceStatus.java            (enum - exists)
    ResourceStorageType.java       (enum - exists)
    ResourceKeyGenerator.java      (utility - exists, needs changes)
  /repository
    ResourceMetadataRepository.java (exists, needs changes)
  /service
    ResourceMetadataService.java   (interface - exists, needs methods)
    /dto
      CreateResourceRequest.java   (exists, needs changes)
      PresignedUrlResponse.java    (exists, fine as-is)
    /impl
      ResourceMetadataServiceImpl.java (exists, needs changes)
  /controller
    ResourceController.java        (NEW - GraphQL controller)
    /dto
      ResourceMetadataGraphQLDto.java        (NEW)
      RequestUploadInputGraphQLDto.java      (NEW)
      RequestUploadResponseGraphQLDto.java   (NEW)
      ConfirmUploadInputGraphQLDto.java      (NEW)
      ConfirmUploadResponseGraphQLDto.java   (NEW)
      DeleteResourceInputGraphQLDto.java     (NEW)
      DeleteResourceResponseGraphQLDto.java  (NEW)
      ResourceOwnerInputGraphQLDto.java      (NEW)
    /converter
      RequestUploadInputToCreateResourceRequest.java (NEW)
      ResourceMetadataToResourceMetadataGraphQLDto.java (NEW)
  /config
    S3Properties.java              (NEW - @ConfigurationProperties)
    S3Config.java                  (NEW - S3Presigner bean)
  /job
    StaleResourceCleanupJob.java   (NEW - @Scheduled)
```

---

## 3. Entity Changes

### ResourceMetadata

**Change `ownerEntityId` from `Long` to `String`.**

```java
// BEFORE
@Column(name = "owner_entity_id")
private Long ownerEntityId;

// AFTER
@Column(name = "owner_entity_id")
private String ownerEntityId;
```

Rationale: `PlaygroundUser.id` is `TEXT` (Keycloak sub claim). `Game.id` and `ChatMessage.id` are `BIGINT`. Storing everything as `String` with `Long.toString()` for numeric IDs provides a uniform polymorphic reference column. The `(owner_type, owner_entity_id)` index handles lookups.

**Fix missing field assignments in the service.** The current `generatePresignedUrl` implementation does not set `key`, `mimeType`, or `storageType` on the entity before saving. These must be set.

**Index note:** The existing index annotation `resource_state_idx` references column `resource_state`, but the entity column is named `resource_status`. This must be corrected to `resource_status` in the `@Index` annotation, or the column name in the entity must match. Verify and align.

### ResourceKeyGenerator

**Change `ownerId` parameter from `Long` to `String`.**

```java
// BEFORE
public static String generateKey(ResourceOwnerType ownerType, Long ownerId, String filename)

// AFTER
public static String generateKey(ResourceOwnerType ownerType, String ownerId, String filename)
```

Also handle `CHAT_MESSAGE` (currently returns empty string). Suggested pattern: `chat/{ownerId}/{uuid}_{filename}`.

Add a UUID component to all paths to prevent overwrites:

```java
public static String generateKey(ResourceOwnerType ownerType, String ownerId, String filename) {
    String uuid = UUID.randomUUID().toString();
    return switch (ownerType) {
        case USER -> "user/" + ownerId + "/" + uuid + "_" + filename;
        case GAME -> "game/" + ownerId + "/" + uuid + "_" + filename;
        case CHAT_MESSAGE -> "chat/" + ownerId + "/" + uuid + "_" + filename;
    };
}
```

### CreateResourceRequest

Change `ownerEntityId` from `Long` to `String`. Convert to a record for consistency with `PresignedUrlResponse`.

### ResourceMetadataRepository

Change query parameter type:

```java
List<ResourceMetadata> findByOwnerTypeAndOwnerEntityId(ResourceOwnerType ownerType, String ownerEntityId);
```

Add cleanup query:

```java
@Modifying
@Query("DELETE FROM ResourceMetadata r WHERE r.resourceStatus = :status AND r.createdDate < :threshold")
int deleteByResourceStatusAndCreatedDateBefore(
    @Param("status") ResourceStatus status,
    @Param("threshold") Instant threshold);
```

Add find by ID and status:

```java
Optional<ResourceMetadata> findByIdAndResourceStatus(Long id, ResourceStatus status);
```

---

## 4. Service Layer

### ResourceMetadataService Interface

```java
public interface ResourceMetadataService {
    /** Phase 1: Generate presigned PUT URL and save REQUESTED metadata. */
    PresignedUrlResponse requestUpload(CreateResourceRequest request, PlaygroundPrincipal principal);

    /** Phase 2: Confirm upload, transition REQUESTED -> PERMANENT. */
    ResourceMetadata confirmUpload(Long resourceId, PlaygroundPrincipal principal);

    /** Generate a presigned GET URL for downloading a resource. */
    String generateDownloadUrl(Long resourceId);

    /** Delete resource metadata and the S3 object. */
    void deleteResource(Long resourceId, PlaygroundPrincipal principal);

    /** Query resources by owner. */
    List<ResourceMetadata> getResourcesByOwner(ResourceOwnerType ownerType, String ownerEntityId);

    /** Cleanup stale REQUESTED resources. Called by scheduled job. */
    int cleanupStaleResources(Instant threshold);
}
```

### ResourceMetadataServiceImpl Changes

1. **requestUpload** (rename from `generatePresignedUrl`):
   - Use `ResourceKeyGenerator.generateKey()` to produce the S3 key (currently uses raw filename).
   - Set `key`, `mimeType`, `storageType` on the entity before saving.
   - Read bucket name and presign duration from `S3Properties`.
   - For `LOCAL` storage type: write file to local directory, set status to `PERMANENT` immediately, return a local file URI as the key. No presigned URL is generated; the response URL can be `null` or a local path.

2. **confirmUpload** (new):
   - Look up ResourceMetadata by ID with status `REQUESTED`.
   - Verify the calling user matches `resourceMetadata.getUser()`.
   - Optionally call `S3Client.headObject()` to verify the object exists in S3.
   - Transition status to `PERMANENT`.
   - Return the updated entity.
   - Throw `ResourceNotFoundException` if not found or already confirmed.

3. **generateDownloadUrl** (new):
   - Look up ResourceMetadata by ID with status `PERMANENT`.
   - If `REMOTE`: generate a presigned GET URL using `S3Presigner.presignGetObject()`.
   - If `LOCAL`: return the local file path or a server-relative URL.

4. **deleteResource** (new):
   - Look up ResourceMetadata by ID.
   - Verify the calling user is the uploader (or defer to Cerbos).
   - If `REMOTE`: delete from S3 via `S3Client.deleteObject()`.
   - If `LOCAL`: delete from filesystem.
   - Delete the metadata row.

5. **getResourcesByOwner** (new):
   - Delegate to `ResourceMetadataRepository.findByOwnerTypeAndOwnerEntityId()`.
   - Only return `PERMANENT` resources (add status filter to repository query or filter in service).

6. **cleanupStaleResources** (new):
   - For each stale `REQUESTED` resource, delete the S3 object if it exists, then delete the metadata row.
   - Alternatively, batch-delete metadata and accept orphaned S3 objects (cheaper; a separate S3 lifecycle policy can handle orphans).

### Dependencies

The service needs both `S3Presigner` (for presigned URLs) and `S3Client` (for headObject, deleteObject). Both should be configured as Spring beans in `S3Config`.

---

## 5. GraphQL Schema

Add a new file: `src/main/resources/graphql/resource.graphqls`

```graphql
# ============================================================================
# Resource / File Management
# ============================================================================

enum ResourceOwnerType {
  USER
  GAME
  CHAT_MESSAGE
}

enum ResourceStorageType {
  LOCAL
  REMOTE
}

enum ResourceStatus {
  REQUESTED
  PERMANENT
}

"""
Metadata about an uploaded resource (file, image, etc.)
"""
type ResourceMetadata implements Node {
  id: ID!
  ownerType: ResourceOwnerType!
  ownerEntityId: String!
  filename: String!
  key: String!
  size: Int!
  mimeType: String!
  storageType: ResourceStorageType!
  resourceStatus: ResourceStatus!
  createdDate: DateTime!
}

# ============================================================================
# Request Upload (Phase 1)
# ============================================================================

"""
Request a presigned upload URL for a file.
For REMOTE storage, returns a presigned PUT URL.
For LOCAL storage, returns null URL (use the REST multipart endpoint instead).
"""
input RequestUploadInput {
  ownerType: ResourceOwnerType!
  ownerEntityId: String!
  filename: String!
  mimeType: String!
  size: Int!
  storageType: ResourceStorageType! = REMOTE
}

type RequestUploadResponse {
  """
  Presigned PUT URL. Null for LOCAL storage.
  """
  url: String
  """
  The S3 key / file URI assigned to this resource.
  """
  key: String!
  """
  The resource metadata ID. Use this to confirm the upload.
  """
  resourceId: ID!
}

# ============================================================================
# Confirm Upload (Phase 2)
# ============================================================================

input ConfirmUploadInput {
  resourceId: ID!
}

type ConfirmUploadResponse {
  resource: ResourceMetadata!
}

# ============================================================================
# Delete Resource
# ============================================================================

input DeleteResourceInput {
  resourceId: ID!
}

type DeleteResourceResponse implements DeleteResponse {
  id: ID
}

# ============================================================================
# Download URL
# ============================================================================

input ResourceDownloadUrlInput {
  resourceId: ID!
}

type ResourceDownloadUrlResponse {
  url: String!
}

# ============================================================================
# Query Resources by Owner
# ============================================================================

input ResourcesByOwnerInput {
  ownerType: ResourceOwnerType!
  ownerEntityId: String!
}
```

Add to `schema.graphqls` Query and Mutation types:

```graphql
# In type Query:
  """
  Get resources attached to an owner entity.
  Returns only PERMANENT (confirmed) resources.
  """
  resourcesByOwner(input: ResourcesByOwnerInput!): [ResourceMetadata!]!
  """
  Generate a presigned download URL for a resource.
  """
  resourceDownloadUrl(input: ResourceDownloadUrlInput!): ResourceDownloadUrlResponse!

# In type Mutation:
  """
  Request a presigned upload URL. Phase 1 of the upload flow.
  """
  requestUpload(input: RequestUploadInput!): RequestUploadResponse!
  """
  Confirm that an upload is complete. Phase 2 of the upload flow.
  Transitions resource status from REQUESTED to PERMANENT.
  """
  confirmUpload(input: ConfirmUploadInput!): ConfirmUploadResponse!
  """
  Delete a resource and its backing file.
  """
  deleteResource(input: DeleteResourceInput!): DeleteResourceResponse!
```

---

## 6. GraphQL Controller

`ResourceController.java` follows the project convention: `@Controller` with `@MutationMapping` / `@QueryMapping` annotations, using `ConversionService` for DTO conversions.

```java
@Controller
public class ResourceController {
    private final ResourceMetadataService resourceMetadataService;
    private final ConversionService conversionService;

    @MutationMapping
    public RequestUploadResponseGraphQLDto requestUpload(
            @Argument RequestUploadInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) { ... }

    @MutationMapping
    public ConfirmUploadResponseGraphQLDto confirmUpload(
            @Argument ConfirmUploadInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) { ... }

    @MutationMapping
    public DeleteResourceResponseGraphQLDto deleteResource(
            @Argument DeleteResourceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) { ... }

    @QueryMapping
    public List<ResourceMetadataGraphQLDto> resourcesByOwner(
            @Argument ResourcesByOwnerInputGraphQLDto input) { ... }

    @QueryMapping
    public ResourceDownloadUrlResponseGraphQLDto resourceDownloadUrl(
            @Argument ResourceDownloadUrlInputGraphQLDto input) { ... }
}
```

---

## 7. Database Schema Changes

Add the resource_metadata table DDL to the existing `V1__initial_schema.sql` for now. A separate migration will be created when this ships to an environment with an existing database.

```sql
CREATE SEQUENCE resource_metadata_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE resource_metadata
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('resource_metadata_seq'),
    owner_type         TEXT        NOT NULL,
    owner_entity_id    TEXT        NOT NULL,
    user_id            TEXT        NOT NULL REFERENCES playground_user (id),
    filename           TEXT        NOT NULL,
    key                TEXT        NOT NULL,
    size               BIGINT      NOT NULL DEFAULT 0,
    mime_type          TEXT        NOT NULL,
    storage_type       TEXT        NOT NULL,
    resource_status    TEXT        NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    created_by         TEXT,
    last_modified_by   TEXT
);

CREATE INDEX resource_metadata_owner_idx ON resource_metadata (owner_type, owner_entity_id);
CREATE INDEX resource_metadata_cleanup_idx ON resource_metadata (resource_status, created_date);
CREATE INDEX resource_metadata_key_idx ON resource_metadata (key);
```

Notes:
- `owner_entity_id` is `TEXT`, not `BIGINT`, per the design decision.
- `key` gets its own index for lookups during confirm/download.
- The `resource_status` column name (not `resource_state`) must be consistent between the entity `@Index` annotation and this DDL. The current entity annotation references `resource_state` in the index -- fix to `resource_status`.

---

## 8. S3 Configuration

### S3Properties

```java
@ConfigurationProperties(prefix = "playground.s3")
public record S3Properties(
    String bucketName,
    String region,
    Duration presignDuration,       // default: 15 minutes
    String localStoragePath          // for LOCAL storage type, e.g. /tmp/playground/uploads
) {
    public S3Properties {
        if (presignDuration == null) presignDuration = Duration.ofMinutes(15);
        if (localStoragePath == null) localStoragePath = "/tmp/playground/uploads";
    }
}
```

### application.yaml additions

```yaml
playground:
  s3:
    bucket-name: playground-uploads
    region: us-east-1
    presign-duration: 15m
    local-storage-path: /tmp/playground/uploads
```

### S3Config

```java
@Configuration
@EnableConfigurationProperties(S3Properties.class)
public class S3Config {

    @Bean
    @ConditionalOnProperty(name = "playground.s3.bucket-name")
    public S3Client s3Client(S3Properties props) {
        return S3Client.builder()
                .region(Region.of(props.region()))
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "playground.s3.bucket-name")
    public S3Presigner s3Presigner(S3Properties props) {
        return S3Presigner.builder()
                .region(Region.of(props.region()))
                .build();
    }
}
```

The current `ResourceMetadataServiceImpl` receives `S3Presigner` via constructor injection with `@Autowired`. After this change, the presigner bean comes from `S3Config`. The hardcoded bucket name `"my-bucket"` and duration `Duration.ofMinutes(15)` in the service must be replaced with `S3Properties` values.

---

## 9. Cleanup Scheduled Job

```java
@Component
public class StaleResourceCleanupJob {
    private final ResourceMetadataService resourceMetadataService;
    private final S3Properties s3Properties;

    /** Runs every 30 minutes. Deletes REQUESTED resources older than presignDuration * 4. */
    @Scheduled(fixedDelayString = "${playground.s3.cleanup-interval:PT30M}")
    public void cleanup() {
        Instant threshold = Instant.now().minus(s3Properties.presignDuration().multipliedBy(4));
        int deleted = resourceMetadataService.cleanupStaleResources(threshold);
        log.info("Cleaned up {} stale REQUESTED resources", deleted);
    }
}
```

The threshold is set to 4x the presign duration (default: 60 minutes) to give clients plenty of time to complete uploads before cleanup fires.

---

## 10. Security / Cerbos Policy

### New policy: `cerbos/policies/resource_metadata.yaml`

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - common_roles
  resource: "resource_metadata"
  rules:
    # Any authenticated user can request an upload
    - actions:
        - create
        - read
      effect: EFFECT_ALLOW
      roles:
        - user

    # Only the uploader can confirm or delete their own resource
    - actions:
        - confirm
        - delete
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.resource.attr.owner == request.principal.id

    # System/admin can do anything
    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

### Authorization Logic

- **requestUpload**: Any authenticated user can request. The service additionally validates that the caller has a relationship to the owner entity (e.g., the user is a participant in the game, a member of the chat room, or is uploading to their own profile). This is application-level validation, not Cerbos, because it requires domain knowledge of the owner type.
- **confirmUpload**: Cerbos check with `resource_metadata` resource, `confirm` action. The resource attribute `owner` is the `user_id` on the metadata.
- **deleteResource**: Cerbos check with `resource_metadata` resource, `delete` action. Same owner check.
- **resourcesByOwner / resourceDownloadUrl**: Any authenticated user can read. For stricter access (e.g., private chat attachments), the controller should verify the caller has access to the parent entity. This can be deferred to a follow-up.

---

## 11. Local Storage Branch

When `storageType = LOCAL`:

1. **requestUpload** skips S3 presigning. It generates a key using `ResourceKeyGenerator`, saves metadata as `PERMANENT` immediately, and returns `url = null` in the response. The client then uploads via a REST multipart endpoint.
2. A separate `@PostMapping("/api/resources/upload")` REST controller handles the multipart upload, writes the file to `S3Properties.localStoragePath() + "/" + key`, and returns the resource metadata.
3. **generateDownloadUrl** returns a server-relative URL like `/api/resources/download/{resourceId}` and a corresponding `@GetMapping` serves the file from disk.

This is only for local/dev convenience. Production always uses `REMOTE`.

**Alternative considered:** Forcing all environments through S3 (using LocalStack for dev). This is cleaner but adds Docker complexity. The LOCAL branch is simple enough to justify.

---

## 12. Trade-offs and Alternatives

### ownerEntityId as String vs. Separate FK Columns

**Chosen:** Single `owner_entity_id TEXT` column with `owner_type` discriminator.
**Alternative:** Separate nullable FK columns (`game_id BIGINT REFERENCES game(id)`, `user_id TEXT REFERENCES playground_user(id)`, `chat_message_id BIGINT REFERENCES chat_message(id)`).

Trade-offs:
- Single column: simpler schema, one index, no FK constraints (orphan risk), requires application-level integrity checks.
- Separate FKs: database-enforced referential integrity, but schema changes needed every time a new owner type is added. More complex queries.

The single-column approach is standard for polymorphic associations and is the right choice here given the variety of ID types.

### Confirm vs. S3 Event Notification

**Chosen:** Client calls `confirmUpload` after uploading.
**Alternative:** S3 sends an event (SNS/SQS) on `s3:ObjectCreated`, and the server transitions status automatically.

Trade-offs:
- Client confirm: simpler infrastructure, no SNS/SQS needed, works in all environments.
- S3 events: more reliable (no forgotten confirms), but requires AWS infrastructure, more complex to test locally.

Client confirm is the right starting point. S3 events can be added later if abandoned uploads become a problem beyond what the cleanup job handles.

### GraphQL File Upload vs. Presigned URLs

**Chosen:** Presigned URLs (client uploads directly to S3).
**Alternative:** GraphQL multipart upload (apollo-upload-server pattern).

Presigned URLs are strongly preferred because:
- Files bypass the application server entirely, reducing load and latency.
- No need for multipart handling in the GraphQL layer.
- S3 handles large files, resumable uploads, and bandwidth.

---

## 13. Summary of Changes to Existing Files

| File | Change |
|------|--------|
| `ResourceMetadata.java` | `ownerEntityId`: `Long` -> `String`; fix `resource_state_idx` to use `resource_status` |
| `ResourceKeyGenerator.java` | `ownerId`: `Long` -> `String`; implement `CHAT_MESSAGE` case; add UUID to all paths |
| `ResourceMetadataService.java` | Rename `generatePresignedUrl` to `requestUpload`; add `confirmUpload`, `generateDownloadUrl`, `deleteResource`, `getResourcesByOwner`, `cleanupStaleResources` |
| `ResourceMetadataServiceImpl.java` | Inject `S3Properties` and `S3Client`; use `ResourceKeyGenerator`; set all entity fields before save; implement new methods |
| `CreateResourceRequest.java` | `ownerEntityId`: `Long` -> `String`; convert to record |
| `ResourceMetadataRepository.java` | Change `findByOwnerTypeAndOwnerEntityId` param to `String`; add cleanup and status queries |
| `schema.graphqls` | Add resource mutations and queries to `Query` and `Mutation` types |
| `application.yaml` | Add `playground.s3.*` properties |

### New Files

| File | Purpose |
|------|---------|
| `resource.graphqls` | GraphQL types, inputs, queries, mutations for resources |
| `ResourceController.java` | GraphQL controller |
| `S3Properties.java` | `@ConfigurationProperties` for S3 config |
| `S3Config.java` | `S3Client` and `S3Presigner` beans |
| `StaleResourceCleanupJob.java` | `@Scheduled` cleanup of stale REQUESTED resources |
| `V2__resource_metadata.sql` | Flyway migration for the `resource_metadata` table |
| `resource_metadata.yaml` | Cerbos policy |
| Controller DTOs and converters | Standard GraphQL DTO layer |
