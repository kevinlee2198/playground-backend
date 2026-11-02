# Plan U2: database-reviewer pre-implementation review

Reviewed `.claudedoc/0105-upload-hardening/plan-U2.md` against backend `main` @ `2846fb2f`, as `database-reviewer` with `postgres-patterns` and `jpa-patterns`.

**Verdict: APPROVE WITH CHANGES.** The `purpose` column design, `CHECK`, owner index, D3 and the lock design are sound. Apply H1 and M1 before Task 2 starts. M2 is plan text plus one test. M3 is pre-existing and your call on timing.

**Counts: Critical 0, High 1, Medium 3, Low 9.**

**Not verified at runtime.** No tests were run. No `EXPLAIN` was run: this environment has no Docker and no Postgres (`localhost:5432` refused), so plan shapes below come from the schema, predicates and row-cardinality reasoning. The open-in-view answer comes from reading the Spring GraphQL 2.0.4 and Spring Boot 4.1.0 sources, not from a running server.

## Findings

### High

**H1. `game_media.resource_id` is an unindexed FK with `ON DELETE CASCADE` into `resource_metadata`, and O4 misses it.**
- `V1:1075` declares the FK. `V1:1078-1082` has no index led by `resource_id`. It is the only FK into `resource_metadata`.
- Every row deleted from `resource_metadata` fires the RI cascade, which looks up `game_media` by `resource_id`. Without an index that is a seq scan per deleted row.
- That covers `deleteResource`, `deleteForOwningModule`, and `cleanupStaleResources`, whose batches are 1,000 rows.
- Adding `resource_metadata` to the FK guard does not catch this, because the guard looks at FKs *declared on* the listed tables. This FK is declared on `game_media`.
- `game_media.user_id` has the same gap (`V1:1074`), though no code path hard-deletes users today. Adding `game_media` to the guard forces it too.

Fix in Task 2, after `V1:1082`:

```sql
CREATE INDEX game_media_user_idx ON game_media (user_id);
CREATE INDEX game_media_resource_idx ON game_media (resource_id) WHERE resource_id IS NOT NULL;
```

The partial predicate is usable by the RI query (`=` is strict, so it implies `IS NOT NULL`), and the guard already accepts exactly that predicate. See Q6 for the test edit.

### Medium

**M1. Task 10's D3 gate fails as soon as `key` is UNIQUE.**
`grep -n "UNIQUE" V1 | grep resource_metadata` must have no hits, and `CONSTRAINT resource_metadata_key_uq UNIQUE (key)` matches it. Plan edits:
- Task 10 Step 4: replace the check with `grep -n "UNIQUE INDEX.*resource_metadata" src/main/resources/db/migration/V1__initial_schema.sql` has no hits (D3).
- Task 2: replace "The cleanup and key indexes stay." with "The cleanup index stays. `resource_metadata_key_idx` is replaced by `resource_metadata_key_uq`."
- O4: mark it decided (below) and remove "O4 if the seat did not act on it" from Task 10 Step 7.

**M2. D2's "Each purpose implies one owner kind" is false for `CHAT_MEDIA`.**
- `owner_entity_id` is `chat_room.id` while REQUESTED and `chat_message.id` once PERMANENT (`ChatMessageServiceImpl:247` then `verifyAndPromote(pending, savedMessage.getId())`).
- Room ids and message ids come from separate sequences, so they overlap numerically.
- This is not a live collision. Every owner read pins PERMANENT (`ResourceServiceImpl:236,249,293`) and the only REQUESTED read is `lockPendingUpload`. But `resource_status` is what separates the two meanings, and nothing says so or tests it.
- It predates U2. D2 just removes the column name that hinted at it (`CHAT_MESSAGE` holding a room id).

Plan edits:
- D2: "Each purpose implies one owner kind, except that `CHAT_MEDIA` holds the room id while REQUESTED and the message id once PERMANENT."
- Task 2: add this Javadoc on `ResourceMetadata.ownerEntityId`: "USER_PROFILE_PICTURE: user id. GAME_MEDIA: game id. CHAT_MEDIA: chat room id while REQUESTED, chat message id once PERMANENT, so any CHAT_MEDIA read must filter on status. Logos: league, group or organization id."
- Task 2 tests, in `ResourceMetadataRepositoryTest`: `chatMediaRequestedRow_withRoomIdEqualToMessageId_isNotReturnedAsPermanent`.

**M3. Stale cleanup can delete a row a confirm just promoted (pre-existing; U1's row lock does not cover it).**
- `cleanupStaleResources` reads REQUESTED rows with no lock, calls `s3.deleteObjects`, then `deleteAll`.
- A confirm holding the row lock promotes and commits. The cleanup's `DELETE ... WHERE id = ?` then waits, re-checks only `id`, and deletes the PERMANENT row. The FK cascades away the new `game_media` row, and a chat message loses its resource.
- Likelihood is low: the job runs at 02:00 and needs a confirm arriving more than 60 minutes after the request, in the same seconds. The impact is silent loss of confirmed media.
- Fix: lock the batch, so a waiter re-evaluates `resource_status` and skips promoted rows, and a confirm arriving later finds nothing to lock.

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
Window<ResourceMetadata> findWithLockByResourceStatusAndCreatedDateBefore(
        ResourceStatus status, Instant threshold, ScrollPosition position, Limit limit, Sort sort);
```

- Waits stay bounded by the 10 s `lock_timeout`. A timeout fails that night's job and the next run retries. S3 can stay before the DELETE, since the lock keeps confirm out. Confirm the SQL emits `for no key update` with the keyset `Window` (not verified here); `GameRowLockGate` already has a `resource_metadata` mode for a race test.
- Recommendation: take it in Task 2, which already edits this repository and `deleteBackingFiles`. If the scope fence wins, add it to Task 10's "flagged for later" list. It does not block U2.

### Low

- **L1. Add a `resource_status` CHECK.** It has the same rationale as `purpose`, and drift already exists: `GameMediaRepositoryTest.insertResource` stores `'ACTIVE'`, which is not a `ResourceStatus` and would throw if Hibernate loaded the row. DDL in Q1. Fixture change: `'ACTIVE'` becomes `'PERMANENT'`.
- **L2. Nothing pins the enum to the CHECK.** D4 relies on the `CHECK` staying in step. Add `@ParameterizedTest @EnumSource(UploadPurpose.class) purposeCheck_acceptsEveryEnumValue`.
- **L3. Task 2 Step 3 overclaims.** `ddl-auto: validate` checks tables and columns. It does not compare indexes or `CHECK`s, so `@Index` is decorative. Reword to: "proves the columns agree; the pg_catalog FK guard covers indexes."
- **L4. `GameRepository` Javadoc.** It says transactions that "decide on `game_status`" take the lock first, and its exceptions list omits the media paths. `confirmUploadedMedia` is already such an exception and `GameMediaUploadGuard` joins it. Add one clause in Task 3: "game media request and confirm paths read status unlocked; the status check is advisory at request time and re-run at confirm."
- **L5. D3 wording.** See Q4: the failure is BAD_REQUEST, not INTERNAL_ERROR.
- **L6. O4's test-fix note is wrong.** See Q3: `GameMediaRepositoryTest.insertResource` needs no key change.
- **L7. The 1,000-member cap carries over.** `Scrollable.unbounded()` is limited to 1,000 and `chatRoomEnricher` uses only the first window. The guard mirrors it, so in a room over 1,000 members a later member reads as not-found. Pre-existing; mention it in the PR.
- **L8. Pre-existing, for Task 10's flagged list.** `deleteGame` cascades `game_media` but not `resource_metadata`, so PERMANENT rows and S3 objects are orphaned, and the cleanup job only takes REQUESTED rows. Also `@SchemaMapping downloadUrl` is one PK query per resource (`generateDownloadUrl`), an N+1 Task 2 keeps.
- **L9. Cleanup cadence.** The review calls it a "60-minute cleanup", but the threshold is 60 minutes and the job runs nightly (`QuartzConfiguration`, `0 0 2 * * ?`). A REQUESTED row and its bytes can live about 25 hours. No plan change.

## Q1. Types, nullability, CHECK, indexes

Types, nullability and the CHECK as planned are correct: `TEXT NOT NULL` plus `CHECK (... IN (...))` is the V1 convention, and the `_chk` suffix matches `game_result_audit_action_chk`. `storage_type` has no reader left once Task 2's branches go.

Final `resource_metadata` DDL, including H1, O4 and L1:

```sql
CREATE TABLE resource_metadata
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('resource_metadata_seq'),
    purpose            TEXT        NOT NULL,
    owner_entity_id    BIGINT      NOT NULL,
    user_id            BIGINT      NOT NULL REFERENCES playground_user (id),
    filename           TEXT        NOT NULL,
    key                TEXT        NOT NULL,
    size               BIGINT      NOT NULL DEFAULT 0,
    mime_type          TEXT        NOT NULL,
    resource_status    TEXT        NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,

    CONSTRAINT resource_metadata_key_uq UNIQUE (key),
    CONSTRAINT resource_metadata_purpose_chk CHECK (purpose IN
        ('USER_PROFILE_PICTURE','GAME_MEDIA','CHAT_MEDIA','LEAGUE_LOGO','GROUP_LOGO','ORGANIZATION_LOGO')),
    CONSTRAINT resource_metadata_status_chk CHECK (resource_status IN ('REQUESTED','PERMANENT'))
);

CREATE INDEX resource_metadata_owner_idx ON resource_metadata (purpose, owner_entity_id);
CREATE INDEX resource_metadata_cleanup_idx ON resource_metadata (resource_status, created_date);
CREATE INDEX resource_metadata_user_idx ON resource_metadata (user_id);
```

`resource_metadata_key_idx` (`V1:1049`) is deleted. Entity: add `@Index(name = "resource_metadata_user_idx", columnList = "user_id")` for parity with the other annotations.

Read paths after the change:

| Path | Predicate and sort | Index | Assessment |
|---|---|---|---|
| `User.profilePicture` batch, `ResourceController:136` | `purpose = ? AND owner_entity_id IN (...) AND resource_status = ? AND id > ? ORDER BY id LIMIT 1001` | `resource_metadata_owner_idx` | Equalities match. Status is a residual filter and the sort is explicit. Each owner has 1-2 rows until U3, so this is fine |
| `MediaChatMessage.resource` batch, `ChatMessageController:217` | same, with message ids | same | Fine: one PERMANENT row per message; REQUESTED rows under a colliding room id are filtered |
| `getResourcesByOwner`, `getGameMedia` | single owner, `ORDER BY` from `Scrollable` | same | No callers. A game could have many rows, so revisit if these gain one |
| Stale cleanup | `resource_status = ? AND created_date < ? [AND id > ?] ORDER BY id LIMIT 1001` | `resource_metadata_cleanup_idx` | Predicate matches. The sort is over stale rows only, nightly, and the rate limit bounds their growth |
| `findById`, `findByIdAndResourceStatus`, `findWithLockByIdAndResourceStatus` | PK | PK | Fine |

No index serves `ORDER BY id` for the IN batches. Appending `resource_status, id` to the owner index would not help: a multi-owner `IN` still needs a sort, and per-owner row counts are tiny. Keep the plan's index.

## Q2. `owner_entity_id` semantics, purpose collisions

Sound, with the M2 correction. `ResourceOwnerType` has exactly `USER`, `GAME`, `CHAT_MESSAGE`, which map one-to-one to `USER_PROFILE_PICTURE`, `GAME_MEDIA`, `CHAT_MEDIA`, so no query's filter widens or narrows. All readers were grepped: `ResourceServiceImpl`, `ResourceController:136`, `ChatMessageController:217`, and the Cerbos policy, which reads only `owner`. Task 2's `findByPurposeAndOwnerEntityIdIn_matchesPurposeOnly` covers cross-purpose isolation.

The real risk is within `CHAT_MEDIA`, room id versus message id, and only `resource_status` separates them (M2). Keys keep the room id after promotion, which is harmless. `owner_entity_id` can have no FK because it is polymorphic, so dangling ids are expected (L8).

## Q3. O4 decisions

| Item | Decision | Reason |
|---|---|---|
| `resource_metadata.user_id` unindexed FK | **Add `resource_metadata_user_idx`** | `DB-R` "always", and it costs one line while V1 is open |
| `resource_metadata_key_idx` | **Delete** | No reader anywhere; there is no `findByKey` in `src/main` |
| `key` UNIQUE | **Yes: `CONSTRAINT resource_metadata_key_uq UNIQUE (key)`, table constraint in the `_uq` style** | Two rows on one key would let deleting one destroy the other's bytes. Keys are UUID-based before and after Task 7, so production code cannot violate it. It replaces the existing index, so there is no net write cost |

Test fixes:
- **New tests in Task 2:** each added row needs a distinct `key`. `ResourceMetadataRepositoryTest.setUp` already uses `'uploads/f.bin'`, so `findByPurposeAndOwnerEntityIdIn_matchesPurposeOnly`, `secondPermanentProfilePicture_sameOwner_isAllowedUntilU3`, `purposeCheck_*` and M2's test must not reuse it. A shared helper taking `purpose, owner, status, key` is the simple route.
- **`GameMediaRepositoryTest.insertResource`: no key change needed, contrary to O4.** It has one caller (`:44`, in `setUp`), and `@DataJpaTest` rolls back per test, so the constant key is inserted once. It only needs the column changes Task 2 already lists.
- **`seedPendingUpload`:** already random per the plan. Integration flows use generated keys. `ResourceServiceImpl{Confirm,Delete}Test`'s `setKey(KEY)` is mock-only.
- **Task 10:** the M1 grep.

## Q4. D3

**Correct, keep it.** The client confirms the new avatar before deleting the old (`profile-avatar.tsx:116-130`), and `avatarReplaceFlow_newestShown_oldDeletedAfterCommit` pins that order. With the index the second PERMANENT row violates it. Replace-on-confirm and the index must land together.

One correction (L5): "top-level INTERNAL_ERROR" is wrong. The UPDATE flushes at commit, so `JpaTransactionManager` translates it to `DataIntegrityViolationException`, and `GraphQLExceptionAdvice:79-92` returns top-level `BAD_REQUEST` "Bad request". Change D3 to that. The conclusion is unaffected.

"Refuted" is also stronger than the source: review §4.8 says "consider" and §5 says "or defer it to U3", so D3 takes an offered option. Deferring costs one more V1 edit in U3, which is acceptable because nothing is deployed.

## Q5. Locks and transactions

**Game lock order: no issue. U2 takes no game row lock on any path.**

| Path | Locks, in order |
|---|---|
| `requestUpload` | None until commit. Hibernate defers the INSERT with SEQUENCE ids, so the guard, presign and limiter all run before it. The INSERT takes `FOR KEY SHARE` on `playground_user` |
| `confirmUploadedMedia` | `resource_metadata` `FOR NO KEY UPDATE` → unlocked game read → `game_media` INSERT, `FOR KEY SHARE` on `game` and on the resource row it already holds |
| `sendChatMessage` | `resource_metadata` → `chat_room` UPDATE at flush. No game |
| `deleteGameMedia` | `game_media` DELETE → `resource_metadata` DELETE. No game lock |
| `deleteGame` | game lock → cascade over `game_media` → game DELETE. Never touches `resource_metadata` |

- A cycle needs a game-lock holder that wants a resource row, and no such path exists (all `findWithLockById` callers were checked). `FOR KEY SHARE` is compatible with the `FOR NO KEY UPDATE` game lock, so uploads never wait on a game writer.
- Only an in-flight `deleteGame` blocks the `game_media` insert. That is bounded by the 10 s `lock_timeout`, and the insert then fails on the FK. This is pre-existing and narrow.
- `game → game_result → team_instance` is unaffected.
- **Keep the guard on `findById`, as planned.** `findWithLockById` would serialize every upload against every game write, for a check confirm repeats (L4).

**Transaction across S3 and Cerbos: does not matter here.**
- `generatePresignedUploadUrl` calls `presigner.presignPutObject`, which signs locally. The only possible network call is credential resolution, because `S3Presigner.builder()` uses the default chain (SDK behaviour from memory, not checked here). It runs before the INSERT, so no row lock is held either way.
- Cerbos is two blocking gRPC calls that pin a pooled connection but no lock. `maximum-pool-size` is unset, so Hikari's default of 10 applies. A 30-file gallery burst queues within the 30 s connection timeout. No change needed.
- The heavier case is existing: `confirmUploadedMedia` holds a resource row lock across Cerbos and an S3 HEAD. Contention is per resource and bounded by `lock_timeout`.
- Commit-time failures surface after the presign and rate-limit token, as top-level `BAD_REQUEST`. After Task 7, filename, key and MIME type are all controlled, so none is expected.

**Stale data under open-in-view: no.**
- `spring.jpa.open-in-view` is unset, so it defaults on. But `spring.threads.virtual.enabled: true` means Boot passes `applicationTaskExecutor` to `AnnotatedControllerConfigurer` (`GraphQlAutoConfiguration:156-161`), and the default blocking predicate dispatches non-reactive controller methods to it (`AnnotatedControllerDetectionSupport:344-357`).
- The interceptor's thread-bound `EntityManager` is therefore not visible to the resolver thread, so `requestUpload` opens a fresh persistence context and reads the database at READ COMMITTED.
- Even if open-in-view did apply, the guard is the first read of the target. The real staleness is the gap between request and confirm, which the confirm re-checks cover.

**Lazy-init and N+1: none.**
- Guards run inside `requestUpload`'s transaction and touch only scalars: `gameStatus`, `visibility`, `groupId`, `leagueId`, `readOnlyAt`.
- `ChatRoomMember.user` is LAZY and the guard calls only `getId()` and `getRole()`, the same as `chatRoomEnricher`. The plan's single member load is correct.
- `GameOwnershipResolver` uses a fetch-joined finder. `isReadable` and the resolvers join the outer transaction.
- The game guard costs a constant nine or so queries plus two Cerbos calls, with `resolve` and `resolveParticipantUserIds` running twice. It is not per-row and matches `confirmUploadedMedia`. Under D9, refused calls pay this too. Accept it.

## Q6. FK coverage guard

**Yes, and it also needs `game_media`, because adding `resource_metadata` alone misses H1.** Edit `LeagueGameIndexCoverageTest` and add it to Task 2's test files:

```sql
and c.conrelid in ('game'::regclass, 'game_result'::regclass, 'game_result_audit'::regclass,
                   'resource_metadata'::regclass, 'game_media'::regclass)
```

Before the DDL it fails on `resource_metadata.user_id`, `game_media.user_id` and `game_media.resource_id`. `game_media.game_id` already passes. The class name goes slightly stale, which is not worth a rename in this PR.
