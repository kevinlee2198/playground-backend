# 0105 Backend U3 + Client W-U3: Write-Once Upload, Confirm-Time Verification and Serving Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make every presigned PUT write-once and exact-size, verify the stored bytes before anything becomes PERMANENT, keep one current avatar per user, and serve files with the verified type. W-U3 then sends the server's upload headers and shows the new confirm-time errors.

**Architecture:**
- The presigned PUT signs `Content-Type`, `Content-Length` and `If-None-Match: *`. `requestUpload` returns the headers the browser must send as `uploadHeaders`, so the server, not `file.type`, decides the `Content-Type`. That makes MIME normalization and aliases safe (U2 D5).
- `UploadVerifier` (resource module) runs inside the existing confirm transactions, after every authorization check: HEAD → ETag-bound 8 KiB ranged GET → `FormatSniffer` (hand-rolled, magic bytes only, D3 amended). Each S3 call inside the row lock has its own short per-request budget. A mismatch deletes the object and throws `UploadRejectedException`. The three confirm paths map it to `UploadRejectedError`.
- Single purposes (profile picture, logos) replace on confirm under a per-owner advisory lock, with a partial unique index as the backstop. `User.profilePicture` reads the one current row.
- Presigned GETs override `Content-Type` and `Content-Disposition` from the verified row. Stale cleanup skips locked rows and keeps rows whose object delete failed.

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL, Spring Modulith 2.0.3, Spring Data JPA / Hibernate 7, PostgreSQL 18, Flyway (V1 edited in place), Cerbos 0.50, AWS SDK v2 BOM 2.41.23 (S3 mocked in integration tests), JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec:** `.claudedoc/0105-upload-hardening/design-review.md` is authoritative: §4.1, §4.4–§4.6, §4.8, and §5 row U3. `plan-U2.md` "Later PRs" (U3, W-U3) and its D1, D3 and D5 correct the review: W-U3 no longer aligns limits, and normalization arrives with `uploadHeaders`. `research.md` §2, §3.4–§3.6 and §5 are background. The U2 follow-ups are folded in as D6, D7, D8 and D10. The plan reviews `u3-plan-db-review.md` (DB-*) and `u3-plan-design-review.md` (DS-*) are applied throughout; "Rulings" lists what was not taken, and why. Line numbers are backend `main` @ `3662541e` and client `main` @ `5a56f1d`. Locate code by name if a range has moved.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `W:` = client repo root `/home/kevinlee/workspace/playground/playground-web-client/`.

**Skill citations:** `GQL` = `.claude/skills/graphql-best-practice/SKILL.md`; `SD`/`RES` = its `references/schema-design.md`/`resolvers.md`; `PG` = `postgres-patterns`; `JPA` = `jpa-patterns`; `SEC-B` = `springboot-security`; `VER` = `springboot-verification`; `TDD` = `springboot-test-driven-development`. `DB-R` = `.claude/agents/database-reviewer.md`. `C1`–`C12` = `.claudedoc/0104-api-client-alignment/design.md` §2.

## Global Constraints

- **Branches:** backend `0105-upload-hardening/u3-write-once`, based on `main` @ `3662541e` (U2 merged). Client `0105-upload-hardening/w-u3-write-once`, based on client `main` @ `5a56f1d` (W-U2 merged).
- **Binding product decisions (do not reopen):**
  - Formats: JPEG/PNG/WebP everywhere; GIF for game and chat only; no SVG; no HEIC; video MP4/MOV/WebM for game and chat.
  - Limits: profile picture 5 MiB, logo 2 MiB, image 10 MiB, video 100 MiB.
  - EXIF stripping is a later PR.
- **Lockstep merge.** Once U3 merges, the unmodified client's PUT is refused (D17). U3 and W-U3 merge back to back, in the order in W-U3 "Merge order".
- **Transactions (S11).** Verification runs inside each confirm path's existing service transaction, through `verifyAndPromote` (`Propagation.MANDATORY`), after that path's authorization and lifecycle checks. Typed exceptions leave the transaction, roll it back, and are caught in the controller. Nothing inside a transaction catches `UploadRejectedException`.
- **Isolation.** Every transaction runs at the PostgreSQL default, READ COMMITTED, and nothing in `src/main` sets an isolation level today. D7 depends on it, so nothing in U3 may raise it.
- **S3 budgets (D6).** Every S3 call made while a `resource_metadata` row lock is held carries a per-request `overrideConfiguration` budget whose worst-case sum is below the 10 s `lock_timeout`. No client-wide timeout is set.
- **No Cerbos edit; no `allowedDependencies` edit.** `git diff main -- cerbos/policies` and the three `package-info.java` files stay empty. `UploadRejectedException` lives in `resource.service`, which core and notification already allow (D11).
- **No new dependency** (amended during Task 3, see D3). No `testcontainers-minio` (D2).
- **Scope fence (U4 or later, do not start):**
  - logo context arms and guards, removing the `isLogo` startup exemption, `TARGET_ARCHIVED`, `logoResourceId`
  - `UploadTargetNotFoundError` or `UploadNotPermittedError` on `ConfirmUploadResult` / `DeleteResourceResult` (U2 D6)
  - EXIF stripping, bucket CORS or policy, the quarantine prefix, an animation rule for avatars (PO-U3-5)
  - an app-wide mapping for `PessimisticLockingFailureException` (D6)
  - deleting `getGameMedia` / `getResourcesByOwner`, or the chat-media resource on soft delete
- **Logging.** Never log keys, URLs, filenames or header values.
  - A rejection logs once at WARN: `log.warn("upload_rejected resourceId={} purpose={} reason={} declared={} detected={}", ...)`. `declared` and `detected` are `FileFormat` names, or `UNRECOGNIZED`.
  - A failed S3 delete keeps the existing shape: `orphaned_object resourceId={} reason={}` (exception simple name).
  - Cleanup per-key failures: `stale_object_delete_failed count={} codes={}` (`S3Error.code()` values, D10).
- **Test conventions:** as `plan-U2.md`.
  - Unit tests: `MockitoAnnotations.openMocks(this)`, manual constructor injection, `@Nested`, AssertJ.
  - Controller tests extend `T:common/graphql/AbstractGraphQlTest`.
  - Integration tests extend `T:integration/AbstractIntegrationTest`, which uses real Cerbos and PostGIS. `S3Client` and `S3Presigner` are `@MockitoBean`s (`AbstractIntegrationTest.java:100-106`), reset per test.
  - Repository tests extend `T:common/repository/AbstractDataJpaTest`.
- **Every test ends in an assertion, and every new test fails first.** For "does not throw", use `assertThatCode(...).doesNotThrowAnyException()`. A test that already passes on `main` is labelled a *guard* in its Step 2 (DS-I5).
- **Tests first.** Write each task's tests, run them, and watch the new ones fail for the stated reason.
- **Backend `CLAUDE.md` rules:**
  - `@Autowired` on bean constructors; one SLF4J logger per class.
  - No `import *` and no inline FQNs.
  - No `@Query` where a derived query works. The advisory lock is the one native query (D7).
  - Schema changes go in V1.
  - Use the Edit/Write tools for file changes.
- **Git:** stage explicit file paths (no `git add -A`, no directory adds). No `git stash`. One commit per task. Subject style `feat(resource): …`.
  - Commit with `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
  - PR bodies end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)` and never link `.claudedoc` files.
- **Client `CLAUDE.md` rules:**
  - W-U3 implementers first load `vercel-react-best-practices`, `web-design-guidelines` and `json-to-graphql-query-guidelines`.
  - All copy goes in `messages/en.json`.
  - Capture test output to a file and read it; do not re-run to grep.

## Decisions

**D1: The signed-headers unit test is Task 1 and gates the PR** (review §4.6, §5 "first commit"). It uses a real `S3Presigner` and no network. The SDK source makes the primary outcome likely (DS-I4): `PutObjectRequestMarshaller` binds `Content-Length` and `If-None-Match` as headers, and the SigV4 ignore list excludes neither.

Expected result: `X-Amz-SignedHeaders` is exactly `content-length;content-type;host;if-none-match`, and the query parameter names are exactly the six SigV4 ones (DS-M4). Each other outcome has a fixed branch:
- **`if-none-match` not signed: stop.** Write-once would then need the quarantine prefix (review §4.7), which is a different design. Report back before Task 2.
- **A body-derived signed header or query parameter** (`x-amz-checksum-*`, `x-amz-sdk-checksum-algorithm`, `content-md5`, or an `x-amz-content-sha256` other than `UNSIGNED-PAYLOAD`): **stop.** A browser cannot compute it.
- **Any other extra signed header: continue.** D15 forwards it through `uploadHeaders`. Name it in the PR, and add it to the bucket-CORS item in Later.
- **`content-length` not signed: continue on the fallback ("D1-F").** Every task names its D1-F edit:
  - Task 1 rewrites the gate assertion to the observed set, with a comment citing D1.
  - Task 2 rewords the `uploadHeaders` doc, because size is then checked at confirm.
  - Task 5 adds `SIZE_MISMATCH` to the Java enum and the SDL, and the HEAD size check throws it.
  - W2 adds `SIZE_MISMATCH` to its type and maps it to the `contentMismatch` copy.
  - Task 9's PR quantifies the exposure: one URL can store up to S3's 5 GB single-PUT limit, and under the U2 limiter (200 URLs per hour) that is up to about 1 TB per user per hour, kept until the nightly cleanup. Later gains "move to a presigned POST with `content-length-range`".

Cost if this were skipped: the integration tests mock `S3Presigner`, so nothing else would notice a presign that silently drops a header.

**D2: No MinIO Testcontainers test in U3.** The review marks that layer optional, to be skipped rather than faked when support is unverified. Four reasons:
1. MinIO Community Edition is in maintenance mode, ships source only, and stopped publishing Docker images in late 2025. A pinned image would be unmaintained.
2. MinIO issue #19442 reports a failed `If-None-Match` on a write answering 304, where S3 answers 412. Passing against MinIO would prove MinIO's behaviour, not S3's.
3. Whether MinIO evaluates conditional headers on presigned PUTs is unverified.
4. It adds a test dependency, an image pull and about 5–10 s of container start.

The guarantees come from the signature (D1) plus AWS's documented enforcement. One manual check against real S3 joins "Later" for when anything is deployed. Cost if wrong: S3 might fail to enforce a signed `If-None-Match`, a gap no local test can catch. The `s3:if-none-match` bucket-policy condition (Later) closes it independently.

**D3 (amended during Task 3, 2026-11-07): the sniffer is hand-rolled for the seven allowed formats, and Tika is dropped.** The stop gate fired: magic-only tika-core 3.3.3 reports `isom` MP4 as `video/quicktime`, and WebM as `application/x-matroska`. The rules are in `.superpowers/sdd/plan-U3/task-3-ruling.md`; the text below is the original decision, kept for the record.

**D3 (original): Sniff with `org.apache.tika:tika-core:3.3.3` (Apache-2.0), behind `FormatSniffer`.**
- **Detection is magic bytes only.** Use `MimeTypes.getDefaultMimeTypes().detect(stream, new Metadata())` with no resource name (review §4.4, research §2).
- **Why 3.3.3 rather than 4.x:**
  - The review specifies the 3.x `detect(InputStream, Metadata)` API. 4.x changed it to `detect(TikaInputStream, Metadata, ParseContext)` (`tika-core` 4.1.0 `Detector.java`).
  - 4.x `tika-core` adds `commonmark` dependencies.
  - 4.2.0 (2026-10-25) is too new to adopt.
  - The Tika site says the 3.3.x line "remains supported and continues to receive bug fixes".
- **Spring Boot 4 compatibility.** 3.3.3 (released 2026-10-09) depends only on `slf4j-api` and `commons-io`, has no Spring coupling, needs Java 11+, and runs on 25.
- **Fit is tested, not assumed (DS-I2).** Task 3 stops, as D1 does, if Tika cannot recognise a mainstream format: JPEG, PNG, APNG, GIF, WebP, MP4 `isom`/`mp42`/`M4V`, MOV `qt`, WebM. A miss there means the library does not fit, which is an engineering decision, not a PO default.
- **Cost if wrong:** a later move to 4.x touches only `FormatSniffer`.

**D4: Acceptance rule (review §4.5).** Accept when three things hold:
1. `FormatSniffer` recognises the bytes as a `FileFormat`.
2. The purpose allows that format.
3. Its category equals the declared format's category.

Then store and serve the **detected** format. A PNG declared as JPEG is accepted and stored as PNG (PO-U3-2), and MOV ↔ MP4 falls out the same way. The category rule is what keeps the per-category limits honest: an image declared as a 100 MiB video would otherwise bypass the 10 MiB image limit. The stored `Content-Type` from HEAD is not compared: it is signed, and serving overrides it (D13). When the detected format differs from the declared one, the stored display `filename` takes the detected extension (D13).

**D5: Rejection reasons are `NOT_UPLOADED` and `CONTENT_MISMATCH`** (review §3.2 trims the enum; `SIZE_MISMATCH` only on D1-F).
- `NOT_UPLOADED` deletes nothing, and the row stays REQUESTED, so the same URL can still be PUT while it is valid.
- `CONTENT_MISMATCH` deletes the object synchronously before throwing, and the rollback keeps the row REQUESTED (review §4.1.4). A failed delete logs `orphaned_object` and still rejects.
- An impossible state (HEAD size ≠ declared size while `Content-Length` is signed) is logged and treated as `CONTENT_MISMATCH`.
- The client re-requests after a mismatch rather than re-PUTting. A different file almost never has the signed size.
- **Not data:** an S3 timeout, 403 or 5xx during verification is a server fault, so it is a top-level `INTERNAL_ERROR` (C1/C2). The row stays REQUESTED, so the confirm can be retried.

**D6: S3 I/O stays inside the confirm transaction and row lock, after every check, under per-request budgets.** This answers the U2 follow-up on the stranger's lock, and applies DB-I1 and DS-I3. `S3StorageClient` holds three budgets, applied with `<Request>.builder().overrideConfiguration(o -> o.apiCallAttemptTimeout(…).apiCallTimeout(…))`. No client-wide override is set.

| Budget | Attempt | Call | Calls | Why |
|---|---|---|---|---|
| `CONFIRM` | 1 s | 2 s | `head`, `readPrefix`, `deleteRejectedObject` | They run while the pending row is locked. At most 3 calls × 2 s = 6 s, under `lock_timeout` 10 s |
| `AFTER_COMMIT` | 2 s | 5 s | `deleteObject` (after-commit deletes for replace, `deleteResource`, `deleteForOwningModule`) | No lock is held, but it runs on the request thread and holds the pooled connection until it returns |
| `CLEANUP` | 5 s | 8 s | `deleteObjects` (≤ 1,000 keys) | The cleanup holds its batch's row locks during the call. 8 s keeps a confirm waiting on one batch below `lock_timeout` |

**Who can hold the pending row lock, and how long:**
- A stranger's confirm fails the uploader check, or the game or room check before it, and never reaches S3. A stranger holds the lock for milliseconds, as in U2 (`lockPendingUpload` locks before its uploader check, `ResourceServiceImpl.java:141-143` vs `:151-166`).
- The uploader's confirm holds it for its S3 calls: at most 4 s when accepting (HEAD + GET) and 6 s when rejecting (+ the delete).
- The nightly cleanup holds its batch's locks while S3 deletes the batch (≤ 8 s per batch).

**Who waits on it:**
- the uploader's own double-submit, which then gets `ResourceNotFoundError`
- a stranger's probe, which then gets not-found; the wait is at most 6 s, so it cannot reach `lock_timeout`
- `deleteResource` on the uploader's own REQUESTED profile-picture row (`findById` has no status filter, `ResourceServiceImpl.java:197`), which then deletes it
- not the nightly cleanup: it now uses `SKIP LOCKED` (D18), so it never waits on a confirm

**What a waiter that hits `lock_timeout` sees: a top-level `INTERNAL_ERROR`, and that is justified.**
1. Under these budgets no S3 path can produce it: every confirm-side hold is at most 6 s.
2. One residual remains. A cleanup run is one transaction, so locks from its earlier batches stay held until the whole run commits. A confirm of a row older than 60 min, made during the 02:00 run, can wait for longer than 10 s. That row is stale and about to be deleted, so the request is already a failure.
3. Otherwise a `lock_timeout` means the database is unhealthy, a server fault that C1/C2 keep top-level.
4. The same behaviour already applies to every game-row lock since 0106 (`GraphQLExceptionAdvice` has no handler, `:29-128`). A retryable classification belongs in an app-wide change (Later), not an upload-only one.

**Accepted residuals:**
- A stranger probing an id that is mid-confirm waits up to about 6 s before not-found. That reveals a confirm is in flight for a sequential id.
- In an S3 brownout, each confirm holds a DB connection for up to 6 s, and up to 9 s on an avatar replace (4 s in the lock plus the 5 s after-commit delete). With the shared Hikari default of 10 connections and virtual threads, sustained confirms above about 1–1.5 per second starve **every** DB-backed request in the app, not only confirms. They wait out `connectionTimeout` (30 s) and fail. A bulkhead around confirm verification, or two-phase confirm, is in Later.

**Why not two phases:** verifying outside the transaction would mean each owning module re-runs its checks and re-locks. It would also open a gap in which the cleanup deletes the object and rolls back. DB-I1 agrees with deferring it while nothing is deployed.

**Cost if wrong:** a `CONFIRM` budget too tight for a healthy S3 turns slow confirms into retryable `INTERNAL_ERROR`s, which shows in logs as `ApiCallTimeoutException`. The fix is a constant change.

**D7: SINGLE replace (review §4.1.5)** runs in `verifyAndPromote` when `pending.getPurpose().single()`. The order is fixed:
1. Verify (S3 I/O, D6).
2. `owner` = the **final** owner id: `linkOwnerEntityId != null ? linkOwnerEntityId : pending.getOwnerEntityId()` (DB-I2.3). The index is on the final `owner_entity_id`.
3. `lockOwnerSlot(purpose.slotKey(owner))`, i.e. `pg_advisory_xact_lock(hashtextextended('<PURPOSE>:<owner>', 0))`.
4. Load the owner's PERMANENT rows of that purpose.
5. `deleteAllInBatch` them **before** `pending` is mutated.
6. Register an after-commit `deleteObject` for each old key.
7. Promote `pending`.

Why each part:
- **READ COMMITTED is load-bearing (DB-I2.1).** The second replacer sees the first's committed promote only because its read after the lock takes a fresh snapshot. Under REPEATABLE READ the same sequence fails with a serialization error (verified by DB on PG 18.6). The `lockOwnerSlot` Javadoc says so.
- **`lockOwnerSlot` is `@Transactional(propagation = MANDATORY)` (DB-I2.2).** Called outside a transaction, a repository method would run in its own transaction and release the lock at once, a silent no-op.
- **The advisory lock** serializes the empty case, where two first avatars have no row to lock. It is module-agnostic, which matters for logos in U4. The key is built in Java (`UploadPurpose.slotKey`) and bound as one parameter (DB-M5). It uses the single-bigint advisory key space, whose only other user is Flyway's startup lock. A collision only adds waiting.
- **The early bulk delete** avoids Hibernate flushing the promote's UPDATE before a queued DELETE, which would trip the unique index (verified by DB). **Do not replace `deleteAllInBatch` with `deleteAll`, `delete` or a derived `deleteBy…`.** Those queue per-entity DELETEs, which flush after the UPDATE. The JPQL bulk delete auto-flushes, so `pending` must still be REQUESTED at that moment.
- **Lock order** is pending row → owner slot → old rows. No path takes a slot and then a pending row, so there is no deadlock.
- **Why not "let the loser fail"** (review §4.1.5b): a double-click or two-tab change would surface as a top-level BAD_REQUEST at commit.

Accepted residuals:
- **Remove during replace (DB-M6, DS-M5).** "Remove photo" (`deleteResource`, which takes no slot) racing a replace that already bulk-deleted the same row affects 0 rows, and Hibernate's row-count check gives a top-level error. The end state is correct: the new picture stays. U4, which routes logo removal through `deleteResource`, takes the slot first (Later).
- **The first replacer's response is briefly stale (DB-Q1).** Of two concurrent replacers, both get `ConfirmUploadResponse`. The first one's response names a row that the second deletes milliseconds later, so its client may briefly show a URL that then 404s. The next read is correct.

**D8: Partial unique index `resource_metadata_single_current_uidx`** on `(purpose, owner_entity_id) WHERE resource_status = 'PERMANENT' AND purpose IN (<the single purposes>)` (review §4.8). The exact SQL is in Task 6.
- A repository test pins the predicate to `UploadPurpose.single()`, asserting the index's name so that the key constraint cannot satisfy it (DB-M4).
- `secondPermanentProfilePicture_sameOwner_isAllowedUntilU3` (`ResourceMetadataRepositoryTest.java:143`) is deleted (U2 D3).
- No `@Index` is added on the entity: JPA cannot express the `WHERE`, and `ddl-auto: validate` ignores indexes.

**D9: `User.profilePicture` reads through a new `ResourceService.getCurrentByOwners(UploadPurpose, Collection<Long>) → Map<Long, ResourceMetadata>`** (review §5 U3, research §4).
- It accepts single purposes only and throws `IllegalArgumentException` otherwise.
- An empty id collection returns `Map.of()` without a query.
- It uses a `List` derived finder and a `HashMap`, which is safe because the index guarantees one row per owner.
- `ResourceController.fetchResourcesByOwners` (`:163-183`) and the interim `getLast()` (`:148`) go, because the profile resolver is their only caller.
- `ChatMessageController`'s own loop is untouched.
- The DB review's `EXPLAIN` shows both the custom and the generic plan use an index, so no new index is needed (DB-Q4).

**D10: `deleteObjects` reports per-key failures, and cleanup keeps those rows.** The follow-up's premise does not hold for the avatar replace: it uses the single-key `deleteObject` after commit (`ResourceServiceImpl.java:229-246`). The batch call is only used by `cleanupStaleResources`. There, an ignored per-key error (`S3StorageClient.java:91-103`) deletes the row and orphans the object forever. U3 fixes it:
- `deleteObjects` returns the failed keys and their error codes (`DeleteOutcome`).
- Cleanup deletes only the rows whose objects went.
- It logs `stale_object_delete_failed count={} codes={}`, the distinct `S3Error.code()` values (DB-M3).
- **Retry and growth.** Kept rows retry the next night. Keyset paging advances past them, so a run never loops. A persistent failure, such as a bucket policy or object lock, keeps every row and re-sends it nightly. The set then grows in the DB, where it is visible, rather than hidden in S3.
- **A kept row stays confirmable by its uploader.** Confirm has no age check, and the bytes are re-verified, so that is acceptable.
- **Accepted residual (DB-M8):** a failed after-commit delete of a replaced avatar, or of a `deleteResource` row, is a permanent orphan, because its row is gone and no job will find it. It is logged (`orphaned_object`). A `DELETING` tombstone swept by this retry is in Later.

**D11: Placement.**
- `UploadRejectedException` goes in `resource.service`, a named interface core and notification already allow. It does not go in `resource.service.exception`: that is a sub-package and not its own named interface, and core and notification import nothing from it today.
- `UploadRejectionReason` goes in `resource.domain`.
- `UploadRejectedError` (DTO) goes in `resource.controller.dto.error` (`dto.error`, already allowed).

`ModularityTests` proves the placement.

**D12: MIME normalization and aliases (U2 D5).**
- `FileFormat.fromMime` strips parameters, trims, lowercases (`Locale.ROOT`), and maps `image/jpg` → JPEG and `video/x-m4v` → MP4.
- It is safe now because the PUT's `Content-Type` comes from `uploadHeaders`, which always carry the canonical type.
- W1 adds `video/x-m4v` to the client's accepted video types. Browsers report `.m4v` that way, so without it the alias would be unreachable from the one client.

**D13: Serving, and the stored filename.**
- The presigned GET sets `responseContentType` to the stored (detected) `mime_type`.
- It sets `responseContentDisposition` to `ContentDispositions.inline(filename)`. That is always `inline`, because every `FileFormat` is IMAGE or VIDEO (research §3.6). The header value is RFC 6266 / RFC 8187 encoded, with the name capped at 150 UTF-8 bytes (DS-M8). The algorithm is in Task 7.
- **The stored name follows the detected format (DS-M7).** When verification detects a format other than the declared one, confirm rewrites the stored display `filename`'s extension to the detected one (`UploadFilenameSanitizer.withExtension`). A PNG uploaded as `photo.jpg` is then `photo.png` in both `Resource.filename` and the download. `ContentDispositions` only encodes.

**D14: Classify by `FileFormat.category`, in two places:**
- `ResourceMetadataToResourceGraphQLDto` (`:14`): IMAGE → `ImageResource`; anything else, including an unparseable type, → `FileResource`.
- `GameMediaServiceImpl.determineMediaTypeFromMime` (`:416-424`): VIDEO → `VIDEO`, IMAGE → `IMAGE`, and an unparseable type throws `IllegalStateException`. After U3, a confirmed row always holds a canonical type.

**D15: `uploadHeaders` is derived from `PresignedPutObjectRequest.signedHeaders()`, minus `host` and `content-length`** (browser-forbidden). Names stay lowercase as signed (DS verified that `signedHeaders()` keys come from the lowercased `X-Amz-SignedHeaders`), entries are sorted by name, and multi-values are joined with `,`. `expiresAt` is not added (review §3.3).

**D16: `Resource.size` becomes measured.** It is set from the HEAD `contentLength` at confirm, and the SDL doc (`G:resource.graphqls:23-26`) says so. `mimeType` is documented as the verified type.

**D17: Lockstep merge, avoidable only by a two-step flip that is not worth it while nothing is deployed (DS-M10).**
- Once `If-None-Match` is signed, any PUT without it fails SigV4 (403), so the pre-U3 client breaks the moment U3 merges.
- A W-U3 client cannot merge first: it selects `uploadHeaders`, which the pre-U3 schema rejects.
- A two-step flip would avoid the window: ship `uploadHeaders` and `UploadRejectedError` additively, then W-U3, then turn signing on. That is three PRs to remove a local-only window of minutes. W-U3 "Merge order" keeps the window short.

**D18: Stale cleanup locks with `SKIP LOCKED` (DB-M1, `DB-R` "SKIP LOCKED for queues").**
- `findWithLockByResourceStatusAndCreatedDateBefore` gains `@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))`, which Hibernate renders as `for no key update skip locked`. The value is -2 (SKIP LOCKED), not the forbidden 0/NOWAIT.
- A row held by a confirm is skipped. It is either promoted, or still REQUESTED and picked up the next night.
- The cleanup never waits on a confirm and never fails the night's run on `lock_timeout`.
- The U2 property still holds: a promoted row is never deleted, because a skipped row is not touched.
- The DB review verified on PG 18 that the plan is unchanged (`Limit → LockRows → Index Scan`).

## Product-owner decisions needed

**Answered 2026-11-07: every recommended default below is accepted, including PO-U3-5 (accept animated WebP/APNG avatars).** The tasks implement these defaults.

| # | Decision | Recommended default | What each answer costs | Where it lives |
|---|---|---|---|---|
| PO-U3-1 | What the user sees for each `UploadRejectedError.reason` | The copy table in Task W2: NOT_UPLOADED "…didn't finish uploading. Try again."; CONTENT_MISMATCH "…isn't a valid image or video file" (avatars: "…JPEG, PNG, or WebP image") | Copy only. NOT_UPLOADED is nearly unreachable from the shipped flow, because a 2xx or 412 always precedes confirm | `W:messages/en.json` (Task W2) |
| PO-U3-2 | Bytes of a different allowed format of the same kind (PNG named `.jpg`, MOV labelled MP4) | **Accept, and store and serve the detected format.** The stored and downloaded filename take the detected extension (D4, D13) | **Accept:** nothing extra. **Reject:** renamed files, and phone videos whose brand disagrees with their label, become CONTENT_MISMATCH | `UploadVerifier` (Task 4), `verifyAndPromote` (Task 5) |
| PO-U3-3 | Rare real-file variants the sniffer's tables do not recognise, e.g. 3GP-only brands or a legacy QuickTime whose first atom is `free`/`skip`. A miss on a mainstream format stops Task 3 instead (D3) | **Reject them as CONTENT_MISMATCH**, list them in the PR, and watch the `upload_rejected` logs | **Reject:** a rare false reject. **Accept:** a table entry in `FormatSniffer` | Task 3 |
| PO-U3-4 | Replacing an avatar deletes the previous one at confirm, with no history or undo. Of two concurrent changes, the later commit wins (D7) | **Yes** (research §6.7) | **Yes:** no history. **Keep history:** a new status, a retention rule and a UI, which is a separate feature | Task 6 |
| PO-U3-5 | Animated avatars. Animated WebP and APNG are still JPEG/PNG/WebP, so they pass the "no GIF for profile pictures" rule, and U3 accepts them (U4 logos likewise) | **Accept them**, and say so in the PR | **Accept:** no work, but animated avatars play everywhere an avatar shows (feeds, chat lists, participant lists) and use more of the 5 MiB. **Reject:** a later PR adds an animation check for single purposes (the WebP `VP8X` ANIM flag, and an APNG `acTL` chunk before `IDAT`, both inside the 8 KiB window). That is about 30 lines plus fixtures, new CONTENT_MISMATCH copy, and a client hint | none in U3 |

## Verified facts (at `3662541e` / client `5a56f1d`)

| Claim | Status | Evidence |
|---|---|---|
| The presign signs `Content-Type` only | Holds | `J:resource/service/S3StorageClient.java:35-48` |
| SDK 2.41.23 has the members U3 needs | Yes: `PutObjectRequest.contentLength()`, `ifNoneMatch()`; `GetObjectRequest.range()`, `ifMatch()`, `responseContentType()`, `responseContentDisposition()`; `DeleteObjectsResponse.errors()`; per-request `overrideConfiguration(apiCallTimeout, apiCallAttemptTimeout)` | `s3-2.41.23-sources.jar` in the Gradle cache |
| SDK 2.41.23 should sign both new headers and add no checksum | Likely: the marshaller binds them as headers; the SigV4 ignore list excludes neither; the presigner drops `x-amz-content-sha256`; the S3 auth scheme sets no checksum algorithm | DS review, from `s3-` and `http-auth-aws-2.41.23-sources.jar` |
| The presigned GET has no response overrides | Holds | `S3StorageClient.java:50-62` |
| Confirm only checks existence, and a missing object answers `ResourceNotFoundError` | Holds | `ResourceServiceImpl.java:170-182`; `objectExists` `S3StorageClient.java:69-82` |
| All three confirm paths share `lockPendingUpload` + `verifyAndPromote`, and S3 runs after every check | Holds | generic `ResourceServiceImpl.java:128-135`; game `J:core/service/impl/GameMediaServiceImpl.java:157-178` (no game row lock); chat `J:notification/service/impl/ChatMessageServiceImpl.java:203-255` |
| The confirm row lock is taken before the uploader check | Holds | `ResourceServiceImpl.java:141-143`, then `:151-166` |
| `deleteObjects` ignores per-key errors; replace-style deletes use single `deleteObject` | Holds | `S3StorageClient.java:91-103`; `ResourceServiceImpl.java:229-246, 340-343` |
| Cleanup runs nightly on rows over 60 min old, as one transaction; timing is unchanged by U3 | Holds (was PO-U3-3; DS-M12) | `QuartzConfiguration.java:36` (`0 0 2 * * ?`); `StaleResourceCleanupJob.java:30` (4 × 15-min presign); `ResourceServiceImpl.java:274-299` |
| `User.profilePicture` is the interim newest-by-id | Holds | `ResourceController.java:138-151` |
| No partial unique index, and a test pins two PERMANENT avatars as legal | Holds | `V1:1029-1053`; `T:resource/repository/ResourceMetadataRepositoryTest.java:143` |
| The D7 sequence, the advisory SQL and the index behave as planned on PG 18 | Verified by DB on 18.6: one PERMANENT row under READ COMMITTED; a serialization error under REPEATABLE READ; UPDATE-before-DELETE trips the index; the advisory waiter honours `lock_timeout` (55P03); `pg_blocking_pids` names the holder | `u3-plan-db-review.md` "Verified" |
| Converter and game media classify by MIME prefix | Holds | `ResourceMetadataToResourceGraphQLDto.java:14`; `GameMediaServiceImpl.java:416-424` |
| `fromMime` matches exactly, and a test pins the rejections U3 reverses | Holds | `J:resource/domain/FileFormat.java:44-48`; `T:resource/domain/UploadPolicyTest.java:41-53` |
| Confirm unions lack an upload-rejection member | Holds | `G:resource.graphqls:178`; `G:game-media.graphqls:382`; `G:chat.graphqls:425` |
| Core and notification may import `resource.service`, `resource.domain` and `resource.controller.dto.error`, but nothing from `resource.service.exception` | Holds | `J:core/package-info.java`, `J:notification/package-info.java`; grep of their imports |
| `GraphQLExceptionAdvice` has no handler for lock timeouts | Holds | `J:configuration/api/exception/GraphQLExceptionAdvice.java:29-128` |
| No local S3 or bucket config, so integration tests mock both S3 beans | Holds | `compose-local.yaml`, `compose-dev.yaml`; `AbstractIntegrationTest.java:100-106` |
| The integration stubs return a `PresignedPutObjectRequest` mock with only `url()` stubbed | Holds. Task 1 adds `signedHeaders()` | `T:integration/UploadTestFixtures.java:41-50` |
| Three tests pin "missing object → `ResourceNotFoundError`" | Holds; they move to `NOT_UPLOADED` in Task 5 | `ResourceConfirmIntegrationTest.java:130`, `GameMediaUploadIntegrationTest.java:218`, `ChatMediaUploadIntegrationTest.java:183` |
| Unit tests pin `objectExists` and `deleteAll(batch)` | Holds; migrated in Tasks 5 and 8 | `ResourceServiceImplConfirmTest.java:172-224` (including `:217`, `:224`); `ResourceServiceImplDeleteTest.java:215-229` |
| The cleanup race test waits for the cleanup to block | Holds; rewritten for D18 | `StaleResourceCleanupIntegrationTest.java:84-123, 141-150` |
| The avatar replace test drives the client's delete-after-confirm | Holds; rewritten in Task 6 | `ResourceConfirmIntegrationTest.java:171-188` |
| `presignDuration` has no default, so a real presigner in a unit test must set it | Holds | `J:configuration/ResourceStorageProperties.java:15` |
| Hikari pool size is the default (10); `lock_timeout` is 10 s; virtual threads on | Holds | `application.yaml:9-12` |
| Tika versions and Tika 4 API | 3.3.3 released 2026-10-09; 4.1.0 2026-09-26; 4.2.0 2026-10-25. 4.x `Detector.detect(TikaInputStream, Metadata, ParseContext)` | Maven Central listing; `apache/tika@4.1.0 tika-core/.../Detector.java`; tika.apache.org |
| Client PUT sends `Content-Type: file.type` only | Holds | `W:src/lib/s3-upload.ts:10-16` |
| Client selects no `uploadHeaders` and no rejection reason | Holds | `W:src/app/[locale]/upload/actions.ts:63, 146-149, 182-188`; `W:src/app/[locale]/chat/actions.ts:450` |
| Client deletes the old avatar after confirm, fire-and-forget | Holds | `W:src/components/profile/profile-avatar.tsx:128-136` |
| The client's Playwright PUT is intercepted same-origin and asserts `content-type` | Holds | `W:tests/fixtures/mock-data/chat.ts:179-189`; `W:tests/pages/chat.spec.ts:185-193, 219-221` |

## Review Focus

These inputs are implied by the spec, but none of its listed tests exercise them. Most likely to bite first:

1. **A phone video whose container brand disagrees with its label, or an animated PNG.** Examples: an iPhone `.mov` with an `isom` brand, an Android `.mp4`, an `.m4v` reported as `video/x-m4v`, or an APNG. Expect it accepted and stored as the detected format. Tests: the mainstream `FormatSnifferTest` rows (Task 3), `movBytesDeclaredMp4_createsVideoMedia_storedAsQuicktime` (Task 5), and W1's `accepts video/x-m4v`.
2. **A retried PUT after the first one already stored the bytes** (flaky network, double submit). Expect S3 to answer 412 and the client to confirm normally. Test: `s3-upload.test.ts` "treats 412 as uploaded" (Task W1).
3. **Two avatar changes at once** (double click, two tabs), with or without a current avatar. Expect exactly one current picture and no top-level error. Tests: `concurrentFirstAvatarConfirms_leaveExactlyOnePermanentRow` and `concurrentReplaceConfirms_withExistingAvatar_leaveExactlyOnePermanentRow` (Task 6).
4. **A replacement avatar that fails verification.** The old avatar must survive. Test: `rejectedReplacement_keepsCurrentPicture` (Task 6).
5. **Download filenames with quotes, semicolons, CR/LF, accents or emoji.** Expect a printable-ASCII header that decodes to exactly the encoder's output. Tests: `ContentDispositionsTest` and `downloadUrl_withHostileFilename_carriesTheEncodedDispositionVerbatim` (Task 7).

---

## Rulings on review findings

All Important findings are applied. Where a Minor finding, or part of one, is not taken as written:

- **R1 (DB-I1, plan change 1, client-wide `1s/2s` on the S3 client):** replaced by per-request budgets (DS-I3, coordinator). A client-wide setting would also squeeze the cleanup's 1,000-key delete and the after-commit deletes, which hold no pending-row lock.
- **R2 (DB-I2.3, alternative "throw when a single purpose passes a link owner"; DS-M6 `Assert.state`):** not taken. The slot is keyed on the final owner id, which is correct for any future caller and needs no guard.
- **R3 (DB-M1, "assert the rendered SQL contains `skip locked`"):** not taken. The rewritten `lockedRow_isSkipped_andTheRestAreDeleted` runs the cleanup to completion while a row lock is held. Without SKIP LOCKED it blocks and fails on `lock_timeout`, so it already proves the rendering. An SQL-text assertion would need a Hibernate statement inspector for no extra coverage.
- **R4 (DS-I2, optional supertype walk in `FormatSniffer`):** not taken. Explicit `DETECTED` aliases, each naming its fixture, keep `application/xml` children such as SVG out by construction. APNG gets an alias if Tika reports `image/vnd.mozilla.apng`.
- **R5 (DS-I5, "make `prefixShorterThanWindow` a JPEG fixture shorter than Tika's longest magic offset"):** not taken; the test is dropped. Every fixture is already shorter than the 8 KiB window, so the property is exercised by every row.
- **R6 (DB-M7, the `cleanup_idx` the planner ignores):** taken as the review recommends: V1 is unchanged in U3, and Task 9 flags it for later.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **O1: The sniff window is 8 KiB** (`FormatSniffer.WINDOW_BYTES`, review §4.1.3). Every accepted format's magic sits in the first few dozen bytes.
- **O2: The budgets are per call.** The confirm sum is at most 3 × `CONFIRM.apiCallTimeout` = 6 s (D6). If 2 s proves too tight for a healthy S3, raise `CONFIRM` while keeping 3 × call below 10 s.
- **O3: `MimeTypes.getDefaultMimeTypes()` is a shared singleton** used from concurrent confirms. Its detection is believed to be thread-safe, but this plan did not verify it. Task 3's reviewer confirms it against the 3.3.3 source; if it is not thread-safe, create one instance per call.
- **O4: The alias table holds only what a fixture needs.** If Tika reports another type for a mainstream fixture (for example `application/mp4` for `isom`, or `image/vnd.mozilla.apng`), add it with a comment naming the fixture. Never add a speculative alias.
- **O5: `getCurrentByOwners` has one caller** (the profile resolver). U4's logo resolvers will be the next.

## File map

- **Create (main):**
  - `J:resource/service/dto/UploadHeader.java`, `J:resource/service/dto/PresignedUpload.java`, `J:resource/service/dto/StoredObject.java`, `J:resource/service/dto/DeleteOutcome.java`
  - `J:resource/service/UploadRejectedException.java`, `J:resource/domain/UploadRejectionReason.java`
  - `J:resource/service/impl/FormatSniffer.java`, `J:resource/service/impl/UploadVerifier.java`
  - `J:resource/domain/ContentDispositions.java`
  - `J:resource/controller/dto/UploadHeaderGraphQLDto.java`, `J:resource/controller/dto/error/UploadRejectedError.java`
- **Modify (main):**
  - `build.gradle.kts`, `V1:`
  - `J:resource/**` (FileFormat, UploadPurpose, UploadFilenameSanitizer, S3StorageClient, ResourceService, ResourceServiceImpl, repository, controller, converter, PresignedUrlResponse, RequestUploadResponseGraphQLDto)
  - `J:core/controller/GameMediaController.java`, `J:core/service/impl/GameMediaServiceImpl.java`
  - `J:notification/controller/ChatMessageController.java`
  - `G:resource.graphqls`, `G:errors.graphqls`, `G:game-media.graphqls`, `G:chat.graphqls`, `G:schema.graphqls`
  - Not modified: `J:configuration/S3Configuration.java` (D6, R1)
- **Create (test):**
  - `T:resource/service/impl/SniffFixtures.java` (public: the integration tests use it)
  - `T:resource/service/impl/FormatSnifferTest.java`, `T:resource/service/impl/UploadVerifierTest.java`
  - `T:resource/domain/ContentDispositionsTest.java`, `T:resource/service/impl/ResourceServiceImplDownloadTest.java`
  - `T:resource/controller/converter/ResourceMetadataToResourceGraphQLDtoTest.java`
- **Modify (test):**
  - `T:resource/service/S3StorageClientTest.java`, `T:resource/domain/UploadPolicyTest.java`, `T:resource/domain/UploadFilenameSanitizerTest.java`, `T:resource/repository/ResourceMetadataRepositoryTest.java`
  - `T:resource/service/impl/ResourceServiceImpl{Confirm,Delete,GameMedia,RequestUpload}Test.java`
  - `T:resource/controller/ResourceControllerGraphQlTest.java`, `T:core/controller/GameMediaControllerGraphQlTest.java`, `T:notification/controller/ChatMessageControllerGraphQlTest.java`
  - `T:core/service/impl/GameMediaServiceImplTest.java`
  - `T:integration/{UploadTestFixtures,GameRowLockGate,RequestUploadIntegrationTest,ResourceConfirmIntegrationTest,GameMediaUploadIntegrationTest,ChatMediaUploadIntegrationTest,StaleResourceCleanupIntegrationTest}.java`
  - `T:configuration/graphql/SchemaConventionsTest.java`
- **Client:** see W-U3.

---

### Task 1: Write-once, exact-size presign (signed-headers test first; D1 gate)

**Seat:** none. The result decides whether the PR continues (D1).

**Files:**
- Create: `J:resource/service/dto/UploadHeader.java`, `J:resource/service/dto/PresignedUpload.java`
- Modify: `J:resource/service/S3StorageClient.java:35-48` (replace `generatePresignedUploadUrl`)
- Modify: `J:resource/service/dto/PresignedUrlResponse.java`, `J:resource/service/impl/ResourceServiceImpl.java:110-113`
- Test: `T:resource/service/S3StorageClientTest.java`, `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java` (call-site stubs at `:104,113,160,169,224,305,328`), `T:resource/controller/ResourceControllerGraphQlTest.java:75,127,319` (constructor), `T:integration/UploadTestFixtures.java:41-50`, `T:integration/RequestUploadIntegrationTest.java`

**Interfaces:**
- Produces: `record UploadHeader(String name, String value)` and `record PresignedUpload(String url, List<UploadHeader> headers)`. Headers are sorted by name and exclude `host` and `content-length` (D15).
- Produces: `PresignedUpload S3StorageClient.presignUpload(String key, String mimeType, long contentLength)`. Its `PutObjectRequest` sets `contentType(mimeType)`, `contentLength(contentLength)` and `ifNoneMatch("*")`.
- Changes: `record PresignedUrlResponse(String url, List<UploadHeader> headers, String key, Long resourceId)`. `requestUpload` calls `presignUpload(key, format.mimeType(), request.size())`. The controller keeps returning `url()` and `resourceId()` until Task 2.
- Test support: `UploadTestFixtures.stubPresign()` uses `thenAnswer`. The answer captures the `PutObjectPresignRequest` and returns a `PresignedPutObjectRequest` mock whose `url()` is `https://bucket.test/put` and whose `signedHeaders()` echoes the request's `content-type` and `content-length`, plus `host` and `if-none-match: *`.

- [ ] **Step 1: Write the failing tests**

```java
// S3StorageClientTest: new @Nested class PresignUpload, with a REAL presigner (no network):
//   S3Presigner.builder().region(Region.US_EAST_1)
//       .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("AKIAEXAMPLE", "secret")))
//       .build();
//   configProperties.getStorage().getS3().setPresignDuration(Duration.ofMinutes(15)); // no default
@Test void presignUpload_signsExactlyContentLengthContentTypeHostAndIfNoneMatch() {
  // URL query X-Amz-SignedHeaders == "content-length;content-type;host;if-none-match"   (D1 gate)
}
@Test void presignUpload_queryCarriesOnlyTheSigV4Parameters() {
  // query parameter names == {X-Amz-Algorithm, X-Amz-Credential, X-Amz-Date, X-Amz-Expires, X-Amz-SignedHeaders, X-Amz-Signature}
  // (no x-amz-checksum-* or x-amz-sdk-checksum-algorithm; DS-M4)
}
@Test void presignUpload_headersAreContentTypeAndIfNoneMatchOnly() {
  // headers == List.of(new UploadHeader("content-type", "image/png"), new UploadHeader("if-none-match", "*"))
}

// RequestUploadIntegrationTest
@Test void presign_bindsDeclaredSizeCanonicalTypeAndWriteOnce() {
  // ArgumentCaptor<PutObjectPresignRequest>: putObjectRequest().contentLength() == 2048,
  // contentType() == "image/png", ifNoneMatch() == "*"
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.S3StorageClientTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest" 2>&1 | tee /tmp/u3-t1.txt`. Expected: compile failure (`presignUpload` is not defined).
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run the tests and apply the D1 gate.** Same command, plus `--tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest"`.
  - **All three presigner tests PASS:** continue.
  - **`if-none-match` is absent, or a body-derived header or query parameter is present:** stop and report (D1).
  - **Another, static-valued header is present:** update the two exact-set assertions to the observed set, with a `// D1: forwarded through uploadHeaders` comment. Name the header in your task report, and continue.
  - **Only `content-length` is absent (D1-F):**
    1. Rewrite the gate assertion to the observed `content-type;host;if-none-match`, with a `// D1-F: Content-Length is not signed by SDK 2.41.23; size is checked at confirm` comment.
    2. Set `contentLengthSigned = false` in your task report.
    3. Continue. Tasks 2, 5, 9 and W2 take their D1-F edits.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/service/dto/UploadHeader.java src/main/java/com/wilton/playground/resource/service/dto/PresignedUpload.java src/main/java/com/wilton/playground/resource/service/dto/PresignedUrlResponse.java src/main/java/com/wilton/playground/resource/service/S3StorageClient.java src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java src/test/java/com/wilton/playground/resource/service/S3StorageClientTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplRequestUploadTest.java src/test/java/com/wilton/playground/resource/controller/ResourceControllerGraphQlTest.java src/test/java/com/wilton/playground/integration/UploadTestFixtures.java src/test/java/com/wilton/playground/integration/RequestUploadIntegrationTest.java
git commit -m "feat(resource): presign write-once, exact-size uploads (signed Content-Length and If-None-Match)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 2: `uploadHeaders` in the API; MIME normalization and aliases (D12, D15)

**Seat:** `design` for the SDL (`SD:194-198` list nullability, `SD:239` descriptions, review §3.3).

**Files:**
- Create: `J:resource/controller/dto/UploadHeaderGraphQLDto.java`
- Modify: `J:resource/controller/dto/RequestUploadResponseGraphQLDto.java`, `J:resource/controller/ResourceController.java:71`
- Modify: `J:resource/domain/FileFormat.java:43-48`
- Modify `G:resource.graphqls:131-141`:

```graphql
"""A header the client must send, with exactly this value, on the presigned PUT."""
type UploadHeader {
  """Lowercase header name, as signed."""
  name: String!
  """The exact value to send."""
  value: String!
}

type RequestUploadResponse {
  """
  Presigned PUT URL, valid for 15 minutes. Write-once: once an object is stored at it, another PUT fails with
  412, which means the bytes are already stored and the client should confirm.
  """
  uploadUrl: String!
  """
  Headers the PUT must send verbatim. The body must be exactly the declared size; any other header value or
  size fails with 403.
  """
  uploadHeaders: [UploadHeader!]!
  """
  Resource ID. Use this to confirm the upload (phase 2) or to
  reference the resource when sending a chat message.
  """
  resourceId: ID!
}
```

  - **D1-F:** the `uploadHeaders` doc becomes `Headers the PUT must send verbatim; any other header value fails with 403. The body must be the declared size, which is checked at confirm (UploadRejectedError SIZE_MISMATCH).`
- Modify `G:resource.graphqls:86-88`, the `UploadContextInput` doc. Replace `; until the stored bytes are verified, the limits apply to the declared values only` with `, checked on the declared values at requestUpload and on the stored bytes at confirm`.
- Modify `G:schema.graphqls:691-699`: replace `mimeType must be the file's canonical type, and the PUT must send that same value as Content-Type.` with `mimeType is matched case-insensitively and without parameters; image/jpg and video/x-m4v are accepted as JPEG and MP4. The PUT must send uploadHeaders verbatim and exactly size bytes.`
- Test: `T:resource/domain/UploadPolicyTest.java:29-60`, `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java`, `T:resource/controller/ResourceControllerGraphQlTest.java`, `T:integration/RequestUploadIntegrationTest.java` (the `request(...)` helper also selects `uploadHeaders { name value }`), `T:configuration/graphql/SchemaConventionsTest.java` (`UploadSchema`)

**Interfaces:**
- Consumes: Task 1 `PresignedUrlResponse.headers()`.
- Produces: `record UploadHeaderGraphQLDto(String name, String value)` and `record RequestUploadResponseGraphQLDto(String uploadUrl, List<UploadHeaderGraphQLDto> uploadHeaders, Long resourceId)`.
- Changes: `FileFormat.fromMime(String)`. `null` → empty. Otherwise: take the text before the first `;`, `strip()` it, `toLowerCase(Locale.ROOT)`, then match a canonical type or one of the aliases `image/jpg` → JPEG, `video/x-m4v` → MP4. Javadoc: "Aliases are safe because the PUT's Content-Type comes from uploadHeaders."

- [ ] **Step 1: Write the failing tests**

```java
// UploadPolicyTest: replaces fromMime_rejectsEverythingElse's first three values
@ParameterizedTest @CsvSource({
  "image/jpg, JPEG", "IMAGE/PNG, PNG", "'image/png; charset=x', PNG", "' image/webp ', WEBP", "video/x-m4v, MP4"})
void fromMime_normalizesAndAcceptsAliases(String mime, FileFormat expected) { }
@ParameterizedTest @ValueSource(strings = {"image/svg+xml", "image/heic", "application/pdf", "", "image/", ";"})
void fromMime_rejectsEverythingElse(String mime) { }

// ResourceServiceImplRequestUploadTest
@Test void aliasMime_isStoredAndSignedAsCanonical() { /* image/jpg → saved mimeType image/jpeg; presignUpload(key, "image/jpeg", size) */ }

// ResourceControllerGraphQlTest
@Test void requestUpload_returnsUploadHeaders() { /* uploadHeaders[0].name == "content-type", [1].value == "*" */ }

// RequestUploadIntegrationTest
@Test void jpgAlias_returnsCanonicalContentTypeHeader() { /* uploadHeaders contains {content-type, image/jpeg} */ }

// SchemaConventionsTest.UploadSchema
@Test void uploadHeadersIsNonNullListOfNonNull() { /* simplePrint == "[UploadHeader!]!" */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.domain.UploadPolicyTest" --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplRequestUploadTest" --tests "com.wilton.playground.resource.controller.ResourceControllerGraphQlTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" 2>&1 | tee /tmp/u3-t2.txt`. Expected: the alias rows fail (`fromMime` is empty), and the schema test fails (no `uploadHeaders`). `fromMime_rejectsEverythingElse` is a guard.
- [ ] **Step 3: Implement** the Files list and Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/controller/dto/UploadHeaderGraphQLDto.java src/main/java/com/wilton/playground/resource/controller/dto/RequestUploadResponseGraphQLDto.java src/main/java/com/wilton/playground/resource/controller/ResourceController.java src/main/java/com/wilton/playground/resource/domain/FileFormat.java src/main/resources/graphql/resource.graphqls src/main/resources/graphql/schema.graphqls src/test/java/com/wilton/playground/resource/domain/UploadPolicyTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplRequestUploadTest.java src/test/java/com/wilton/playground/resource/controller/ResourceControllerGraphQlTest.java src/test/java/com/wilton/playground/integration/RequestUploadIntegrationTest.java src/test/java/com/wilton/playground/configuration/graphql/SchemaConventionsTest.java
git commit -m "feat(resource): return uploadHeaders from requestUpload; normalize MIME types and accept aliases" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3: `FormatSniffer` and the sniff matrix (D3; a stop gate). Superseded by the D3 amendment: the Tika text below is the original plan; `.superpowers/sdd/plan-U3/task-3-ruling.md` is what shipped

**Seat:** none. The reviewer confirms O3 and O4.

**Files:**
- Modify: `build.gradle.kts`, after the AWS block: `// Content sniffing (magic bytes only; no parsers)` / `implementation("org.apache.tika:tika-core:3.3.3")`
- Create: `J:resource/service/impl/FormatSniffer.java`
- Create: `T:resource/service/impl/SniffFixtures.java`, `T:resource/service/impl/FormatSnifferTest.java`

**Interfaces:**
- Produces: `@Component public class FormatSniffer`, with `public static final int WINDOW_BYTES = 8 * 1024` and `Optional<FileFormat> sniff(byte[] prefix)`.
  - One `MimeTypes.getDefaultMimeTypes()` field.
  - `detect(new ByteArrayInputStream(prefix), new Metadata())`: no resource name, so detection is magic only.
  - Map `mediaType.getBaseType().toString()` through a private `Map<String, FileFormat> DETECTED`. Start with `image/jpeg`, `image/png`, `image/webp`, `image/gif`, `video/mp4`, `video/x-m4v` (→ MP4), `video/quicktime` and `video/webm`. Anything else is empty.
  - An `IOException` becomes `UncheckedIOException`.
  - No Tika type leaves the class.
- Produces (test support): `public final class SniffFixtures`, holding header-only byte arrays built in code (no binary files committed):
  - `png()`, `apng()` (PNG signature, `IHDR`, then an `acTL` chunk before `IDAT`), `jpeg()`, `gif()`, `webp()`, `html()`, `svg()`, `pdf()`
  - `ftyp(String majorBrand, String... compatibleBrands)`
  - `ebml(String docType)`
  - `quicktimeWithoutFtyp()`, whose first atom is `moov` at offset 4
  - `heic()` = `ftyp("heic", "mif1", "heic")`

- [ ] **Step 1: Write the failing tests**

```java
// FormatSnifferTest: one row each.
// MAINSTREAM rows (must pass; a miss STOPS the task, D3):
//   png → PNG; apng → PNG; jpeg → JPEG; gif → GIF; webp → WEBP
//   ftyp("isom","isom","iso2","avc1","mp41") → MP4; ftyp("mp42","mp42","isom") → MP4; ftyp("M4V ","M4V ","mp42") → MP4
//   ftyp("qt  ","qt  ") → QUICKTIME; ebml("webm") → WEBM
// RARE rows (may become EMPTY under PO-U3-3):
//   quicktimeWithoutFtyp → QUICKTIME
// REJECT rows (must be EMPTY):
//   ebml("matroska"); heic; ftyp("mif1","mif1","heic"); html; svg; pdf
@Test void emptyPrefix_isEmpty() { }
@Test void truncatedSignature_isEmpty() { /* Arrays.copyOf(png(), 4) */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.FormatSnifferTest" 2>&1 | tee /tmp/u3-t3.txt`. Expected: compile failure (`FormatSniffer` is not defined).
- [ ] **Step 3: Implement** the Interfaces above. Nothing calls `FormatSniffer` yet.
- [ ] **Step 4: Run the tests and apply the D3 gate** (same command, plus `--tests "com.wilton.playground.ModularityTests"`).
  - **A mainstream row returns another Tika type:** add that type to `DETECTED` with a comment naming the row (O4), for example `application/mp4` or `image/vnd.mozilla.apng`. Re-run.
  - **A mainstream row still fails:** stop and report before Task 4. The library does not fit (D3).
  - **A rare row fails:** change its expectation to EMPTY and list it for the PR under PO-U3-3.
  - **A reject row is recognised:** stop and report.
  - Never hand-roll a signature in main.
  - Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add build.gradle.kts src/main/java/com/wilton/playground/resource/service/impl/FormatSniffer.java src/test/java/com/wilton/playground/resource/service/impl/SniffFixtures.java src/test/java/com/wilton/playground/resource/service/impl/FormatSnifferTest.java
git commit -m "feat(resource): sniff upload formats from magic bytes with tika-core" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4: S3 reads with per-request budgets, and `UploadVerifier` (no callers yet; D4, D5, D6)

**Seat:** none.

**Files:**
- Create: `J:resource/service/dto/StoredObject.java`, `J:resource/domain/UploadRejectionReason.java`, `J:resource/service/UploadRejectedException.java`, `J:resource/service/impl/UploadVerifier.java`
- Modify: `J:resource/service/S3StorageClient.java`. Add the budgets, `head`, `readPrefix` and `deleteRejectedObject`, and give `deleteObject` the `AFTER_COMMIT` budget. `objectExists` stays until Task 5.
- Test: `T:resource/service/S3StorageClientTest.java`, `T:resource/service/impl/UploadVerifierTest.java`

**Interfaces:**
- Produces, on `S3StorageClient`: a private `record Budget(Duration attempt, Duration call)` and the constants `CONFIRM` (1 s / 2 s), `AFTER_COMMIT` (2 s / 5 s) and `CLEANUP` (5 s / 8 s), applied per request (D6). Each is package-visible for tests.
- Produces: `record StoredObject(long size, String eTag)`.
- Produces: `Optional<StoredObject> S3StorageClient.head(String key)`, with the `CONFIRM` budget. It answers 404 the same way `objectExists` does, and rethrows any other `S3Exception`.
- Produces: `byte[] S3StorageClient.readPrefix(String key, String eTag, int bytes)`, with the `CONFIRM` budget. It must call `s3Client.getObjectAsBytes(GetObjectRequest)` with `range("bytes=0-" + (bytes - 1))` and `ifMatch(eTag)`: the integration tests stub exactly that default method.
- Produces: `void S3StorageClient.deleteRejectedObject(String key)`, with the `CONFIRM` budget. `deleteObject(String key)` keeps its signature and gains `AFTER_COMMIT`.
- Produces: `enum UploadRejectionReason { NOT_UPLOADED, CONTENT_MISMATCH }`.
- Produces: `public class UploadRejectedException extends RuntimeException`, constructor `(UploadRejectionReason reason)`, with `getReason()`. Messages:
  - NOT_UPLOADED: `"The file has not been uploaded yet."`
  - CONTENT_MISMATCH: `"The uploaded file is not an allowed format for this upload."`
- Produces: `@Component public class UploadVerifier`, constructor `(S3StorageClient, FormatSniffer)`, with nested `public record VerifiedUpload(FileFormat format, long size)` and `public VerifiedUpload verify(ResourceMetadata pending)`. No `@Transactional`: it runs in the caller's transaction. The order is the point:

```text
1. head(key) empty                                → throw NOT_UPLOADED (nothing deleted)
2. declared = FileFormat.fromMime(pending mime)    → orElseThrow(IllegalStateException)  // canonical since U2
3. head.size != pending.size                      → reject(CONTENT_MISMATCH)  // signed Content-Length makes this impossible (D5); D1-F: SIZE_MISMATCH
4. detected = sniffer.sniff(readPrefix(key, head.eTag, WINDOW_BYTES))
5. detected present && purpose.allows(detected) && detected.category == declared.category
                                                  → return VerifiedUpload(detected, head.size)
6. otherwise                                      → reject(CONTENT_MISMATCH)
reject(r): try { s3.deleteRejectedObject(key) } catch (RuntimeException e) { log orphaned_object }; log upload_rejected; throw
```

- [ ] **Step 1: Write the failing tests**

```java
// S3StorageClientTest
@Test void head_404_isEmpty() { }
@Test void head_403_rethrows() { }
@Test void head_ok_returnsSizeAndEtag() { }
@Test void readPrefix_requestsTheRangeBoundToTheEtag() { /* captor: range "bytes=0-8191", ifMatch "\"e1\"" */ }
@ParameterizedTest @ValueSource(strings = {"head", "readPrefix", "deleteRejectedObject"})
void confirmCalls_carryTheConfirmBudget(String call) {
  // request captor: overrideConfiguration().flatMap(c -> c.apiCallTimeout()) == 2s; apiCallAttemptTimeout == 1s
}
@Test void deleteObject_carriesTheAfterCommitBudget() { /* 5s call, 2s attempt */ }

// UploadVerifierTest (@Mock S3StorageClient; real FormatSniffer; SniffFixtures)
@Test void missingObject_isNotUploaded_deletesNothing() { /* verify(s3, never()).deleteRejectedObject(any()) */ }
@Test void pngDeclaredPng_isAccepted_withTheHeadSize() { }
@Test void pngDeclaredJpeg_isAcceptedAsPng() { /* PO-U3-2 */ }
@Test void apngDeclaredPng_onProfilePicture_isAcceptedAsPng() { /* PO-U3-5 default */ }
@Test void quicktimeDeclaredMp4_onGameMedia_isAcceptedAsQuicktime() { }
@Test void htmlDeclaredJpeg_isContentMismatch_deletesTheObject() { /* verify(s3).deleteRejectedObject(KEY) */ }
@Test void heicDeclaredJpeg_onProfilePicture_isContentMismatch() { }
@Test void gifBytes_onProfilePicture_isContentMismatch() { /* declared JPEG; GIF not allowed for the purpose */ }
@Test void videoBytesDeclaredImage_onGameMedia_isContentMismatch() { /* category rule, D4 */ }
@Test void sizeDiffersFromDeclared_isContentMismatch_deletesTheObject() { }
@Test void deleteFailure_stillRejects() { /* deleteRejectedObject throws SdkClientException → UploadRejectedException CONTENT_MISMATCH */ }
@Test void sniff_readsTheWindowBoundToTheHeadEtag() { /* verify(s3).readPrefix(KEY, "\"e1\"", 8192) */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.S3StorageClientTest" --tests "com.wilton.playground.resource.service.impl.UploadVerifierTest" 2>&1 | tee /tmp/u3-t4.txt`. Expected: compile failure (`UploadVerifier` is not defined).
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass** (same command, plus `--tests "com.wilton.playground.ModularityTests"`). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/service/dto/StoredObject.java src/main/java/com/wilton/playground/resource/domain/UploadRejectionReason.java src/main/java/com/wilton/playground/resource/service/UploadRejectedException.java src/main/java/com/wilton/playground/resource/service/impl/UploadVerifier.java src/main/java/com/wilton/playground/resource/service/S3StorageClient.java src/test/java/com/wilton/playground/resource/service/S3StorageClientTest.java src/test/java/com/wilton/playground/resource/service/impl/UploadVerifierTest.java
git commit -m "feat(resource): verify stored upload bytes with budgeted HEAD, an ETag-bound ranged GET and a sniff" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5: Confirm verifies the bytes on all three paths; `UploadRejectedError` (D5, D11, D13, D16)

**Seat:** `design` for the SDL (C1 every result has an `Error` member, C6 only producible values, C9 record name = type name, `SD:149-173` enums).

**Files:**
- Create: `J:resource/controller/dto/error/UploadRejectedError.java`
- Modify `J:resource/service/impl/ResourceServiceImpl.java:170-182`. `verifyAndPromote` becomes:
  1. `declared = FileFormat.fromMime(pending.getMimeType())`
  2. `verified = uploadVerifier.verify(pending)`
  3. if `verified.format() != declared`, `setFilename(UploadFilenameSanitizer.withExtension(filename, verified.format()))`
  4. set `mimeType` to `format().mimeType()` and `size` to `size()`
  5. PERMANENT → link → save

  The constructor adds `UploadVerifier` (last).
- Modify: `J:resource/domain/UploadFilenameSanitizer.java`. Add `static String withExtension(String filename, FileFormat format)`, which replaces the text after the last `.` (or appends when there is none, or when the only `.` is at index 0), then applies the existing 255-code-point cap to the base (DS-M7).
- Modify: `J:resource/service/S3StorageClient.java:64-82` (delete `objectExists` and its tests).
- Modify: `J:resource/service/ResourceService.java:56-70, 92-103`. The Javadoc for `confirmUpload` and `verifyAndPromote` says the bytes are verified, and `@throws UploadRejectedException`.
- Modify the three controllers. Each adds `catch (UploadRejectedException e) { return new UploadRejectedError(e.getMessage(), e.getReason()); }`:
  - `J:resource/controller/ResourceController.java:103-114`
  - `J:core/controller/GameMediaController.java:291-306`
  - `J:notification/controller/ChatMessageController.java:162-179`
- Modify `G:errors.graphqls`, after `UploadNotPermittedError` (`:197-199`):

```graphql
"""
The stored bytes failed verification at confirm. The upload stays pending. After NOT_UPLOADED, PUT the file and
confirm again while the upload URL is valid (15 minutes), or request a new upload once it has expired. After
CONTENT_MISMATCH the stored file has been deleted, so request a new upload.
"""
type UploadRejectedError implements Error {
  message: String!
  """Why verification failed."""
  reason: UploadRejectionReason!
}

enum UploadRejectionReason {
  """Nothing is stored at the upload URL yet."""
  NOT_UPLOADED
  """The stored bytes are not an allowed format of the kind declared at requestUpload."""
  CONTENT_MISMATCH
}
```

- Modify the unions. Each adds `| UploadRejectedError`:
  - `G:resource.graphqls:178`: `ConfirmUploadResult = ConfirmUploadResponse | ResourceNotFoundError | UploadRejectedError`
  - `G:game-media.graphqls:382`: `ConfirmGameMediaUploadResult`
  - `G:chat.graphqls:425`: `SendChatMessageResult`
- Modify `G:schema.graphqls`:
  - `confirmUpload` (`:701-708`): replace `Transitions resource status from REQUESTED to PERMANENT.` with `Verifies the stored bytes, then transitions the resource from REQUESTED to PERMANENT. UploadRejectedError when nothing is stored yet or the bytes are not an allowed format of the declared kind.`
  - `confirmGameMediaUpload` (`:709-714`): append `The stored bytes are verified as for confirmUpload (UploadRejectedError).`
  - `sendChatMessage` (`:519-521`): `Send a chat message. A media message verifies its upload first (UploadRejectedError, as for confirmUpload).`
- **D1-F only:** add `SIZE_MISMATCH` to `UploadRejectionReason` (Java and SDL), documented as `"""The stored file's size differs from the declared size. The stored file was deleted; request a new upload."""`. `UploadVerifier` step 3 throws it, and `sizeDiffersFromDeclared_isContentMismatch_deletesTheObject` is renamed to `…_isSizeMismatch_…`.
- Test (migrations):
  - `T:resource/service/impl/ResourceServiceImplConfirmTest.java`: the `VerifyAndPromote` nest (`:168-205`) and the two `ConfirmUpload` uses at `:217` and `:224`. Each `objectExists` stub or verify becomes an `UploadVerifier` stub, or `verify(uploadVerifier, never()).verify(any())` (DS-M11).
  - every other test that constructs `ResourceServiceImpl` (Delete, GameMedia, RequestUpload)
  - `T:resource/service/S3StorageClientTest.java` (delete `ObjectExists`)
  - `T:integration/UploadTestFixtures.java:52-62`, see Interfaces
  - the three `objectMissing` integration tests listed in Verified facts
- Test (new): `T:resource/domain/UploadFilenameSanitizerTest.java`, the three controller GraphQL tests, the three upload integration suites, `SchemaConventionsTest`

**Interfaces:**
- Consumes: Task 4 `UploadVerifier.verify`, `UploadRejectedException`, `UploadRejectionReason`; `SniffFixtures`.
- Produces: `record UploadRejectedError(String message, UploadRejectionReason reason)`.
- Produces: `UploadFilenameSanitizer.withExtension(String, FileFormat)`.
- Unchanged: `verifyAndPromote(ResourceMetadata pending, Long linkOwnerEntityId)` keeps its signature. Callers in core and notification need no change, and `GameMediaServiceImplTest` / `ChatMessageServiceImplTest` keep passing.
- Changes (test support): `UploadTestFixtures.stubStoredObject(byte[] prefix, long size)` stubs `headObject` → `contentLength(size)`, `eTag("\"e1\"")`, and `getObjectAsBytes` → `ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), prefix)`. `stubObjectPresent()` becomes `stubStoredObject(SniffFixtures.png(), 1024)`, matching the fixtures' declared `image/png` and size 1024. `stubObjectMissing()` is unchanged.

- [ ] **Step 1: Write the failing tests**

```java
// UploadFilenameSanitizerTest
// withExtension("photo.jpg", PNG) → "photo.png"; ("photo", PNG) → "photo.png"; (".jpg", PNG) → ".jpg.png";
// ("a.b.jpeg", WEBP) → "a.b.webp"; ("😀".repeat(260) + ".jpg", PNG) → 255 code points ending ".png", no lone surrogate

// ResourceServiceImplConfirmTest.VerifyAndPromote
@Test void verified_storesDetectedTypeAndMeasuredSize_promotes() { /* verifier → (PNG, 900): mimeType "image/png", size 900 */ }
@Test void detectedDiffersFromDeclared_renamesStoredExtension() { /* declared image/jpeg "photo.jpg", detected PNG → "photo.png" */ }
@Test void detectedEqualsDeclared_keepsFilename() { /* "photo.jpeg" stays "photo.jpeg" */ }
@Test void rejected_propagates_rowStaysRequested_nothingSaved() { }

// ResourceControllerGraphQlTest / GameMediaControllerGraphQlTest / ChatMessageControllerGraphQlTest
@Test void confirm_rejected_returnsUploadRejectedErrorWithReason() { /* __typename UploadRejectedError, reason CONTENT_MISMATCH */ }

// ResourceConfirmIntegrationTest
@Test void confirmUpload_objectMissing_thenUploaded_retrySucceeds() { /* migrated: first UploadRejectedError NOT_UPLOADED, row REQUESTED; then ConfirmUploadResponse */ }
@Test void htmlBytes_onProfilePicture_returnsContentMismatch_deletesObject_rowStaysRequested() { /* verify(s3Client).deleteObject(argThat(key)) */ }
@Test void pngBytesDeclaredJpeg_isStoredAndReturnedAsPng() { /* requestUpload image/jpeg "f.jpg"; resource.mimeType "image/png", filename "f.png" */ }

// GameMediaUploadIntegrationTest
@Test void objectMissing_returnsNotUploaded_rowStaysRequested() { /* replaces …ResourceNotFoundError… */ }
@Test void movBytesDeclaredMp4_createsVideoMedia_storedAsQuicktime() { /* stubStoredObject(ftyp("qt  ","qt  "), 1024); __typename VideoMedia */ }
@Test void videoBytesDeclaredImage_returnsContentMismatch_noGameMedia() { }

// ChatMediaUploadIntegrationTest
@Test void objectMissing_returnsNotUploaded_noMessage() { /* replaces …ResourceNotFoundError… */ }
@Test void htmlBytes_returnsContentMismatch_noMessage_rowStaysRequested() { }

// SchemaConventionsTest.UploadSchema
@Test void confirmUnions_carryUploadRejectedError() { /* ConfirmUploadResult, ConfirmGameMediaUploadResult, SendChatMessageResult */ }
@Test void uploadRejectionReason_sdlValuesEqualTheJavaEnum() {
  // SDL enum value names == Arrays.stream(UploadRejectionReason.values()).map(Enum::name) as a set (DS-M3)
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.core.controller.GameMediaControllerGraphQlTest" --tests "com.wilton.playground.notification.controller.ChatMessageControllerGraphQlTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest" 2>&1 | tee /tmp/u3-t5.txt`. Expected: compile failure (`UploadRejectedError` and `withExtension` are not defined). After stubs, the `objectMissing` tests get `ResourceNotFoundError`.
- [ ] **Step 3: Implement** the Files list and Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest" --tests "com.wilton.playground.notification.service.impl.ChatMessageServiceImplTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest" --tests "com.wilton.playground.ModularityTests"`. Expected: PASS, including `concurrentDoubleSend_exactlyOneMessageLinked`.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/controller/dto/error/UploadRejectedError.java src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java src/main/java/com/wilton/playground/resource/domain/UploadFilenameSanitizer.java src/main/java/com/wilton/playground/resource/service/S3StorageClient.java src/main/java/com/wilton/playground/resource/service/ResourceService.java src/main/java/com/wilton/playground/resource/controller/ResourceController.java src/main/java/com/wilton/playground/core/controller/GameMediaController.java src/main/java/com/wilton/playground/notification/controller/ChatMessageController.java src/main/resources/graphql/errors.graphqls src/main/resources/graphql/resource.graphqls src/main/resources/graphql/game-media.graphqls src/main/resources/graphql/chat.graphqls src/main/resources/graphql/schema.graphqls
git add src/test/java/com/wilton/playground/resource/domain/UploadFilenameSanitizerTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplConfirmTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplDeleteTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplGameMediaTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplRequestUploadTest.java src/test/java/com/wilton/playground/resource/service/S3StorageClientTest.java src/test/java/com/wilton/playground/resource/controller/ResourceControllerGraphQlTest.java src/test/java/com/wilton/playground/core/controller/GameMediaControllerGraphQlTest.java src/test/java/com/wilton/playground/notification/controller/ChatMessageControllerGraphQlTest.java src/test/java/com/wilton/playground/configuration/graphql/SchemaConventionsTest.java src/test/java/com/wilton/playground/integration/UploadTestFixtures.java src/test/java/com/wilton/playground/integration/ResourceConfirmIntegrationTest.java src/test/java/com/wilton/playground/integration/GameMediaUploadIntegrationTest.java src/test/java/com/wilton/playground/integration/ChatMediaUploadIntegrationTest.java
git commit -m "feat(resource): verify uploads at confirm on every path and return UploadRejectedError" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 6: SINGLE replace, the partial unique index, and the current profile picture (D7, D8, D9)

**Seat:** `database-reviewer` for the V1 index, the advisory lock, READ COMMITTED and the lock order (`DB-R`, `PG` partial index, `JPA` transactions). `design` reads D9 and the SDL doc.

**Files:**
- Modify `V1:`, after `resource_metadata_user_idx` (`V1:1053`):

```sql
-- At most one current file per owner for single-file purposes; confirmUpload replaces the previous one.
CREATE UNIQUE INDEX resource_metadata_single_current_uidx ON resource_metadata (purpose, owner_entity_id)
    WHERE resource_status = 'PERMANENT'
      AND purpose IN ('USER_PROFILE_PICTURE', 'LEAGUE_LOGO', 'GROUP_LOGO', 'ORGANIZATION_LOGO');
```

- Modify: `J:resource/domain/UploadPurpose.java:10-15`. Add a `single` constructor argument (true for `USER_PROFILE_PICTURE` and the three logos), `public boolean single()`, and `public String slotKey(Long ownerEntityId)`, which returns `name() + ":" + ownerEntityId`.
- Modify: `J:resource/repository/ResourceMetadataRepository.java` (see Interfaces).
- Modify: `J:resource/service/impl/ResourceServiceImpl.java` (`verifyAndPromote`, plus a private `replaceCurrent`, plus `getCurrentByOwners`) and `J:resource/service/ResourceService.java`.
- Modify: `J:resource/controller/ResourceController.java:138-183`. `resolveProfilePictures` uses `getCurrentByOwners`. Delete `fetchResourcesByOwners` and the imports it leaves unused.
- Modify `G:schema.graphqls` `confirmUpload` (`:701-708`). Append `Replaces the caller's current profile picture; the previous file is deleted after commit. Do not deleteResource the old one.` (DS-M1).
- Test: `T:resource/repository/ResourceMetadataRepositoryTest.java` (delete `:143-150`), `T:resource/domain/UploadPolicyTest.java`, `T:resource/service/impl/ResourceServiceImplConfirmTest.java`, `T:integration/ResourceConfirmIntegrationTest.java` (rewrite `:171-188`), `T:integration/GameRowLockGate.java`

**Interfaces:**
- Consumes: Task 5 `verifyAndPromote`.
- Produces, on `ResourceMetadataRepository`:
  - `List<ResourceMetadata> findByPurposeAndOwnerEntityIdAndResourceStatus(UploadPurpose, Long, ResourceStatus)`, a derived `List` overload
  - `List<ResourceMetadata> findByPurposeAndOwnerEntityIdInAndResourceStatus(UploadPurpose, Collection<Long>, ResourceStatus)`, a derived `List` overload
  - the one native query:

```java
/**
 * Serializes single-purpose replaces per owner; the lock is held until the transaction ends. Requires READ
 * COMMITTED: the read after this lock must see the previous holder's commit. Collisions only add waiting.
 */
@Transactional(propagation = Propagation.MANDATORY)
@Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(:slotKey, 0))", nativeQuery = true)
Integer lockOwnerSlot(@Param("slotKey") String slotKey);
```

- Changes `verifyAndPromote`. After `uploadVerifier.verify(pending)`, and only `if (pending.getPurpose().single())`, call `replaceCurrent(pending, owner)` **before** any setter on `pending` (D7). `owner` = `linkOwnerEntityId != null ? linkOwnerEntityId : pending.getOwnerEntityId()`. `replaceCurrent`:
  1. `lockOwnerSlot(purpose.slotKey(owner))`
  2. `previous = findBy…(purpose, owner, PERMANENT)`
  3. if non-empty, `deleteAllInBatch(previous)` (never `deleteAll`/`delete`/`deleteBy…`, D7), then `deleteBackingFileAfterCommit` for each
- Produces, on `ResourceService`: `Map<Long, ResourceMetadata> getCurrentByOwners(UploadPurpose purpose, Collection<Long> ownerEntityIds)`. It is `@Transactional(readOnly = true)`, throws `IllegalArgumentException` when `!purpose.single()`, returns `Map.of()` for an empty collection, and otherwise returns a `HashMap` keyed by owner id.
- Produces (test support): `static GameRowLockGate forOwnerSlot(PlatformTransactionManager, ResourceMetadataRepository, JdbcTemplate, UploadPurpose, Long ownerEntityId)`. Its lock step is `repository.lockOwnerSlot(purpose.slotKey(ownerEntityId))`, which joins the gate's `TransactionTemplate` transaction. `pg_blocking_pids` covers advisory locks, so `awaitWaiters` works unchanged.

- [ ] **Step 1: Write the failing tests**

```java
// ResourceMetadataRepositoryTest (delete secondPermanentProfilePicture_sameOwner_isAllowedUntilU3)
@ParameterizedTest @EnumSource(UploadPurpose.class)
void secondPermanentRow_sameOwner_isRejectedExactlyForSinglePurposes(UploadPurpose purpose) {
  // two PERMANENT rows, same owner, distinct keys. single(): assertThatThrownBy(flush)
  //   .isInstanceOf(PersistenceException.class).hasMessageContaining("resource_metadata_single_current_uidx");
  // otherwise: assertThatCode(flush).doesNotThrowAnyException()   (pins D8 to the enum; DB-M4)
}
@Test void requestedRowBesideTheCurrentOne_isAllowed() { }
@Test void lockOwnerSlot_takesExactlyOneAdvisoryLock() {
  // returns 1; select count(*) from pg_locks where locktype = 'advisory' and pid = pg_backend_pid() == 1 (DB-M9)
}
@Test void lockOwnerSlot_outsideATransaction_throws() { /* NOT_SUPPORTED test method → IllegalTransactionStateException */ }

// UploadPolicyTest
@Test void single_isTrueForProfilePictureAndLogosOnly() { }
@Test void slotKey_isPurposeColonOwner() { /* USER_PROFILE_PICTURE.slotKey(7L) == "USER_PROFILE_PICTURE:7" */ }

// ResourceServiceImplConfirmTest
@Test void singlePurpose_locksSlot_deletesPreviousWhileStillRequested_thenPromotes() {
  // InOrder: verifier.verify → repo.lockOwnerSlot("USER_PROFILE_PICTURE:7") → repo.deleteAllInBatch(previous) → repo.save(pending);
  // an Answer on deleteAllInBatch asserts pending.getResourceStatus() == REQUESTED
}
@Test void singlePurpose_withLinkOwner_locksAndReadsTheFinalOwner() { /* link 9L → slot "…:9", finder owner 9L (DB-I2.3) */ }
@Test void noPrevious_deletesNothing() { }
@Test void gameMedia_takesNoSlotLock() { }
@Test void rejected_takesNoSlotLock_deletesNothing() { }
@Test void getCurrentByOwners_nonSinglePurpose_throws() { }
@Test void getCurrentByOwners_noIds_queriesNothing() { }

// ResourceConfirmIntegrationTest
@Test void avatarReplace_onConfirm_oldRowGone_oldObjectDeletedAfterCommit() {
  // replaces avatarReplaceFlow_newestShown_oldDeletedAfterCommit: no deleteResource call;
  // currentProfilePictureId == new; old row count 0; verify(s3Client).deleteObject(argThat(oldKey))
}
@Test void concurrentFirstAvatarConfirms_leaveExactlyOnePermanentRow() throws Exception {
  // no current avatar; two pending rows A, B; GameRowLockGate.forOwnerSlot(..., USER_PROFILE_PICTURE, userId).hold();
  // submit both confirms; gate.awaitWaiters(2); gate.release();
  // both ConfirmUploadResponse; exactly one PERMANENT row; deleteObject called with the key of the row no longer present
}
@Test void concurrentReplaceConfirms_withExistingAvatar_leaveExactlyOnePermanentRow() throws Exception {
  // current avatar P plus pending A, B; same gate sequence (DB-M9). Commit order is not deterministic, so assert:
  // both ConfirmUploadResponse; exactly one PERMANENT row; deleteObject called with the key of every row no longer
  // present (P and the first committer's row), each exactly once
}
@Test void rejectedReplacement_keepsCurrentPicture() { /* second upload's bytes are html → CONTENT_MISMATCH; profilePicture still the first */ }
@Test void replace_s3DeleteFails_confirmStillSucceeds() { /* deleteObject throws SdkClientException → ConfirmUploadResponse; old row gone */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" 2>&1 | tee /tmp/u3-t6.txt`. Expected: compile failure (`single()`, `slotKey` and `lockOwnerSlot` are not defined). After stubs, the parameterized index test, `avatarReplace_onConfirm…` and both concurrency tests fail. `requestedRowBesideTheCurrentOne_isAllowed` is a guard.
- [ ] **Step 3: Implement** the Files list and Interfaces above. `ddl-auto: validate` ignores indexes, so the repository test is the proof.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest" --tests "com.wilton.playground.ModularityTests"`. Expected: PASS, including `profilePicture_returnsNewestConfirmed`.
- [ ] **Step 5: Commit**

```bash
git add src/main/resources/db/migration/V1__initial_schema.sql src/main/java/com/wilton/playground/resource/domain/UploadPurpose.java src/main/java/com/wilton/playground/resource/repository/ResourceMetadataRepository.java src/main/java/com/wilton/playground/resource/service/ResourceService.java src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java src/main/java/com/wilton/playground/resource/controller/ResourceController.java src/main/resources/graphql/schema.graphqls src/test/java/com/wilton/playground/resource/repository/ResourceMetadataRepositoryTest.java src/test/java/com/wilton/playground/resource/domain/UploadPolicyTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplConfirmTest.java src/test/java/com/wilton/playground/integration/ResourceConfirmIntegrationTest.java src/test/java/com/wilton/playground/integration/GameRowLockGate.java
git commit -m "feat(resource): replace single-purpose uploads on confirm under an owner lock and a partial unique index" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 7: Serve with the verified type and an encoded disposition; classify by category (D13, D14, D16)

**Seat:** `design` for the SDL docs.

**Files:**
- Create: `J:resource/domain/ContentDispositions.java`, `T:resource/domain/ContentDispositionsTest.java`
- Create: `T:resource/service/impl/ResourceServiceImplDownloadTest.java` (same setup as `ResourceServiceImplDeleteTest`)
- Modify: `J:resource/service/S3StorageClient.java:50-62`, `J:resource/service/impl/ResourceServiceImpl.java:184-192`
- Modify: `J:resource/controller/converter/ResourceMetadataToResourceGraphQLDto.java:14`, `J:core/service/impl/GameMediaServiceImpl.java:416-424`
- Modify `G:resource.graphqls`:
  - `:23-26` `size` doc: `The stored file's size in bytes, measured when the upload was confirmed.`
  - `:27` `mimeType` gets the doc `The verified type, detected from the stored bytes at confirm.`
  - `:28-30` `downloadUrl` doc: `Presigned download URL. Ephemeral — generated on demand by the resolver. Served inline with the verified Content-Type and the filename.`
- Test: `T:resource/service/S3StorageClientTest.java` (real presigner), `T:resource/controller/converter/ResourceMetadataToResourceGraphQLDtoTest.java`, `T:core/service/impl/GameMediaServiceImplTest.java`

**Interfaces:**
- Produces: `public final class ContentDispositions`, with `public static String inline(String filename)`. The filename's extension is already the stored format's (Task 5), so this only caps and encodes. The algorithm is not determined by the signature:
  1. `name` = `filename`. If its UTF-8 length exceeds 150 bytes, cut its base (the text before the last `.`, or the whole name if there is none) on a code-point boundary, so that base + extension ≤ 150 bytes (DS-M8).
  2. `fallback`: map each code point of `name` to itself if it is in `0x20..0x7E` and is not `"`, `\` or `%`; otherwise map it to `_`.
  3. `encoded`: take the UTF-8 bytes of `name`. Keep RFC 8187 `attr-char` (`A-Z a-z 0-9 ! # $ & + - . ^ _ ` | ~`) as is; write every other byte as `%XX` (uppercase hex).
  4. Return `inline; filename="<fallback>"; filename*=UTF-8''<encoded>`.
- Changes: `String S3StorageClient.generatePresignedDownloadUrl(String key, String contentType, String contentDisposition)` sets `responseContentType` and `responseContentDisposition`.
- Changes: `generateDownloadUrl` resolves `FileFormat.fromMime(row.getMimeType()).orElseThrow(IllegalStateException::new)` and passes `format.mimeType()` and `ContentDispositions.inline(row.getFilename())`.
- Changes: the converter and `determineMediaTypeFromMime` follow D14.

- [ ] **Step 1: Write the failing tests**

```java
// ContentDispositionsTest: one assertion per row
// "photo.png"         → inline; filename="photo.png"; filename*=UTF-8''photo.png
// "résumé.png"        → inline; filename="r_sum_.png"; filename*=UTF-8''r%C3%A9sum%C3%A9.png
// "a\"b\\c;d.png"     → inline; filename="a_b_c;d.png"; filename*=UTF-8''a%22b%5Cc%3Bd.png
// "😀.png"            → inline; filename="_.png"; filename*=UTF-8''%F0%9F%98%80.png
// "a\r\nb.png"        → inline; filename="a__b.png"; filename*=UTF-8''a%0D%0Ab.png   (header injection cannot occur)
// "clip.mov"          → inline; filename="clip.mov"; filename*=UTF-8''clip.mov
@Test void longName_isCappedAt150Utf8Bytes_onACodePointBoundary_keepingTheExtension() {
  // "😀".repeat(100) + ".png": the decoded filename* is ≤ 150 bytes, ends ".png", has no lone surrogate
}
@Test void everyOutput_isPrintableAscii() { /* each row above matches ^[\x20-\x7E]*$ */ }

// S3StorageClientTest (real presigner)
@Test void downloadUrl_signsResponseContentTypeAndDisposition() {
  // parse the query; URL-decode response-content-type == "image/png"; response-content-disposition is present;
  // X-Amz-SignedHeaders == "host"
}
@Test void downloadUrl_withHostileFilename_carriesTheEncodedDispositionVerbatim() {
  // d = ContentDispositions.inline("a\"b;é\r\n😀.png"); URL-decode response-content-disposition from the query;
  // it equals d and matches ^[\x20-\x7E]*$   (DS-I5)
}

// ResourceServiceImplDownloadTest
@Test void generateDownloadUrl_passesStoredTypeAndInlineDisposition() { }
@Test void generateDownloadUrl_unparseableStoredType_throwsIllegalState() { }

// ResourceMetadataToResourceGraphQLDtoTest
@Test void image_isImageResource() { /* image/gif (guard) */ }
@Test void video_isFileResource() { /* video/webm (guard) */ }
@Test void unknownType_isFileResource() { /* image/svg+xml: red first, because startsWith("image/") */ }

// GameMediaServiceImplTest
@Test void confirmUploadedMedia_unparseableType_throwsIllegalState() { /* red first (DS-I5) */ }
@Test void confirmUploadedMedia_quicktime_isVideo() { /* guard */ }
@Test void confirmUploadedMedia_gif_isImage() { /* guard */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest" 2>&1 | tee /tmp/u3-t7.txt`. Expected: compile failure (`ContentDispositions` is not defined). After stubs, the following go red first: `unknownType_isFileResource`, `confirmUploadedMedia_unparseableType_throwsIllegalState`, the download tests and the ContentDispositions rows. The labelled guards already pass.
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest"`. Their `downloadUrl` reads go through the mocked `presignGetObject`; if one returns null, stub it in `UploadTestFixtures.stubPresign()`. Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/domain/ContentDispositions.java src/main/java/com/wilton/playground/resource/service/S3StorageClient.java src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java src/main/java/com/wilton/playground/resource/controller/converter/ResourceMetadataToResourceGraphQLDto.java src/main/java/com/wilton/playground/core/service/impl/GameMediaServiceImpl.java src/main/resources/graphql/resource.graphqls src/test/java/com/wilton/playground/resource/domain/ContentDispositionsTest.java src/test/java/com/wilton/playground/resource/service/S3StorageClientTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplDownloadTest.java src/test/java/com/wilton/playground/resource/controller/converter/ResourceMetadataToResourceGraphQLDtoTest.java src/test/java/com/wilton/playground/core/service/impl/GameMediaServiceImplTest.java
git commit -m "feat(resource): serve uploads with the verified type and an RFC 6266 inline disposition; classify by category" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 8: Stale cleanup skips locked rows and keeps rows whose object delete failed (D10, D18)

**Seat:** `database-reviewer` for the lock hint and the kept-row rule.

**Files:**
- Create: `J:resource/service/dto/DeleteOutcome.java`
- Modify: `J:resource/repository/ResourceMetadataRepository.java:45-51` (the `@QueryHints` on `findWithLockByResourceStatusAndCreatedDateBefore`, and its Javadoc: "Skips rows another transaction holds, such as a confirm in flight; they are retried next run.")
- Modify: `J:resource/service/S3StorageClient.java:91-103`, `J:resource/service/impl/ResourceServiceImpl.java:274-299, 340-343`, `J:resource/service/ResourceService.java` (the `cleanupStaleResources` Javadoc)
- Test: `T:resource/service/S3StorageClientTest.java`, `T:resource/service/impl/ResourceServiceImplDeleteTest.java:215-229`, `T:integration/StaleResourceCleanupIntegrationTest.java:84-123, 141-150`

**Interfaces:**
- Produces: `record DeleteOutcome(Set<String> failedKeys, Set<String> errorCodes)` in `J:resource/service/dto/`, holding the keys in `DeleteObjectsResponse.errors()` and their distinct `S3Error.code()` values.
- Changes: `DeleteOutcome S3StorageClient.deleteObjects(List<String> keys)`, with the `CLEANUP` budget. It returns an empty outcome when `keys` is empty (no call made). A thrown `S3Exception` still propagates and rolls the run back, as today.
- Changes: `cleanupStaleResources`. Per batch:
  1. `outcome = deleteBackingFiles(batch)`; `failed = outcome.failedKeys()`
  2. **always** `deleteAll(rowsWhoseKeyIsNotFailed)`, possibly an empty list; count only those rows
  3. if `failed` is non-empty, log `stale_object_delete_failed count={} codes={}` with `outcome.errorCodes()`

  Paging still advances from the batch's last row.
- Changes: the Javadoc adds: "Locked rows are skipped. Rows whose object S3 failed to delete are kept and retried next run; a kept row stays confirmable."

- [ ] **Step 1: Write the failing tests**

```java
// S3StorageClientTest
@Test void deleteObjects_returnsTheKeysAndCodesS3ReportedAsFailed() { /* errors [S3Error key "k2" code "AccessDenied"] → failedKeys {"k2"}, errorCodes {"AccessDenied"} */ }
@Test void deleteObjects_noKeys_makesNoCall() { /* verifyNoInteractions(s3Client); outcome empty */ }
@Test void deleteObjects_carriesTheCleanupBudget() { /* 8s call, 5s attempt */ }

// ResourceServiceImplDeleteTest (DS-I1, DB-M2)
@Test void cleanupStaleResources_deletesObjectsThenRows() {
  // migrated: inOrder.verify(repo).deleteAll(List.of(row)) (was deleteAll(batch))
}
@Test void cleanupStaleResources_allKeysFailed_deletesNoRows() {
  // when(s3.deleteObjects(List.of(KEY))).thenReturn(new DeleteOutcome(Set.of(KEY), Set.of("AccessDenied")));
  // deleted == 0; verify(repo).deleteAll(List.of())   (the migrated test stubs an empty DeleteOutcome: Mockito would return null)
}

// StaleResourceCleanupIntegrationTest
@Test void lockedRow_isSkipped_andTheRestAreDeleted() throws Exception {
  // replaces rowPromotedByConfirmFirst_isSkipped_andTheRestAreStillDeleted (D18):
  // seed BATCH_SIZE + 3; hold the second row's lock with GameRowLockGate.forResourceMetadata;
  // run cleanupStaleResources to completion WHILE the lock is held → returns BATCH_SIZE + 2;
  // the locked row is still present and REQUESTED; its key is not in deletedKeyBatches. Release the gate.
  // (Without SKIP LOCKED the call blocks and fails on lock_timeout; R3.) Delete awaitCleanupBlockedOnRowLock if unused.
}
@Test void perKeyDeleteFailure_keepsThatRow_deletesTheRest() {
  // seed 3; the deleteObjects answer reports an error for one key; returns 2; that row remains REQUESTED
}
@Test void keptRow_isDeletedOnTheNextRun() {
  // first run reports the key as failed (row kept); second run with S3 OK deletes it (DB-M3)
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.S3StorageClientTest" --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplDeleteTest" --tests "com.wilton.playground.integration.StaleResourceCleanupIntegrationTest" 2>&1 | tee /tmp/u3-t8.txt`. Expected: compile failure (`deleteObjects` returns `void`). Then `lockedRow_isSkipped…` fails with a lock timeout, and `perKeyDeleteFailure…` deletes all 3.
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass** (same command). Expected: PASS, including `moreThanOneBatch_deletesEveryStaleRow_andEachObjectOnce`.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/service/dto/DeleteOutcome.java src/main/java/com/wilton/playground/resource/repository/ResourceMetadataRepository.java src/main/java/com/wilton/playground/resource/service/S3StorageClient.java src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java src/main/java/com/wilton/playground/resource/service/ResourceService.java src/test/java/com/wilton/playground/resource/service/S3StorageClientTest.java src/test/java/com/wilton/playground/resource/service/impl/ResourceServiceImplDeleteTest.java src/test/java/com/wilton/playground/integration/StaleResourceCleanupIntegrationTest.java
git commit -m "fix(resource): stale cleanup skips locked rows and keeps rows whose object delete failed" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 9: U3 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code`. Expected: exit 0.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee /tmp/u3-all.txt`. Expected: all pass, including `ModularityTests`, `SchemaConventionsTest` and every Cerbos-backed suite. Record total and passed.
- [ ] **Step 4: Scope checks.** Each must hold:
  - `git diff main --stat -- cerbos/policies src/main/java/com/wilton/playground/configuration/S3Configuration.java src/main/java/com/wilton/playground/core/package-info.java src/main/java/com/wilton/playground/notification/package-info.java src/main/java/com/wilton/playground/resource/package-info.java` is empty.
  - `git diff main -- build.gradle.kts` is empty (D3 amended: no Tika).
  - `grep -rn "objectExists\|generatePresignedUploadUrl\|isAllowedUntilU3\|getLast()" src/main/java/com/wilton/playground/resource src/test/java/com/wilton/playground/resource` has no hits.
  - `grep -rn "isolation\s*=" src/main` has no hits (D7).
  - `grep -rnE "LEAGUE_LOGO.*guard|TARGET_ARCHIVED|logoResourceId" src/main/java/com/wilton/playground/resource` has no new hits.
  - `grep -n "resource_metadata_single_current_uidx" src/main/resources/db/migration/V1__initial_schema.sql` has one hit.
  - `grep -rn "getGameMedia\|getResourcesByOwner(" src/main/java/com/wilton/playground/resource/service/ResourceService.java` still hits.
- [ ] **Step 5: Phase 4 greps** (`VER`). No new hits for `System\.out\.print` or `password\s*=\s*"\|sk-\|api_key`. New `e\.getMessage()` hits appear only on `UploadRejectedException` in the three controllers.
- [ ] **Step 6: Phase 5 diff review** (`git diff --stat main...`). Checklist:
  - Every new `log.` line contains no `key`, `url`, `filename` or header value.
  - Every `S3StorageClient` call made under a row lock carries the `CONFIRM` or `CLEANUP` budget.
  - No `try`/`catch` of `UploadRejectedException` outside the three controllers.
  - No S3 call precedes an authorization check in `confirmUploadedMedia` or `sendChatMessage`.
  - `replaceCurrent` uses `deleteAllInBatch`.
  - No wildcard imports.
- [ ] **Step 7: PR description.** It contains:
  - the VERIFICATION REPORT
  - **Dev DB:** V1 was edited in place (partial unique index). Drop and recreate the dev database before running this branch.
  - **Lockstep:** the PUT contract changes; this PR and W-U3 merge back to back (W-U3 "Merge order"). Until W-U3 merges, every client PUT fails with 403.
  - **D1 result:** the signed headers and query parameters as observed, and any forwarded extra header. On D1-F: that `SIZE_MISMATCH` shipped, and the exposure of up to 5 GB per URL and about 1 TB per user per hour until the nightly cleanup.
  - D2 (no MinIO test), D6 (S3 under the lock with per-request budgets; the worst case and the pool residual), D7 (advisory lock; READ COMMITTED) and D18 (SKIP LOCKED), one line each.
  - The PO-U3-1 to PO-U3-5 defaults taken, plus any Task 3 rare rows changed under PO-U3-3 (known false rejects).
  - **Accepted residuals:** Remove during replace gives a top-level error (D7); a stale row confirmed during the 02:00 run can time out (D6); a failed after-commit delete is a permanent orphan (D10).
  - **Before anything is deployed:** bucket CORS must allow `content-type`, `if-none-match` and any D1-forwarded header on PUT; a bucket policy should deny `s3:PutObject` without `s3:if-none-match`; do one manual 403/412 check against real S3.
  - **Not deleted, flagged for later:** the dead code U2 flagged; `resource_metadata_cleanup_idx`, which the planner ignores (replace with `(resource_status, id)` or drop it; DB-M7).

  Per team rule it does not link `.claudedoc` files. Mark ready only when the report says READY.

---

## W-U3: Client PR

**Goal:** Send the server's upload headers, treat a 412 as already uploaded, show copy for `UploadRejectedError`, and stop deleting the old avatar.

**Merge order (lockstep, D17):**
1. Implement W-U3 while U3 is in review, against a schema generated from the U3 worktree. Run the body of `npm run schema:sync` with `BK=../playground-backend-u3` in place of `../playground-backend` (the script hard-codes `BK`). Commit the generated file in W1. This commits a schema before its backend merges, which departs from C10's letter. Step 4's re-sync from `main` restores C10's intent.
2. Both PRs reach READY: U3 Task 9 and W-U3 Task W4, including the bare three-browser Playwright run.
3. Merge U3. Pull `../playground-backend` to `main`. Per the local-only rule, that is the "deployed" gate.
4. In W-U3, check that `git -C ../playground-backend status --porcelain -- src/main/resources/graphql` is empty and that `git -C ../playground-backend rev-parse HEAD` equals `origin/main` (the sync reads the working tree). Then run `npm run schema:sync`. `git diff schema.graphqls` must be empty; if it is not, commit the change and re-run `npm test`. Push, then merge W-U3 straight away.

Between steps 3 and 4 the client's PUT fails (403). Nothing is deployed, so this is a local-only window of minutes.

**What the client must send after U3:**
- A `PUT` to `uploadUrl` whose headers are exactly `uploadHeaders` (today `content-type: <canonical>` and `if-none-match: *`), and nothing derived from `file.type`.
- A body that is the `File` itself. The browser sets `Content-Length` to `file.size`, which equals the declared `size`.
- A `412` means "already stored": confirm. Any other non-2xx is a failure.
- Never `deleteResource` the previous avatar; confirm replaces it.

**What U3 does to the unmodified client:**

| Backend change | Breaks the client? | Evidence | W-U3 action |
|---|---|---|---|
| `If-None-Match` and `Content-Length` signed | **Yes.** The PUT lacks `If-None-Match` → 403 → "Failed to upload" | `W:src/lib/s3-upload.ts:10-16` | Task W1 |
| `uploadHeaders` added | No. The field is unselected | `actions.ts:63` | Task W1 |
| `UploadRejectedError` on the three confirm unions | No crash. `errorFragment` turns it into the generic `saveFailed` toast, or the server message for chat | `actions.ts:146-149, 182-188`; `chat/actions.ts:450` | Task W2 |
| Missing object is now `NOT_UPLOADED`, not `ResourceNotFoundError` | No. Same toast | as above | Task W2 |
| Confirm replaces the avatar | No. The client's follow-up `deleteResource(old)` gets `ResourceNotFoundError` and only `console.warn`s | `profile-avatar.tsx:128-136` | Task W3 |
| MIME aliases accepted | No. The client still rejects `video/x-m4v` | `W:src/lib/upload-validation.ts:20-24` | Task W1 |
| Stored filename takes the detected extension | No. `Resource.filename` is display only | code | none |

### Task W1: Sync the schema; PUT with `uploadHeaders`; 412 means uploaded; accept `.m4v`

**Files:**
- Modify: `W:schema.graphqls` (generated; see Merge order step 1)
- Modify: `W:src/lib/types/resource.ts` (add `UploadHeader`), `W:src/lib/s3-upload.ts`
- Modify: `W:src/app/[locale]/upload/actions.ts:17-26, 63, 95-99`
- Modify: `W:src/components/profile/profile-avatar.tsx:112-115`, `W:src/components/game/game-media-gallery.tsx:141`, `W:src/components/chat/conversation-view.tsx:421` (pass `uploadHeaders`)
- Modify: `W:src/lib/upload-validation.ts:20-24` (add `"video/x-m4v"`)
- Modify: `W:tests/fixtures/mock-data/chat.ts:179-189` (`uploadHeaders: [{ name: "content-type", value: "image/png" }, { name: "if-none-match", value: "*" }]`), `W:tests/pages/chat.spec.ts:185-193, 219-221`
- Create: `W:__tests__/lib/s3-upload.test.ts`
- Test: `W:__tests__/[locale]/upload/actions.test.ts`, `W:__tests__/lib/upload-validation.test.ts`, `W:__tests__/components/game/game-media-gallery.test.tsx`

**Interfaces:**
- Produces: `export interface UploadHeader { name: string; value: string }` in `src/lib/types/resource.ts`.
- Changes: `uploadToS3(file: File, uploadUrl: string, uploadHeaders: UploadHeader[]): Promise<{ success: boolean }>`.
  - Headers are `Object.fromEntries(uploadHeaders.map((h) => [h.name, h.value]))`, and no `Content-Type` from `file.type`.
  - `response.ok || response.status === 412` → success, with the comment `// 412: the write-once URL already holds this upload (e.g. a retried PUT); confirm it.`
  - Otherwise, or on a thrown error, → failure.
- Changes: the success branch of `RequestUploadResult` gains `uploadHeaders: UploadHeader[]`. The `RequestUploadResponse` selection adds `uploadHeaders: { name: true, value: true }`.

- [ ] **Step 1: Write the failing tests**

```ts
// s3-upload.test.ts (vi.stubGlobal("fetch", …))
it("sends uploadHeaders verbatim and nothing from file.type", async () => { /* file type image/jpg; header content-type image/jpeg */ });
it("treats 412 as uploaded", async () => {});
it("fails on 403", async () => {});
it("fails when fetch throws", async () => {});

// actions.test.ts
it("selects uploadHeaders on requestUpload", () => { /* validateOperation("mutation", callArg) against the committed schema */ });
it("returns uploadHeaders on success", async () => {});

// upload-validation.test.ts
it("accepts video/x-m4v for gameMedia and chatMedia, with the 100 MB limit", () => {});
it("rejects video/x-m4v for profilePicture", () => {});

// game-media-gallery.test.tsx (DS-M9)
it("passes the request's uploadHeaders to uploadToS3", async () => { /* toHaveBeenCalledWith(file, url, headersFromRequest) */ });
```

  And in `chat.spec.ts`: capture `route.request().headers()["if-none-match"]` and assert `"*"`. The existing `putContentType` assertion stays `image/png`, now sourced from the mock's `uploadHeaders`.
- [ ] **Step 2: Run:** `npm test -- --run __tests__/lib/s3-upload.test.ts __tests__/\[locale\]/upload __tests__/lib/upload-validation.test.ts __tests__/components/game/game-media-gallery.test.tsx 2>&1 | tee /tmp/wu3-w1.txt`. Expected: FAIL (the new header behaviour and the selection are missing).
- [ ] **Step 3: Implement** the Files list and Interfaces above.
- [ ] **Step 4: Run** the Step 2 command, plus `npx tsc --noEmit 2>&1 | tee /tmp/wu3-w1-tsc.txt` and `npx playwright test --project=chromium tests/pages/chat.spec.ts 2>&1 | tee /tmp/wu3-w1-pw.txt`. Expected: PASS, including "a captioned media message can be sent".
- [ ] **Step 5: Commit** with subject `feat(upload): PUT with the server's upload headers; treat 412 as uploaded`.

### Task W2: Show copy for `UploadRejectedError` on every confirm path (PO-U3-1)

Load `web-design-guidelines` for the copy and `json-to-graphql-query-guidelines` for the selection.

**Files:**
- Modify: `W:src/lib/upload-errors.ts`
- Modify: `W:src/app/[locale]/upload/actions.ts:28-34, 146-149, 161-162, 182-188, 200-201`, `W:src/app/[locale]/chat/actions.ts:414-466`
- Modify: `W:src/components/profile/profile-avatar.tsx:122-126`, `W:src/components/game/game-media-gallery.tsx:147-152`, `W:src/components/chat/conversation-view.tsx:429-438`
- Modify: `W:messages/en.json` (`profile.picture.errors`, `game.media.errors`, `chat.media.errors`)
- Test: `W:__tests__/lib/upload-errors.test.ts`, `W:__tests__/[locale]/upload/actions.test.ts`, `W:__tests__/[locale]/chat/actions.test.ts`, `W:__tests__/components/game/game-media-gallery.test.tsx`

**Interfaces:**
- Produces, in `upload-errors.ts`:

```ts
export type UploadRejectionReason = "NOT_UPLOADED" | "CONTENT_MISMATCH"; // D1-F: | "SIZE_MISMATCH"
/** Copy key for a confirm-time rejection, or null to fall back to the path's existing message. */
export function uploadRejectionCopyKey(
  reason: UploadRejectionReason | null | undefined,
): "notUploaded" | "contentMismatch" | null;
```

- **D1-F only:** if U3 shipped `SIZE_MISMATCH`, add it to the type and map it to `contentMismatch` (the user's remedy is the same: choose the file again). Add a test row for it.
- Changes:
  - `confirmUpload`, `confirmGameMediaUpload` and `sendMediaMessage` add `{ __typeName: "UploadRejectedError", reason: true }` to `__on`.
  - The failure branches add `rejectionReason: UploadRejectionReason | null`, read from the raw union as `retryAfterSeconds` is (`actions.ts:91`). `sendMediaMessage`'s return type gains `rejectionReason?: UploadRejectionReason | null`.
  - In each call site, `const key = uploadRejectionCopyKey(result.rejectionReason)`. If `key` is set, toast `t(`errors.${key}`, …)` (`media.errors.` in chat; gallery passes `{ filename: file.name }`). Otherwise keep today's behaviour: `saveFailed`, or `handleSendError` in chat.
- New copy (PO-U3-1):

| Key | `game.media.errors` | `chat.media.errors` | `profile.picture.errors` |
|---|---|---|---|
| `notUploaded` | {filename} didn't finish uploading. Try again. | The file didn't finish uploading. Try again. | The photo didn't finish uploading. Try again. |
| `contentMismatch` | {filename} isn't a valid image or video file. | This file isn't a valid image or video. | This file isn't a valid JPEG, PNG, or WebP image. |

- [ ] **Step 1: Write the failing tests**

```ts
// upload-errors.test.ts
it("maps NOT_UPLOADED and CONTENT_MISMATCH, and null/undefined to null", () => {});

// actions.test.ts and chat/actions.test.ts
it("selects reason on UploadRejectedError for confirmUpload, confirmGameMediaUpload and sendMediaMessage", () => { /* validateOperation */ });
it("returns rejectionReason CONTENT_MISMATCH", async () => {});

// game-media-gallery.test.tsx
it("shows the contentMismatch copy when confirm is rejected", async () => {});
it("keeps saveFailed for other confirm failures", async () => {});
```

- [ ] **Step 2: Run:** `npm test -- --run __tests__/lib/upload-errors.test.ts __tests__/\[locale\]/upload __tests__/\[locale\]/chat __tests__/components/game 2>&1 | tee /tmp/wu3-w2.txt`. Expected: FAIL (`uploadRejectionCopyKey` is not exported; the selection is missing). `keeps saveFailed…` is a guard.
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run** the Step 2 command. Expected: PASS.
- [ ] **Step 5: Commit** with subject `feat(upload): show specific copy when the server rejects uploaded bytes`.

### Task W3: The server replaces the avatar; drop the client delete

**Files:**
- Modify: `W:src/components/profile/profile-avatar.tsx:128-136`. Delete step 4 and renumber the comments. `deleteResource` stays imported for "Remove photo" (`:157`).
- Create: `W:__tests__/components/profile/profile-avatar.test.tsx` (mock the actions, `uploadToS3` and `toast` as `game-media-gallery.test.tsx:12-17` does)

- [ ] **Step 1: Write the failing tests**

```tsx
it("does not delete the previous picture after a successful upload", async () => { /* deleteResource not called; new picture shown */ });
it("passes the request's uploadHeaders to uploadToS3", async () => { /* toHaveBeenCalledWith(file, url, headersFromRequest) (DS-M9) */ });
it("still deletes the picture on Remove", async () => { /* deleteResource called with the current id */ });
```

- [ ] **Step 2: Run:** `npm test -- --run __tests__/components/profile/profile-avatar.test.tsx 2>&1 | tee /tmp/wu3-w3.txt`. Expected: the first test FAILS (`deleteResource` was called). The other two are guards after W1.
- [ ] **Step 3: Implement** the Files list.
- [ ] **Step 4: Run** the Step 2 command. Expected: PASS.
- [ ] **Step 5: Commit** with subject `fix(profile): let the server replace the old avatar on confirm`.

### Task W4: W-U3 ready gate

- [ ] **Step 1:** `npm run lint`, `npm run build`, `npm test 2>&1 | tee /tmp/wu3-unit.txt`. Expected: all pass.
- [ ] **Step 2:** `npx playwright test 2>&1 | tee /tmp/wu3-pw.txt` (bare, all three browsers, once before ready). Expected: all pass.
- [ ] **Step 3:** These must hold:
  - `grep -rn "\"Content-Type\": file.type" src` has no hits.
  - `grep -n "deleteResource(oldResource" src/components/profile/profile-avatar.tsx` has no hits.
  - `git diff main --stat -- schema.graphqls` shows only the U3 changes.
- [ ] **Step 4: PR description.** It covers:
  - the lockstep dependency on backend U3 and the Merge order
  - that `schema.graphqls` was generated from backend `main` after U3 merged
  - the PO-U3-1 copy

  No `.claudedoc` links; it ends with the Claude Code line.

---

## Later PRs

- **U4:**
  - logo arms and guards; remove the `isLogo` startup exemption
  - `UploadTargetNotFoundError` / `UploadNotPermittedError` on `ConfirmUploadResult` and `DeleteResourceResult` (U2 D6)
  - `TARGET_ARCHIVED`
  - `logoResourceId` removal
  - logo resolvers through `getCurrentByOwners`, which logo replacement already uses (Task 6)
  - for single purposes, `deleteResource` takes `lockOwnerSlot` first (D7 residual)
- **Before anything is deployed:**
  - bucket CORS allowing `content-type`, `if-none-match` and any D1-forwarded header on PUT
  - a bucket policy denying `s3:PutObject` without `s3:if-none-match`
  - one manual check against real S3: wrong length → 403, second PUT → 412 (D2)
- **Later:**
  - an app-wide retryable classification for `PessimisticLockingFailureException` (D6)
  - a bulkhead (bounded semaphore) around confirm verification, or two-phase confirm, if the D6 pool residual ever shows
  - a `DELETING` tombstone status swept by the D10 retry, if orphans from after-commit deletes ever matter
  - an animation rule for single purposes, if PO-U3-5 is answered "reject"
  - on D1-F only: a presigned POST with `content-length-range`
  - EXIF stripping for single-purpose JPEGs
  - the quarantine prefix if write-once ever has to be dropped
  - replacing or dropping `resource_metadata_cleanup_idx` (DB-M7)
  - the U2 dead-code chore
  - the graphql-best-practice skill update

## Self-review notes

- **Spec coverage** (review §5 U3, plan-U2 Later, brief follow-ups, both plan reviews):
  - signed-headers test first, with the query-parameter check and the narrowed stop rule → Task 1 (D1)
  - `uploadHeaders` without `expiresAt` → Task 2 (D15); normalization and aliases → Task 2 (D12)
  - HEAD + ETag-bound ranged GET + the hand-rolled sniffer, with the mainstream stop gate and APNG → Tasks 3–4 (D3)
  - per-request S3 budgets → Task 4 (D6)
  - delete-on-mismatch → Task 4 (D5)
  - trimmed `UploadRejectedError` in all three unions → Task 5
  - stored filename follows the detected format → Task 5 (D13)
  - SINGLE replace (READ COMMITTED, MANDATORY slot, final-owner key, bulk delete before promote, after-commit delete) → Task 6 (D7)
  - partial unique index, and deleting the `…UntilU3` test → Task 6 (D8)
  - `getCurrentByOwners` → Task 6 (D9)
  - GET `response-content-type` / `-disposition`, RFC 6266 `filename*` and the 150-byte cap → Task 7 (D13)
  - converter by category → Task 7 (D14)
  - row lock vs S3 I/O, the waiters, and what a `lock_timeout` waiter sees → D6
  - `deleteObjects` per-key errors and SKIP LOCKED → D10, D18, Task 8
  - MinIO → D2; Tika artifact, license and version → D3; merge order → D17 and W-U3
  - D1-F completeness → Tasks 1, 2, 5, 9 and W2
  - client: headers + 412 + wiring tests → W1, W3; reason copy → W2; avatar delete removed → W3; no limit alignment (W-U2 did it)
  - animated avatars → PO-U3-5
- **Review §5 U3 tests:**
  - presign signed-headers → T1
  - sniff matrix (HTML as JPEG, PNG as JPEG stored as PNG, HEIC, MP4/MOV/M4V brands, WebM vs MKV, MOV without ftyp, APNG) → T3, T4
  - NOT_UPLOADED keeps the row and retry succeeds → T5
  - mismatch deletes the object and keeps the row → T4, T5
  - two concurrent avatar confirms, with and without a current avatar → T6; replaced object deleted after commit → T6
  - partial unique index → T6
  - MinIO 403/412 → declined (D2)
- **Tests that could not fail (DS-I5)** are replaced, or labelled as guards: the hostile-filename test now decodes and compares; `prefixShorterThanWindow` is dropped (R5); the game-media and converter guards are labelled, with a red-first test beside each.
- **Review Focus:** each of the five lines names a test in T3, T5, T6, T7 or W1.
- **Type consistency:** defined once and reused by name:
  - `PresignedUpload(url, headers)`, `UploadHeader(name, value)`, `PresignedUrlResponse(url, headers, key, resourceId)`
  - `S3StorageClient.{presignUpload, head, readPrefix, deleteRejectedObject, deleteObject, generatePresignedDownloadUrl(key, contentType, contentDisposition), deleteObjects → DeleteOutcome(failedKeys, errorCodes)}`, budgets `CONFIRM`/`AFTER_COMMIT`/`CLEANUP`
  - `StoredObject(size, eTag)`
  - `FormatSniffer.{sniff, WINDOW_BYTES}`, `UploadVerifier.verify → VerifiedUpload(format, size)`
  - `UploadRejectedException.getReason`, `UploadRejectionReason.{NOT_UPLOADED, CONTENT_MISMATCH}`, `UploadRejectedError(message, reason)`
  - `UploadFilenameSanitizer.withExtension`, `ContentDispositions.inline(filename)`
  - `UploadPurpose.{single, slotKey}`
  - `ResourceMetadataRepository.lockOwnerSlot(String slotKey)`, `ResourceService.getCurrentByOwners`
  - `GameRowLockGate.forOwnerSlot`
  - `UploadTestFixtures.stubStoredObject`, `SniffFixtures.*` (including `apng`)
  - client: `UploadHeader`, `uploadToS3(file, url, headers)`, `uploadRejectionCopyKey`, `rejectionReason`
- **Commit greenness:**
  - T1 changes the presign, but the integration stubs echo headers, so every suite stays green.
  - T2 is additive in SDL.
  - T3 and T4 add unused beans. T4's `deleteObject` budget is behaviour-neutral under mocks.
  - T5 is the behaviour change, and migrates the three `objectMissing` tests and the `objectExists` unit uses in the same commit.
  - T6 is the only V1 edit, and rewrites the replace test in the same commit.
  - T7 is additive.
  - T8 migrates `ResourceServiceImplDeleteTest` and the cleanup race test in the same commit.
  - On the client, W1 must merge with U3 (D17); W2 and W3 are additive.
- **Proportion:** code bodies appear only where order or encoding decides behaviour: the verify order, the disposition algorithm, the advisory-lock query, the V1 index and the SDL.
