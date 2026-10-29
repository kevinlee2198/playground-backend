# Upload policy: restricting which files each upload accepts

Research date: 2026-10-29. Backend `main` at `d3507e4d` (0104 B6b). Read-only investigation; no repo files modified. Gradle and Docker were not run.

Path prefixes: `R:` = `playground-backend/src/main/java/com/wilton/playground/resource/`, `J:` = `playground-backend/src/main/java/com/wilton/playground/`, `G:` = `playground-backend/src/main/resources/graphql/`, `W:` = `playground-web-client/src/`.

---

## 1. Current-state audit

### 1.1 How the flow works today

| Step | Code | What actually happens |
|---|---|---|
| Request | `R:controller/ResourceController.java:58-94` → `R:service/impl/ResourceServiceImpl.java:78-102` | It maps the `@oneOf` context to `(ownerType, ownerEntityId)` and hardcodes `ResourceStorageType.REMOTE` (`:87`). It saves a REQUESTED row with the **client-declared** `filename`, `mimeType` and `size`, then presigns a PUT. |
| Key | `R:domain/ResourceKeyGenerator.java:8-15` | `"<owner>/" + ownerId + "/" + uuid + "_" + filename`. The raw client filename goes into the key. |
| Presign | `R:service/S3StorageClient.java:36-49` | `PutObjectRequest` sets `contentType(mimeType)` only: no `contentLength`, no checksum, no `ifNoneMatch`. The presign window is 15 min (`application.yaml:65`). |
| Client PUT | `W:lib/s3-upload.ts:5-28` | Browser `fetch(PUT)` with `Content-Type: file.type`. `file.type` comes from the file **extension**, not from its content. |
| Confirm (generic) | `ResourceServiceImpl.java:104-132` | Cerbos `confirm` (uploader only), then `s3StorageClient.objectExists` (`S3StorageClient.java:65-71`, `headObject` and return `true`), then PERMANENT. |
| Confirm (game) | `J:core/controller/GameMediaController.java:290-309` | Calls `confirmUpload`, then `GameMediaServiceImpl.createGameMediaForUpload` (`J:core/service/impl/GameMediaServiceImpl.java:148-164`). |
| Confirm (chat) | `J:notification/service/impl/ChatMessageServiceImpl.java:243-246` → `ResourceServiceImpl.java:168-195` | `confirmAndLinkResource` runs the same existence check, flips the row to PERMANENT and **overwrites `ownerEntityId` with the message id**. |
| Serve | `ResourceServiceImpl.java:134-146`, `S3StorageClient.java:51-63` | A plain presigned GET (15 min). No `response-content-type` or `response-content-disposition` override. S3 serves whatever `Content-Type` was stored at PUT time. |
| Type of the GraphQL object | `R:controller/converter/ResourceMetadataToResourceGraphQLDto.java:14` and `GraphQLConfig.java:267-274` | `mimeType.startsWith("image/")` → `ImageResource`, so `image/svg+xml` counts as an image. |
| Cleanup | `R:job/StaleResourceCleanupJob.java:28-32`, `ResourceServiceImpl.java:223-248` | Deletes REQUESTED rows plus their objects older than 4 × presign duration (60 min). |

### 1.2 Every place a disallowed, oversized or mis-typed file gets through

**Your observations, checked one by one**

| # | Your claim | Verdict | Evidence |
|---|---|---|---|
| a | requestUpload accepts any declared mimeType/size for every context | **Correct, and worse than stated** | `ResourceController.java:81-87` passes the values straight through. `@Argument` has **no `@Valid`** (`:61`), so the `@NotBlank` on `RequestUploadInputGraphQLDto` is not cascaded (compare `GameController.java:131`, which uses `@Argument @Valid`). `size` is a primitive `long`, so 0 and negative values are accepted. |
| b | The presigned PUT signs Content-Type but not size | **Correct** | `S3StorageClient.java:37-41`. A single PUT can be up to 5 GB, the URL is valid for 15 min, and it is **reusable** (see 1.2.8). |
| c | confirmUpload only checks existence with headObject | **Correct, plus:** | `S3StorageClient.objectExists` never returns `false`. A missing object throws `NoSuchKeyException`, and nothing in `J:configuration/api/exception/GraphQLExceptionAdvice.java` handles it, so "not uploaded yet" becomes a top-level INTERNAL_ERROR instead of a typed result. The stored `size`/`mimeType` are never refreshed from S3 (`ResourceServiceImpl.java:88-89`). |
| d | The SDL says "profile pictures must be images" but nothing enforces it | **Correct** | `G:resource.graphqls:88`. The only allowlist is client-side (`W:lib/upload-validation.ts:5-27`, 10 MB images / 100 MB video). |
| e | No per-context allowlist exists | **Correct** (server side) | — |
| f | "a REST multipart path for LOCAL storage" | **Wrong: it does not exist** | No `@PostMapping`/`MultipartFile` anywhere in `src/main`. Only `IcalFeedController` has REST mappings. The controller always uses REMOTE (`ResourceController.java:87`). `S3StorageClient` is always present because `application.yaml:63` sets `bucket-name`. LOCAL is dead code: confirm `ResourceServiceImpl.java:121-126`, download returns a **filesystem path** at `:141-143`, and `deleteLocalFile` is at `:311-317`. It is also a latent path traversal: the key contains the raw filename, and `Path.of(base, key)` with `x/../../..` escapes the base dir in both `Files.exists` and `Files.deleteIfExists`. |
| g | Chat media is confirmed by sendChatMessage | **Correct, but unchecked** | `confirmAndLinkResource` never checks that the resource is CHAT-typed or that it was requested for **this** room (see 1.2.3). |

**Additional holes found** (in rough severity order)

1. **Anyone can add uploaded media to any game.** `createGameMediaForUpload` (`GameMediaServiceImpl.java:148-164`) calls neither `authorizeCreateAction` nor `validateGameStatusForMedia`, both of which the link path does (`addGameMediaLink`, `:115-120`). `requestUpload(gameMedia)` has no target authorization either (`ResourceController.java:71-73`). Result: any authenticated user can attach arbitrary bytes, with any declared type, to any game id. That includes games they cannot read, in any status. This is an authorization bug that sits next to the file-type question; fix it first.
2. **No target authorization at request time for any context.** `gameMedia.gameId` and `chatMedia.chatRoomId` are taken on trust (`ResourceController.java:71-77`). The only Cerbos check at request time is none at all; `resource_metadata:create` exists in policy (`cerbos/policies/resource_metadata.yaml:6-11`) but is never called. Anyone can make the server mint S3 write URLs under `game/<any>/` and `chat/<any>/`.
3. **Cross-context confusion: no confirm path checks `ownerType`.**
   - `sendChatMessage` with a **USER** (profile-picture) resource: `confirmAndLinkResource` sets `ownerEntityId = messageId` and leaves `ownerType = USER`. The resource then shows up as the profile picture of the user whose id equals that message id, whenever that user has no older picture (`ResourceController.java:132-144` picks `getFirst()` by id). The media message itself resolves to `null` (`ChatMessageController.java:221-226`).
   - `confirmGameMediaUpload` with a USER resource treats `ownerEntityId` (the uploader's user id) as a `gameId` (`GameMediaController.java:298-300`).
   - Generic `confirmUpload` on a CHAT resource makes it PERMANENT with `ownerEntityId = chatRoomId`, so it resolves as the attachment of whatever message has id = chatRoomId. On a GAME resource it becomes a PERMANENT orphan with no `game_media` row.
   - `confirmAndLinkResource` never compares the resource's chatRoomId with the `sendChatMessage` room, which is the one the membership check actually ran on.
4. **Bytes can be swapped after confirm (TOCTOU).** AWS: "You can use the presigned URL multiple times, up to the expiration date and time" and "Amazon S3 replaces the existing object". Even with confirm-time sniffing added, the uploader can PUT a valid JPEG, confirm, then re-PUT different bytes (same signed Content-Type) to the now-PERMANENT key within 15 min. Any confirm-time check is defeated unless overwrite is blocked or the served key differs from the writable key.
5. **Stored and served Content-Type is attacker-chosen.** You can declare `text/html` or `image/svg+xml`, and S3 serves it back with that type. The result is stored XSS or phishing on the bucket origin, reachable from a `downloadUrl` the app hands out. The blast radius is limited because the bucket origin holds no app cookies, but it is still a trusted-looking link.
6. **Game media type classification falls back to IMAGE.** `determineMediaTypeFromMime` (`GameMediaServiceImpl.java:386-394`) labels anything that is not `video/*` as `IMAGE`, so a PDF or HTML file becomes `ImageMedia`.
7. **Profile picture shows the oldest upload.** `resolveProfilePictures` takes `getFirst()` with `Sort.by("id")` ASC (`ResourceController.java:141`, `J:common/domain/Scrollable.java:10-11`). Replacing a picture only works because the client deletes the old one fire-and-forget (`W:components/profile/profile-avatar.tsx:122-130`). If that delete fails, the avatar never changes. There is no server-side single-cardinality rule.
8. **Game owner/editor cannot delete someone else's uploaded media.** `deleteGameMedia` authorizes `game_media:delete`, then calls `resourceService.deleteResource(id, principal)` (`GameMediaServiceImpl.java:168-180`). That re-checks `resource_metadata:delete`, which is uploader-only (`resource_metadata.yaml:31-38`), so the request gets FORBIDDEN and the transaction rolls back.
9. **Filename is unbounded and unsanitized.** It goes into the S3 key (slashes create prefixes, and keys can exceed the 1024-byte limit), into the DB and into the API. OWASP says to generate stored names server-side.
10. **`logoResourceId` is a free, unvalidated pointer.** `League/Group/Organization.logoResourceId` (`G:league/league.graphqls:73,203,212`, `G:group/group.graphqls:70,182,190`, `G:league/organization.graphqls:25,96,103`) is written with no check (`LeagueServiceImpl.java:132,191-192`, `GroupServiceImpl.java:116,168-169`, `OrganizationServiceImpl.java:83,120-121`) and has no FK (`V1__initial_schema.sql:1297,1343,1466`). A league admin can point it at anyone's resource of any type or status, for example another user's chat attachment.
11. **Minor: S3 delete happens before the DB delete inside the transaction** (`ResourceServiceImpl.java:163-164`). On rollback the row survives and the file is gone.

---

## 2. Web research findings

Each item is marked as either confirmed against a primary source or still needing verification.

**OWASP File Upload Cheat Sheet** ([source](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html)), confirmed:
- Use an extension allowlist: "Only allow safe and critical extensions for business functionality". Validate after decoding, and guard against double extensions and null bytes.
- Content-Type "can be spoofed". Use it as a quick check only, against an allowlist.
- Validate the file signature (magic bytes), but this "should not be used on its own".
- Generate stored filenames server-side ("creating a random string as a filename"). If you keep user names, enforce a maximum length and a character set.
- Enforce size limits.
- For images, rewrite them (decode and re-encode, stripping metadata). This "does not guarantee" safety. Use CDR for documents.
- Store files on a different host, or outside the webroot.
- Require authentication and authorization, and scan with AV where available.
- The cheat sheet itself says little about serving headers. That guidance comes from the sources below.

**S3 presigned PUT vs presigned POST**
- POST policies support `["content-length-range", min, max]` and `["starts-with", "$Content-Type", "image/"]` (confirmed, [AWS POST Policy](https://docs.aws.amazon.com/AmazonS3/latest/API/sigv4-HTTPPOSTConstructPolicy.html)).
- **AWS SDK for Java v2 has no presigned-POST API.** The `S3Presigner` javadoc covers GET, HEAD, PUT, DELETE and multipart only (confirmed, [S3Presigner](https://docs.aws.amazon.com/java/api/latest/software/amazon/awssdk/services/s3/presigner/S3Presigner.html)). POST would mean hand-rolling SigV4 policy signing or adding a third-party library.
- A presigned PUT cannot express a size *range*. It can only enforce an exact size if `Content-Length` is a signed header ([secondary](https://fast.io/resources/s3-presigned-url-file-size-limit.md)). **To verify:** whether SDK v2 includes `content-length` in `X-Amz-SignedHeaders` when `PutObjectRequest.contentLength(n)` is set. Pin it with a unit test on `PresignedPutObjectRequest.signedHeaders()`.
- Presigned URLs are reusable until expiry, and a PUT replaces an existing object (confirmed, [AWS presigned URLs](https://docs.aws.amazon.com/AmazonS3/latest/userguide/using-presigned-url.html)). The same page documents an `s3:signatureAge` bucket-policy condition and says SigV4 presigned uploads support checksum headers (SHA-256 and others).
- Checksum headers must be signed and sent by the client; otherwise S3 returns "headers present in the request which were not signed". The SDK v2 presigner disables checksum validation by default, and enabling it makes the URL non-browser-executable ([S3Presigner](https://docs.aws.amazon.com/java/api/latest/software/amazon/awssdk/services/s3/presigner/S3Presigner.html); [aws-sdk-java-v2 discussion #5007](https://github.com/aws/aws-sdk-java-v2/discussions/5007) reports `checksumAlgorithm` ignored on presigned PUT; [upload integrity](https://docs.aws.amazon.com/AmazonS3/latest/userguide/checking-object-integrity-upload.html)).
- **Conditional writes:** `If-None-Match: *` on PutObject fails with 412 if the key already exists, and a bucket policy can **require** it via the `s3:if-none-match` condition key (confirmed, [conditional writes](https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes.html), [enforcement](https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes-enforce.html)). **To verify:** that `PutObjectRequest.ifNoneMatch("*")` in SDK 2.41 is carried as a signed header by `presignPutObject`. Same unit test as above.

**HeadObject and ranged GET.** HeadObject returns `ContentLength` and `ContentType` without the body. GetObject accepts `Range: bytes=0-N`, so sniffing costs one small request.

**Serving.** GetObject supports `response-content-type` and `response-content-disposition` query overrides, which must be signed. A presigned GET qualifies (confirmed, [GetObject](https://docs.aws.amazon.com/AmazonS3/latest/API/API_GetObject.html)). S3 cannot add arbitrary headers such as `X-Content-Type-Options: nosniff`; that needs CloudFront with a response-headers policy (standard AWS behavior, not separately fetched here).

**SVG and polyglots.** SVG is XML that can carry script. Viewed directly, or with an `inline` disposition, it executes. `nosniff` alone does not help when the declared type *is* SVG. The recommended stack is: drop SVG (or rasterize it), use an attachment disposition for anything that is not plain media, use a separate origin for user content, and treat sanitizers as defense in depth because they have been bypassed ([digi.ninja](https://digi.ninja/blog/svg_xss.php), [Rietta](https://rietta.com/blog/svg-xss-injection-attacks/)). A magic-byte check cannot stop JPEG/HTML polyglots; only re-encoding removes them (OWASP above).

**Content sniffing in Java.** `tika-core` alone, with no parsers, gives magic-byte and resource-name detection through `MimeTypes`/`DefaultDetector`. Container formats such as OOXML need tika-parsers (confirmed, [Tika detection](https://tika.apache.org/2.3.0/detection.html)). The `detect` signatures differ between 2.x/3.x (`InputStream`) and 4.x (`TikaInputStream`), so pin a version and wrap the ranged bytes in a stream. Pass **no filename** so detection is magic-only.

**EXIF/GPS.** Phone photos embed GPS that can reveal a home or other sensitive location. Server-side stripping is the common recommendation ([EDUCAUSE](https://er.educause.edu/articles/2021/6/privacy-implications-of-exif-data), [flaviocopes](https://flaviocopes.com/exif-metadata-privacy/)). For JPEG, Apache Commons Imaging `ExifRewriter` removes EXIF losslessly (library knowledge, not fetched).

**GuardDuty Malware Protection for S3.** Scans new objects in a bucket or prefix and writes a `GuardDutyMalwareScanStatus` tag (`NO_THREATS_FOUND | THREATS_FOUND | UNSUPPORTED | ACCESS_DENIED | FAILED`). Tag-based bucket policies can block reads of unscanned or infected objects. Pricing is per GB scanned plus per object (confirmed, [how it works](https://docs.aws.amazon.com/guardduty/latest/ug/how-malware-protection-for-s3-gdu-works.html), [tag-based access](https://docs.aws.amazon.com/guardduty/latest/ug/tag-based-access-s3-malware-protection.html), [launch blog](https://aws.amazon.com/blogs/aws/introducing-amazon-guardduty-malware-protection-for-amazon-s3)). Exact size quotas and prices were not retrieved.

**Lifecycle for abandoned uploads.** Expiration rules can filter on prefix, tag or size ([LifecycleRule](https://docs.aws.amazon.com/AmazonS3/latest/API/API_LifecycleRule.html)). `AbortIncompleteMultipartUpload` counts days from initiation and filters by prefix ([MPU abort](https://docs.aws.amazon.com/AmazonS3/latest/userguide/mpu-abort-incomplete-mpu-lifecycle-config.html)). A rule can only expire "abandoned" objects if they are separable by **prefix** (or by a positive tag). It cannot match "objects with no DB row".

---

## 3. Recommended design

### 3.1 Principles

1. **The client's declaration is a request, not a fact.** Enforce the policy at request time to give fast, typed feedback, and re-verify against the actual bytes at confirm time. Only verified objects become PERMANENT.
2. **One policy per upload purpose, owned by the resource module.** Authorization to write to a target is owned by the target's module and plugged in through an SPI, so the resource module never imports core, notification or league.
3. **Close TOCTOU at the storage layer** with a signed `If-None-Match: *` plus a bucket policy that requires it.
4. **Serve with headers derived from the verified type**, never the declared one.

### 3.2 Model (resource module)

Replace `ResourceOwnerType` with **`UploadPurpose`**, stored in a `purpose` column. Each purpose implies exactly one owner kind, so `owner_type` becomes redundant. Edit V1 as CLAUDE.md allows.

```java
// R:domain/FileFormat.java — closed set of formats we can verify by magic bytes
public enum FileFormat {
    JPEG("image/jpeg", Set.of("jpg", "jpeg"), Category.IMAGE),
    PNG("image/png", Set.of("png"), Category.IMAGE),
    WEBP("image/webp", Set.of("webp"), Category.IMAGE),
    GIF("image/gif", Set.of("gif"), Category.IMAGE),
    MP4("video/mp4", Set.of("mp4", "m4v"), Category.VIDEO),
    QUICKTIME("video/quicktime", Set.of("mov"), Category.VIDEO),
    WEBM("video/webm", Set.of("webm"), Category.VIDEO);
    // canonicalMime, extensions, category; static fromMime(String normalized)
}

// R:domain/UploadPurpose.java — the per-context policy table
public enum UploadPurpose {
    USER_PROFILE_PICTURE(images(JPEG, PNG, WEBP), mb(5),  0,       Cardinality.SINGLE, ConfirmPath.GENERIC),
    GAME_MEDIA          (all(),                   mb(10), mb(100), Cardinality.MANY,   ConfirmPath.GAME_MEDIA),
    CHAT_MEDIA          (all(),                   mb(10), mb(100), Cardinality.MANY,   ConfirmPath.CHAT_SEND),
    LEAGUE_LOGO         (images(JPEG, PNG, WEBP), mb(2),  0,       Cardinality.SINGLE, ConfirmPath.GENERIC),
    GROUP_LOGO          (...same as LEAGUE_LOGO...),
    ORGANIZATION_LOGO   (...same as LEAGUE_LOGO...);
    // allowedFormats, maxImageBytes, maxVideoBytes, cardinality, confirmPath, keyPrefix
}
```

- Keep policies in code, not YAML. A policy change is a security-relevant diff that should be reviewed. Extract only the byte limits to `playground.storage.limits.*` if environments really differ (they don't today).
- Numbers are proposals; see §6. They mirror the client's 10 MB / 100 MB (`W:lib/upload-validation.ts:26-27`).
- The `purpose` column gets a `CHECK (purpose IN (...))`. Add a partial unique index `UNIQUE (purpose, owner_entity_id) WHERE resource_status = 'PERMANENT' AND purpose IN ('USER_PROFILE_PICTURE','LEAGUE_LOGO','GROUP_LOGO','ORGANIZATION_LOGO')`. Also add `width`/`height` columns if dimension extraction is adopted (optional, §3.8).

### 3.3 Target-authorization SPI (keeps module boundaries)

```java
// R:spi/UploadTargetGuard.java   (@NamedInterface("spi"))
public interface UploadTargetGuard {
    Set<UploadPurpose> purposes();
    UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal, UploadAction action);
}
public enum UploadAction { REQUEST, CONFIRM, DELETE }
public sealed interface UploadTargetDecision {
    record Allowed() implements UploadTargetDecision {}
    record NotFound() implements UploadTargetDecision {}            // missing OR unreadable (C2 collapse)
    record Denied(String message) implements UploadTargetDecision {} // action denied
    record InvalidState(String code) implements UploadTargetDecision {} // lifecycle, e.g. ARCHIVED
}
```

| Purpose | Guard lives in | Check, in C2 order (load → read → action → lifecycle) |
|---|---|---|
| USER_PROFILE_PICTURE | resource (target = principal) | always allowed for self |
| GAME_MEDIA | core `GameMediaUploadGuard` | `game:read` with `GamePermissionPrincipals` → `game_media:create` (owner/editor/participant, `game_media.yaml:26-32`) → status IN_PROGRESS/COMPLETE (the same `validateGameStatusForMedia` rule as links) |
| CHAT_MEDIA | notification `ChatMediaUploadGuard` | `chat_message:send` on the room → not read-only. The DM mutual-follow rule stays in `sendChatMessage`. |
| LEAGUE/GROUP/ORGANIZATION_LOGO | league guards | see §4 |

- `ResourceServiceImpl` gets `List<UploadTargetGuard>` injected and indexes it by purpose. At startup it fails fast if any purpose other than USER_PROFILE_PICTURE has zero or more than one guard. Add a unit test for this.
- Module dependencies: core, notification and league add `"resource :: spi"` and `"resource :: domain"` (league also needs `"resource :: service"` and `"resource :: controller.dto"` for §4). The resource module's `allowedDependencies` stay unchanged, and the Modulith verification test enforces that.

### 3.4 `requestUpload` (what it enforces)

The service order follows 0104 **C2** (`G:errors.graphqls:5-14`; `.claudedoc/0104-api-client-alignment/design.md:62-77`).

0. **Shape (top-level BAD_REQUEST, C1/C2 "shape-only validation first").** Change to `@Argument @Valid`, with `filename` `@NotBlank @Size(max = 255)`, `mimeType` `@NotBlank @Size(max = 127)` and `size` `@Positive`.
1. Map the context to `(purpose, targetId)`.
2. Guard `REQUEST`:
   - `NotFound` → `UploadTargetNotFoundError`
   - `Denied` → `UploadNotPermittedError`
   - `InvalidState(code)` → `InvalidInputError(field = "context", code)`
3. Policy (server-only field rules → `InvalidInputError`, C1):
   - Normalize `mimeType`: lowercase, strip `;params`. `FileFormat.fromMime` must succeed and the format must be in the purpose's allowlist. Otherwise `field "mimeType"`, `UNSUPPORTED_FILE_TYPE`.
   - The filename's last extension (lowercased) must belong to that format. Otherwise `field "filename"`, `FILE_EXTENSION_MISMATCH`. This is OWASP's extension allowlist; it also rejects names with no extension.
   - Check `size ≤` the per-category max. Otherwise `field "size"`, `FILE_TOO_LARGE`.
   - Add the new codes to `InvalidInputError.messageFor` (`J:common/controller/dto/error/InvalidInputError.java:7-14`).
4. Write:
   - The key is `"{purpose.keyPrefix}/{targetId}/{uuid}.{canonicalExt}"`. **No user filename in the key.**
   - Store the display filename after sanitizing it: strip path components and control characters, NFC-normalize, cap at 255.
   - Presign the PUT with `contentType(format.canonicalMime)`, `contentLength(size)` and `ifNoneMatch("*")`.
   - Return the URL, the headers the browser must send, and `expiresAt`.

**PUT vs POST.** Keep **presigned PUT**. The client uses PUT today (`W:lib/s3-upload.ts:10-16`).

- SDK v2 cannot presign POST, so POST would mean hand-rolled SigV4 policy code plus a multipart/form-data rewrite of the client.
- A PUT with signed `Content-Length` enforces an *exact* size, which is stricter than POST's range. The browser sets `Content-Length` automatically from the `File`; it is a forbidden header for JS, which is fine because it is set correctly anyway.
- A signed `If-None-Match: *` gives write-once semantics, which POST does not give you for free.
- If the verification test shows `content-length` is **not** signed by the presigner, size is still enforced authoritatively at confirm (§3.5). The pre-upload gap is then only storage abuse for at most 15 minutes, bounded by cleanup.

**Client contract change.** The client must send the returned headers. Today it sends only `Content-Type`; it will also need `If-None-Match: *`. Return them generically from `PresignedPutObjectRequest.signedHeaders()`, minus `host` and `content-length`, so future signed headers such as a checksum need no client change.

### 3.5 Confirm-time verification (all three confirm paths)

There is one internal method, `ResourceService.verifyAndPromote(resourceId, ConfirmPath expectedPath, Long expectedTargetId /* nullable */, principal)`. It is called by:
- `confirmUpload` (GENERIC; `expectedTargetId` null)
- `confirmGameMediaUpload` (GAME_MEDIA). `createGameMediaForUpload` must **also** call `authorizeCreateAction` and `validateGameStatusForMedia`, or rely on the guard's CONFIRM re-check, and it uses `resource.getOwnerEntityId()` only after the purpose check.
- `sendChatMessage` (CHAT_SEND; `expectedTargetId = request.chatRoomId`)

Steps:
1. Load the REQUESTED row. If it is missing **or the caller is not the uploader** → `ResourceNotFoundError`. This collapses today's top-level FORBIDDEN, per C2 "authorize before reveal".
2. If `purpose.confirmPath != expectedPath`, or `expectedTargetId` does not match the row's target → `InvalidInputError(field "resourceId", code "WRONG_UPLOAD_CONTEXT")`. This closes 1.2.3.
3. Guard `CONFIRM` (the uploader may have lost their role since the request).
4. `HeadObject`:
   - `NoSuchKey` → `UploadRejectedError(reason: NOT_UPLOADED)`. Keep the row REQUESTED and delete nothing; the client can retry the PUT.
   - `ContentLength ≠ declared` or `> policy max` → **delete the object**, keep the row REQUESTED → `SIZE_MISMATCH` / `FILE_TOO_LARGE`.
   - `ContentType ≠ canonical` → delete → `CONTENT_TYPE_MISMATCH` (should be impossible while it is signed; keep it as defense).
5. Ranged `GetObject(bytes=0-8191)`, then `tika-core` magic-only detection. The result must map to the **same** `FileFormat` as declared. Otherwise delete → `CONTENT_MISMATCH`.
   - A same-category substitution (PNG declared, JPEG sent) also gets rejected, to keep it simple. The browser's `file.type` comes from the extension, so this mostly catches renamed files.
   - Tika is preferred over hand-written signatures because MP4/MOV `ftyp` brands and WebM-vs-Matroska EBML doctype are fiddly to get right by hand. Only `tika-core` is needed, with no parser jars.
6. Cardinality SINGLE: select the existing PERMANENT row for `(purpose, ownerId)` `FOR UPDATE`, delete it, and register its S3 delete with `TransactionSynchronization.afterCommit`. The partial unique index turns a concurrent double-confirm into a `DataIntegrityViolationException`; retry once.
7. Set `size = HeadObject.contentLength`, `mimeType = format.canonicalMime`, PERMANENT. For chat, also link `ownerEntityId = messageId`.

Why delete the object but keep the row REQUESTED: bad bytes stop being stored immediately. The presigned URL stays valid, and because the key no longer exists `If-None-Match` lets the client re-PUT the correct file. The existing stale job removes the row if the client gives up.

**Transactions.** `confirmUpload` is `@Transactional` at controller level (`ResourceController.java:96`, `GameMediaController.java:290`). The two S3 calls (about 50-150 ms) would then hold a DB connection. That is acceptable at this scale. If it matters, run steps 4-5 before opening the write transaction and re-load the row for update afterwards.

### 3.6 Serving

- `generatePresignedDownloadUrl` sets `responseContentType(canonicalMime from DB)`.
  - For the IMAGE/VIDEO categories it also sets `responseContentDisposition("inline; filename*=UTF-8''" + encodedDisplayName)`.
  - Any future non-media category gets `attachment`.
  - This also protects legacy rows whose stored S3 Content-Type is attacker-chosen.
- Keep serving from the bucket's own origin, a separate origin with no app cookies, which is good. If CloudFront is added, use a **dedicated user-content domain** (not an app subdomain sharing a parent-domain cookie). Attach a response-headers policy with `X-Content-Type-Options: nosniff` and `Content-Security-Policy: sandbox; default-src 'none'`.
- Keep the bucket private with Block Public Access on.
- `ResourceMetadataToResourceGraphQLDto` should classify by `FileFormat.category` instead of `startsWith("image/")`.

### 3.7 LOCAL storage

**Recommendation: delete it** (`ResourceStorageType.LOCAL`, the local branches in `ResourceServiceImpl`, `ResourceStorageProperties.Local`, `storage_type`).

- No upload endpoint exists, the controller never selects it, and its download "URL" is a server filesystem path.
- It carries a latent traversal bug (1.2 f).
- Parity would mean building a multipart endpoint that re-implements every check in §3.4-3.5.
- For offline dev, use LocalStack or MinIO via `endpointOverride` instead. **To verify:** whether the chosen emulator honors `If-None-Match` on PUT; MinIO and LocalStack support for conditional writes was not checked.

If you do want parity, the multipart handler must call the same `UploadPolicy` validation and the same sniff (from the multipart stream's first 8 KiB). It must cap the size with `spring.servlet.multipart.max-file-size` and write under a server-generated name.

### 3.8 Optional or deferred (with when-to-adopt triggers)

| Item | Recommendation |
|---|---|
| **Re-encode / EXIF strip** | **Strip EXIF on JPEG at confirm for USER_PROFILE_PICTURE and logos** with Commons Imaging `ExifRewriter`. It is lossless, and these files are ≤5 MB, so a full GET plus a rewrite to a final key is cheap. Full decode/re-encode, which kills polyglots, needs libvips/sharp (Lambda) or imgproxy, because JVM ImageIO cannot write WebP or read HEIC. Defer it until thumbnails are built; `ImageResource.thumbnailUrl` exists but is always null. Game-media GPS: the game's location is already public, but a home-location photo is the real risk. See §6. |
| **Dimensions / decompression bombs** | If any server-side decoding is ever added, read dimensions from the header first and reject anything over about 40 MP. Optionally fill `ImageResource.width/height`, which are always null today. |
| **Malware scan (GuardDuty)** | Low value while only raster images and video are accepted and served as media. Adopt it when documents (PDF/DOCX) are accepted. To do that, upload to an `incoming/` prefix, gate PERMANENT on the `NO_THREATS_FOUND` tag via EventBridge or polling, and promote with a server-side copy. |
| **Quarantine prefix + copy** | An alternative to `If-None-Match` for TOCTOU. It is also the natural path once re-encoding or scanning exists, because it enables a lifecycle expiry on `incoming/` as a backstop for orphan objects. It costs a CopyObject per upload (seconds for 100 MB video). Not needed for PR 2-3. |
| **Signed SHA-256 checksum** | Binds the URL to exact bytes. The client hashes with `crypto.subtle` before `requestUpload`. Redundant once confirm-time verification and `If-None-Match` exist; skip it. |
| **Bucket config** (when anything is deployed; per memory nothing is) | CORS: allow PUT with `content-type` and `if-none-match`. Bucket policy: deny `s3:PutObject` when `s3:if-none-match` is absent. Optionally `s3:signatureAge`. Add `AbortIncompleteMultipartUpload` only if multipart is ever used. |

### 3.9 GraphQL SDL (with skill citations)

Skill files cited:
- `SKILL.md` = `.claude/skills/graphql-best-practice/SKILL.md`
- `SD` = `references/schema-design.md`
- `RES` = `references/resolvers.md`
- `SEC` = `references/security.md`
- `ERR` = the convention header in `G:errors.graphqls:1-14` (landed in B3)
- `0104 Cn` = `.claudedoc/0104-api-client-alignment/design.md` §2

**Gap in the skill.** The skill's references do **not** yet contain the error-union conventions. `SD:110-128` still shows `createGame(...): CreateGameResponse!` returning a bare response, and `RES:146-160` returns a DTO rather than `Object`. 0104 §3a (`design.md:1303,1306`) planned to update both but has not. Where they conflict, this design follows `ERR` + 0104 C1/C2/C8/C9 (shipped in B3) and **deviates from `SD:110-128` / `RES:146-160` on purpose**. Updating the skill would be worth doing.

```graphql
# ---- resource.graphqls ----

input UploadContextInput @oneOf {
  userProfilePicture: UserProfilePictureUploadContextInput
  gameMedia: GameMediaUploadContextInput
  chatMedia: ChatMediaUploadContextInput
  """Upload a logo for a league. Replaces the current logo on confirm. Requires league:update."""
  leagueLogo: LeagueLogoUploadContextInput
  """Upload a logo for a group. Replaces the current logo on confirm. Requires group:update."""
  groupLogo: GroupLogoUploadContextInput
  """Upload a logo for an organization. Replaces the current logo on confirm. Requires organization:update."""
  organizationLogo: OrganizationLogoUploadContextInput
}
input LeagueLogoUploadContextInput { leagueId: ID! }
input GroupLogoUploadContextInput { groupId: ID! }
input OrganizationLogoUploadContextInput { organizationId: ID! }

"""A header the client must send verbatim on the presigned PUT."""
type UploadHeader {
  name: String!
  value: String!
}

type RequestUploadResponse {
  """Presigned PUT URL. Single use: a second PUT to the same key fails with 412."""
  uploadUrl: String!            # was nullable only for LOCAL storage, which is removed
  """Headers the PUT must carry (e.g. Content-Type, If-None-Match). Never empty."""
  uploadHeaders: [UploadHeader!]!
  """When uploadUrl stops working."""
  expiresAt: DateTime!
  resourceId: ID!
}

"""The uploaded bytes failed server verification. The upload stays pending; PUT a valid file again or request a new upload."""
type UploadRejectedError implements Error {
  message: String!
  reason: UploadRejectionReason!
}

enum UploadRejectionReason {
  NOT_UPLOADED
  SIZE_MISMATCH
  FILE_TOO_LARGE
  CONTENT_TYPE_MISMATCH
  CONTENT_MISMATCH
}

"""The upload target does not exist or is not visible to the caller."""
type UploadTargetNotFoundError implements Error {
  message: String!
  targetId: ID!
}

"""The caller may not upload to, or remove a file from, this target."""
type UploadNotPermittedError implements Error & AuthorizationError {
  message: String!
}

union RequestUploadResult = RequestUploadResponse | InvalidInputError | UploadTargetNotFoundError | UploadNotPermittedError
union ConfirmUploadResult = ConfirmUploadResponse | ResourceNotFoundError | InvalidInputError | UploadRejectedError | UploadNotPermittedError
union DeleteResourceResult = DeleteResourceResponse | ResourceNotFoundError | UploadNotPermittedError
# InvalidUploadContextError: removed (see table)

# ---- game-media.graphqls / chat.graphqls ----
union ConfirmGameMediaUploadResult = ConfirmGameMediaUploadResponse | ResourceNotFoundError | GameNotFoundError
                                   | InvalidInputError | UploadRejectedError | InsufficientGameRoleError
union SendChatMessageResult = SendChatMessageResponse | ChatRoomNotFoundError | MutualFollowRequiredError
                            | ChatRoomReadOnlyError | InvalidInputError | UploadRejectedError
```

| SDL addition | Rule followed | Deviation, if any, and why |
|---|---|---|
| New `UploadContextInput` arms | `@oneOf` for "exactly one variant" and for polymorphic targets: `SKILL.md:80-89`, `SD:130-147`, backend `CLAUDE.md` GraphQL "use `@oneOf` input". Flat inputs: `SD` principle 4. | — |
| `*UploadContextInput` names (and renaming the 3 existing ones) | Input naming "`PascalCase` with `Input` suffix" (`SKILL.md:77`) | The existing `UserProfilePictureUploadContext` etc. already break the rule. Recommend renaming all six in the same PR: no consumer references the type names, because the client inlines arguments. If you prefer zero churn, keep the existing names and name the new ones to match the siblings, which deviates for consistency. |
| `leagueId/groupId/organizationId: ID!` | ID conventions (`SKILL.md:30-35`); backend CLAUDE.md "never change `ID!` to `Long!`" | — |
| `UploadHeader`, `uploadHeaders: [UploadHeader!]!`, `expiresAt: DateTime!` | List nullability `[Type!]!` (`SD:194-198`); `DateTime` scalar (`SKILL.md:41`); descriptions (`SD` principle 7); response wrapper (`SD` principle 6) | Borderline on `SD` principle 8 ("no internal details"). The headers are a transport contract the client must honour, not internal state. |
| `uploadUrl: String!` (was nullable) | Nullability: "`!` on fields that always exist" (`SD:194-196`); 0104 C6 "do not declare a value nullable for a state the service cannot produce" | — (follows from deleting LOCAL) |
| `InvalidInputError` for mimeType/filename/size/context-state | `ERR:12-13` and 0104 C1: "server-only argument rules that a form can map to a field". The client already maps `field`/`code` (C2 client PR). | **Deviation:** target lifecycle (archived league, read-only chat, game not in progress) is reported as `InvalidInputError(field "context", code)` instead of `ChatRoomReadOnlyError`/`GameNotInProgressError`. The resource module cannot import those DTOs, and per-domain members would grow the union with every context. |
| `UploadRejectedError` + `enum UploadRejectionReason` | C1 (every `*Result` has an `Error` member); C8 (no `Result` suffix on object types; full-word enum values); enum style `SKILL.md:76`, `SD:149-173`. Java record named exactly `UploadRejectedError` so the C9 default `ClassNameTypeResolver` resolves it, matching the existing `InvalidInputError` record. | Not `InvalidInputError`: the failing "input" is the stored bytes, not a field of `ConfirmUploadInput`, so `field` would always be null. A dedicated type with a reason enum is more precise. |
| `UploadTargetNotFoundError { targetId }` | 0104 C2 step 2: "not-found and unreadable return the same `<X>NotFoundError`, echoing only the caller-supplied id" | **Deviation:** one generic type instead of `GameNotFoundError`/`ChatRoomNotFoundError`/`LeagueNotFoundError`/… The resource module cannot import league DTOs (`LeagueNotFoundError` lives in `J:league/competition/controller/dto/error/`), and the union stays stable as contexts are added. `targetId` echoes only the caller-supplied id, as C2 requires. |
| `UploadNotPermittedError implements Error & AuthorizationError` | `ERR:9-10` and C1 ("new … mutations include an `AuthorizationError` member"); C8 "every implementer lists both interfaces explicitly" | **Naming deviation** from C8 `Insufficient<Domain>RoleError`. "Upload" is not a role domain, and reusing the existing `InsufficientRoleError` would mean the resource module importing a notification DTO (`J:notification/controller/dto/error/InsufficientRoleError.java`). C8 already allows specific names for non-role denials; the client treats every `AuthorizationError` alike (C2 client mapping). |
| `ConfirmUploadResult` / `DeleteResourceResult` additions | C1, C2 (non-uploader becomes `ResourceNotFoundError` instead of top-level FORBIDDEN) | — |
| `ConfirmGameMediaUploadResult` adds `InsufficientGameRoleError` | C1 "new core mutations include an `AuthorizationError`"; the type exists at `G:errors.graphqls:139` | This fixes 1.2.1 with a typed error. If you want to stay "legacy core" (top-level FORBIDDEN, `ERR:7`), drop the member; the authz check itself is not optional. |
| Remove `InvalidUploadContextError` | graphql-java validates `@oneOf` before the resolver runs, so the controller's `else` branch (`ResourceController.java:77-78`) is unreachable. `ERR:12-13`: server-only rules belong in `InvalidInputError`. | — |
| All mutations keep `@PreAuthorize("isAuthenticated()")` | `SEC` best practice 1; `RES:162`; C1 reflection test | — |
| *Not added:* `Query.uploadPolicy` exposing allowlists/limits | The C3 principle "new fields only when a client control consumes them" (applied here by analogy) and CLAUDE.md "simplicity first" | The client keeps its mirror in `W:lib/upload-validation.ts`; server codes catch drift. Revisit if limits start changing. |

---

## 4. Logo integration

**Purposes.** `LEAGUE_LOGO`, `GROUP_LOGO`, `ORGANIZATION_LOGO`:
- Raster images only: JPEG/PNG/WebP. GIF and SVG are open decisions (§6).
- Proposed limit 2 MB.
- `Cardinality.SINGLE`, `ConfirmPath.GENERIC`.
- Key prefixes `league/`, `group/`, `organization/`.

**Guards** (league module, implementing `resource :: spi`), in C2 order:
1. Load the entity. Missing, or not readable (`league:read`, `group:read` (member-only), `organization:read`) → `NotFound`.
2. Cerbos `league:update` / `group:update` / `organization:update` → `Denied`. These are existing actions (`cerbos/policies/league.yaml:52-57`, `group.yaml:38-42`, `organization.yaml:35-40`). No new action is needed: changing the logo is a profile edit, made by the same people who can rename. Log denials at WARN (C2 "log mutation denials").
3. Archived → `InvalidState("TARGET_ARCHIVED")`, mirroring whatever `update*` does for archived entities.

The same guard answers `CONFIRM` and `DELETE`.

**Resolved by owner, not by pointer.** I agree with your sketch:
- **Delete** `logoResourceId` from the League/Group/Organization **outputs and the create/update inputs**, the `logo_resource_id` columns (V1) and the entity, DTO and converter fields listed in §1.2.10.
- **Deviation from 0104 N7** (`design.md:1150`, "Inputs keep `logoResourceId`"). A writable pointer is an unvalidated reference to any resource (1.2.10). The owner-resolved model has one source of truth, which the partial unique index and the replace-on-confirm logic enforce. Under PATCH semantics the pointer would also need a third state for clearing; that goes away entirely.
- Logo lifecycle:
  - **set or replace** = `requestUpload(leagueLogo)` → PUT → `confirmUpload`. The server deletes the previous logo in the same transaction, with the S3 delete after commit.
  - **remove** = `deleteResource(logo.id)`. `deleteResource` consults the guard's `DELETE` for owner-scoped SINGLE purposes, so any current admin can remove a logo uploaded by another admin. Uploader-only applies otherwise.
  - Alternative: a `removeLeagueLogo(input: { leagueId })` mutation per entity, with `RemoveLeagueLogoResult = RemoveLeagueLogoResponse | LeagueNotFoundError | InsufficientLeagueRoleError`. That is more C1-idiomatic per domain, but it means 3 new mutations. I recommend the guarded `deleteResource`.
- **Create flow:** a league needs an id before it can have a logo. The client creates the entity first, then uploads. Product should confirm this.

**Read side** (`league` module, which may depend on `resource`; never the reverse):

```graphql
# league.graphqls / group.graphqls / organization.graphqls
"""Current logo. Null when no logo is set."""
logo: Resource

# Owner interface (lands with B7 / I5)
interface Owner implements Node {
  id: ID!
  name: String!
  slug: String!
  """Current logo. Null when no logo is set."""
  logo: Resource
}
```

| Addition | Rule followed | Deviation |
|---|---|---|
| `League/Group/Organization.logo: Resource` (nullable) | 0104 C5/N7 "object references, not FKs, on output types"; `SD` principles 1 and 8 (model the domain, no internal FKs); C6 "nullable … the doc states when they are null" | Replaces N7's "inputs keep `logoResourceId`" (above). |
| `Owner.logo: Resource` | C8 "`logo: Resource` joins the `Owner` interface in the PR that adds N7's logo"; `SD` principle 3 / `SD:77-100` "prefer interfaces when types share fields" | `Owner` does not exist on `main` yet (B7). Land it together with B7 or after it. |
| Resolver | `@BatchMapping(typeName = "League", field = "logo")` etc. in the league module (`RES:61-82`, best practice 2 "`@BatchMapping` for all non-paginated child fields"). Uses `HashMap`, not `Collectors.toMap`, because values may be null (backend CLAUDE.md). One query via a new `ResourceService.getCurrentByOwners(UploadPurpose, Collection<Long>) → Map<Long, ResourceMetadata>` (`WHERE purpose = ? AND owner_entity_id IN (?) AND resource_status = 'PERMANENT'`, at most one row per owner thanks to the unique index). Not the unbounded paging loop the profile-picture resolver uses. | — |
| Read gating | C4: `logo` only resolves under League/Group/Organization DTOs that were already read-gated, so it needs no extra check. Presigned GETs are 15-minute bearer links, which is acceptable. | — |

Also move `User.profilePicture` to `getCurrentByOwners(USER_PROFILE_PICTURE, …)`. With SINGLE cardinality this fixes 1.2.7, and the client's fire-and-forget delete (`W:components/profile/profile-avatar.tsx:122-130`) can go.

**Entity deletion.** If League/Group/Organization are ever hard-deleted, the owning service calls `resourceService.deleteAllForOwner(purpose, id)`. Today they archive (keep the logo). The resource module must not listen to league events, which would reverse the dependency.

---

## 5. Disagreements and risks

**Where I disagree with or refine your sketch**
1. The REST multipart / LOCAL path is not a real path. Delete it rather than building "parity" (§3.7).
2. File-type enforcement alone is not enough. The bigger hole is **target authorization**: game media has no authz at all (1.2.1), chat and game have no authz at request time (1.2.2), and confirm paths do not check context (1.2.3). These need fixing first and are independent of type policies.
3. Confirm-time sniffing without write-once is bypassable (1.2.4). `If-None-Match` (or quarantine+copy) is a required part of the design, not optional hardening.
4. "Latest PERMANENT image owned by the entity": prefer **"the only PERMANENT image"**, enforced by SINGLE cardinality plus a partial unique index. Pure "latest by id" leaves dead objects behind and can flip during concurrent confirms.
5. N7's "inputs keep `logoResourceId`" should be dropped (§4).
6. Presigned POST is the textbook size-range answer, but it does not fit here (no SDK v2 support, client rewrite). PUT with signed `Content-Length` + `If-None-Match` + confirm-time HeadObject gives equal or stronger guarantees.

**Risks**
- **SDK behavior unverified.** Whether `contentLength` and `ifNoneMatch` on `PutObjectRequest` become signed headers in `presignPutObject` (SDK BOM 2.41.23) is not confirmed. Write that unit test first. Fallbacks: size is enforced only at confirm; write-once falls back to quarantine+copy.
- **Browser and CORS.** Adding `If-None-Match` makes the PUT preflighted with an extra header, so bucket CORS must allow it. An idempotent client retry of a *successful* PUT will now get 412; the client should treat 412 as "already uploaded, proceed to confirm".
- **False rejects.** Some phone videos are labelled `video/quicktime` but are really MP4 (`ftyp` brand differences), and some JPEGs arrive as `image/jpg`. Normalize aliases (`image/jpg` → JPEG). Consider allowing MP4 ↔ QUICKTIME as one family. Monitor `CONTENT_MISMATCH` logs.
- **Polyglots.** Magic bytes accept a valid JPEG header with an HTML tail. This is mitigated by serving `image/jpeg` + `inline` from a cookie-less origin; only re-encoding removes it.
- **S3 calls inside DB transactions** at confirm (§3.5).
- **Breaking client contract** (the client is in the same workspace; no external consumers): `uploadUrl` non-null, new required headers, removed `InvalidUploadContextError`, removed `logoResourceId`. Sequence the client PRs per 0104 C10.
- **Emulators.** If LocalStack/MinIO is used locally, conditional-write support needs checking.

---

## 6. Open product decisions

1. **Size limits:**
   - profile 5 MB?
   - logos 2 MB?
   - game/chat images 10 MB and video 100 MB (current client values)?
   - Should chat video be lower than game video?
2. **Formats:**
   - **HEIC/HEIF**: iPhone default. Chromium/Firefox cannot display it, so accepting it implies server-side transcoding. iOS Safari usually transcodes to JPEG when `accept` excludes HEIC (to verify on device). Recommendation: do not accept it; rely on the browser conversion.
   - **GIF** for avatars and logos (animated)? Recommendation: yes for chat and game media, no for avatars and logos.
   - **SVG logos**: users will ask. Recommendation: no, unless rasterized server-side.
   - **AVIF**: probably later.
3. **Video for game media**: keep MP4/MOV/WebM? Is there a maximum duration (that needs a parser such as `mp4parser`, not just magic bytes)? Multipart upload above about 100 MB?
4. **Video in chat**: allowed today client-side. Keep it?
5. **Re-encode / EXIF strip**: strip GPS on profile pictures and logos now (cheap)? On game and chat photos? Full re-encode only when thumbnails arrive?
6. **Malware scanning**: only when documents (PDF etc.) become an upload type?
7. **Logo replace semantics**: should replacing delete the old object immediately, or keep history? Should logo removal be `deleteResource` or per-entity `remove*Logo`?
8. **Who may change a logo**: `league:update` (league admins + org admins via derived role) is assumed. Confirm that org admins should be able to change league logos.

---

## 7. Suggested PR breakdown

Backend PRs first. Each client PR follows after its backend PR is merged and pulled, per 0104 C10 and the local-only memory note.

| PR | Scope | Key tests |
|---|---|---|
| **U1: upload authz + context integrity** (security, small) | `createGameMediaForUpload` gets `authorizeCreateAction` + `validateGameStatusForMedia`. Purpose/context checks in `confirmUpload` / `confirmAndLinkResource` (CHAT + same room) / `confirmGameMediaUpload` (GAME). Map `NoSuchKeyException`. `@Argument @Valid` on `requestUpload`. Fix game-owner deletion of others' media via an internal unchecked `deleteForOwner` after the caller's own authz. | Integration: non-participant cannot add game media; USER resource rejected by sendChatMessage and confirmGameMediaUpload; chat resource from room A rejected in room B; owner can delete participant media. |
| **U2: upload policy + SPI + presign hardening** | `UploadPurpose`/`FileFormat`, `purpose` column (V1), `UploadTargetGuard` SPI with game/chat/self guards, request-time `InvalidInputError` codes, key without filename + sanitized display name, presign with `contentLength` + `ifNoneMatch`, `uploadHeaders`/`expiresAt`, remove `InvalidUploadContextError`, delete LOCAL storage. | Unit: presigned `signedHeaders()` contains `content-length`, `content-type`, `if-none-match`. Unit: every purpose has exactly one guard. Controller: each error code. Modulith verify. |
| **W-U2 (client)** | Send `uploadHeaders`, treat 412 as uploaded, map `InvalidInputError` codes to upload toasts, drop the LOCAL null-URL branches. | Vitest for `s3-upload.ts`; Playwright upload flows. |
| **U3: confirm-time verification + SINGLE cardinality + serving** | HeadObject size/type, ranged GET + `tika-core` sniff, delete-on-mismatch, `UploadRejectedError` in all three confirm unions, partial unique index + replace-on-confirm with after-commit S3 delete, `getCurrentByOwners` for `User.profilePicture`, presigned GET `response-content-type`/`-disposition`, converter by `FileFormat.category`. | Unit: sniff matrix (renamed HTML→.jpg, PNG-as-JPEG, MOV/MP4 brands, WebM vs MKV). Integration (S3 mocked at `S3StorageClient`): oversize, mismatch, NOT_UPLOADED retry, concurrent double confirm. |
| **W-U3 (client)** | Map `UploadRejectedError.reason`; remove fire-and-forget old-avatar delete. | — |
| **U4: logos** (with or after B7 / N7) | Logo purposes + league/group/org guards, `deleteResource` guard path, `League/Group/Organization.logo` + `Owner.logo` `@BatchMapping`, drop `logoResourceId` inputs, outputs and columns. | Integration: admin sets/replaces/removes; non-admin `UploadNotPermittedError`; non-member of group gets `UploadTargetNotFoundError`; PDF rejected; second admin can replace the first admin's logo. SDL snapshot. |
| **W-U4 (client)** | Logo upload UI; select `logo { ... on ImageResource { downloadUrl } }`. | — |
| **Later** | EXIF strip for SINGLE-purpose JPEGs; bucket policy/CORS/lifecycle (when deployed); quarantine prefix + GuardDuty when documents arrive; thumbnails/re-encode pipeline; update graphql-best-practice `references/schema-design.md` / `resolvers.md` with C1/C2/C9 (gap noted in §3.9). | — |
