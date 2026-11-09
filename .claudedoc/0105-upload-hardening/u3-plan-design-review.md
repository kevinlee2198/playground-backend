# Plan review: 0105 U3 + W-U3 (design seat)

Reviewed `.claudedoc/0105-upload-hardening/plan-U3.md` against backend `main` @ `3662541e` (worktree `playground-backend-u3`) and client `main` @ `5a56f1d`. This was a read-only review: nothing was compiled or run. Runtime claims come from reading the code, V1, the SDL and the AWS SDK 2.41.23 sources in the Gradle cache (`s3-2.41.23-sources.jar`, `http-auth-aws-2.41.23-sources.jar`). Tika is not in the local cache, so every claim about Tika's detection output is marked unverified.

Citations: `GQL` = `.claude/skills/graphql-best-practice/SKILL.md`; `SD` = its `references/schema-design.md`. `C1`-`C12` = `.claudedoc/0104-api-client-alignment/design.md` §2. Path prefixes are the plan's (`J:`, `T:`, `G:`, `V1:`, `W:`).

**Severity.**
- Critical: as written, the plan cannot go green, or it ships a defect that no gate catches.
- Important: the plan text is wrong or incomplete, and the result is a red commit, a likely user-visible regression, or a claim that does not hold.
- Minor: polish, or a residual risk worth recording.

## Verdict: APPROVE WITH CHANGES

The design holds:
- The API shape follows GQL/SD and the U1/U2 error conventions.
- D1's gate is wired to the right outcomes, and the SDK source supports the expected result.
- D7's order is correct against Hibernate's flush rules.
- The lock order is deadlock-free.
- The merge order is safe.

No finding reopens a decision. Two findings change a fallback branch (I2, I4) and one changes where the timeouts live (I3).

| Severity | Count |
|---|---|
| Critical | 0 |
| Important | 5 |
| Minor | 12 |

---

## Findings

### Important

**I1. Task 8 (D10): the commit is red. `ResourceServiceImplDeleteTest` pins the old `deleteAll(batch)` call and is not in the task.**

`T:resource/service/impl/ResourceServiceImplDeleteTest.java:215-229` (`cleanupStaleResources_deletesObjectsThenRows`) ends with `inOrder.verify(resourceMetadataRepository).deleteAll(batch)`, where `batch` is the `Window`. Task 8 changes the call to `deleteAll` of only the rows whose key is not in `failed`. If the implementation passes a filtered `List`, the verify fails with an argument mismatch.
- The file is in neither Task 8's Test list nor its `git add`.
- Task 8 Step 4 runs only `S3StorageClientTest` and `StaleResourceCleanupIntegrationTest`, so the failure first appears in Task 9 Step 3.
- Self-review note "T7 and T8 are additive" is therefore false for T8.

Plan change:
- Add `T:resource/service/impl/ResourceServiceImplDeleteTest.java` to Task 8's Test list and its `git add`.
- Change the verify to `deleteAll(List.of(row))`.
- Add one unit case: `when(s3StorageClient.deleteObjects(List.of(KEY))).thenReturn(Set.of(KEY))` → `deleted == 0` and `verify(repo).deleteAll(List.of())`, or `never()` if the implementation skips the empty call. Say which.

**I2. Task 3, O4 and PO-U3-4: if Tika's magic misses a mainstream format, the plan quietly ships a false reject of everyday files. It never stops.**

O4 says "a legitimate format Tika cannot detect → change the row to EMPTY and list it for PO-U3-4". PO-U3-4's default is "reject as CONTENT_MISMATCH", and "Execution does not stop". That rule is meant for rare variants such as an ftyp-less MOV. As written, it applies just as well to:
- `ftyp isom` MP4, the common brand from Android, ffmpeg and many cameras
- `mp42` MP4
- `qt  ` MOV from iPhones

O4 itself expects Tika might report `application/mp4` for `isom`, so the 3.3.3 magic table is a real unknown. It cannot be checked here (no Tika artifact locally). If such a row ends up EMPTY, every upload of that kind gets "isn't a valid image or video", and the only gate is a line in the PR description.

The fixture matrix also has no **animated PNG** (APNG: an `acTL` chunk before `IDAT`). Tika may report it as `image/vnd.mozilla.apng` (unverified). That type is not in `DETECTED`, so an animated PNG, which is a real and allowed PNG, would be rejected, and no test would show it.

Plan change. In Task 3 Step 1 and O4, add:

> Mainstream rows must pass: png, jpeg, gif, webp, apng (expect PNG), `isom`, `mp42`, `M4V `, `qt  `, webm. A mainstream row may pass through a `DETECTED` alias that names the fixture (O4). If one cannot, **stop and report before Task 4**, as for D1: the library does not fit, which is not a PO question. Only `quicktimeWithoutFtyp` and other rows marked "rare" may become EMPTY under PO-U3-4.

Add `SniffFixtures.apng()`. Optional: map through `MimeTypes.getMediaTypeRegistry().getSupertype(...)` until a `DETECTED` hit, which covers APNG and other image subtypes without per-type aliases. If you take this, restrict it to the `image/*` and `video/*` trees so that `application/xml` children such as SVG can never map in.

**I3. D6 and O2: the timeout budget does not match its claim, and the timeouts are set on the wrong scope.**

D6 says `apiCallTimeout` 5 s is "well under the 10 s `lock_timeout`". But the budget applies per API call:
- The happy path makes two calls (HEAD + GET), so the row lock and its connection can be held for up to 10 s, which equals `lock_timeout` rather than being well under it.
- The mismatch path adds the synchronous DELETE, for up to 15 s.

A waiter on that row past 10 s fails with `PessimisticLockingFailureException`, a top-level error. The waiter can be the uploader's retry, or the 02:00 cleanup: its run is one transaction, so a lock timeout rolls back the whole run.

The residual is also understated. `application.yaml` enables virtual threads and leaves Hikari at its defaults: 10 connections and a 30 s `connection-timeout`. In an S3 brownout, about 1 confirm per second (10 connections ÷ 10 s) exhausts the pool. Every DB-backed request in the app then queues for up to 30 s and fails, not only confirms.

Finally, a client-wide `overrideConfiguration` (Task 5, `S3Configuration`) also tightens the nightly `deleteObjects` of up to 1,000 keys and every after-commit delete. Those calls hold no row lock and do not need the tight budget.

Plan change:
- Drop the `S3Configuration` change and `S3ConfigurationTest`.
- In `S3StorageClient`, apply a per-request budget to the confirm-path calls only. `head`, `readPrefix` and the verifier's reject delete (a `deleteObjectForConfirm` overload) each get `.overrideConfiguration(o -> o.apiCallAttemptTimeout(Duration.ofSeconds(1)).apiCallTimeout(Duration.ofSeconds(2)))`. The worst case is then 6 s, under `lock_timeout` on every path.
- Test it in `S3StorageClientTest` with request captors: `captor.getValue().overrideConfiguration().flatMap(c -> c.apiCallTimeout())` is 2 s, for HEAD, GET and the confirm delete.
- Rewrite D6's residuals: "in an S3 brownout each confirm holds a connection for up to 6 s; with the shared default pool of 10, sustained confirms above ~1.5/s starve every DB-backed request". Add "a bulkhead (bounded semaphore) around confirm verification" to Later.
- Add one sentence: "An S3 timeout or 5xx is a top-level INTERNAL_ERROR; the row stays REQUESTED and the confirm can be retried."

**I4. D1 and Task 1/5: the `content-length`-unsigned fallback is incomplete, and the "extra header → stop" rule is broader than its reason.**

The SDK source makes the primary outcome likely:
- `PutObjectRequestMarshaller` binds both `Content-Length` and `If-None-Match` as `MarshallLocation.HEADER`.
- `V4CanonicalRequest.HEADERS_TO_IGNORE_IN_LOWER_CASE` excludes neither.
- `V4RequestSigner.presigned` removes `x-amz-content-sha256`.
- `DefaultS3AuthSchemeProvider` sets no checksum algorithm, so no checksum is signed.

The fallback is still a supported branch, and it misses four edits:
1. Task 1's `presignUpload_signsExactlyContentLengthContentTypeHostAndIfNoneMatch` stays red. Step 4 says "record it … and continue" but does not say to rewrite the assertion to the observed `content-type;host;if-none-match`, with a comment that cites D1.
2. Task 2's SDL docs become false: `uploadHeaders` says "The body must be exactly the declared size; any other … size fails with 403". The fallback must reword them: size is checked at confirm (`SIZE_MISMATCH`).
3. W2 has no branch for it. `UploadRejectionReason = "NOT_UPLOADED" | "CONTENT_MISMATCH"` and its copy table lack `SIZE_MISMATCH`. Add: "If U3 shipped `SIZE_MISMATCH`, add it to the type and map it to `contentMismatch`."
4. The PR must quantify the exposure, not just say "size is enforced at confirm only". An unsigned length lets one URL store up to S3's 5 GB single-PUT limit. Under the U2 limiter (200 URLs per hour) that is up to about 1 TB per user per hour, kept until the nightly cleanup. Add to Later: "if Content-Length is ever unsigned, move to a presigned POST with `content-length-range`".

On the stop rule: D15 already forwards any static-valued signed header through `uploadHeaders`. Only a body-derived header (`x-amz-checksum-*`, `content-md5`, a hashed `x-amz-content-sha256`) truly cannot be honoured. Narrow D1 to:

> **A body-derived signed header** (`x-amz-checksum-*`, `content-md5`, `x-amz-content-sha256` other than `UNSIGNED-PAYLOAD`): stop. Any other extra signed header: continue. It reaches the client through `uploadHeaders`; add it to the bucket CORS item in Later.

**I5. Tests that cannot fail, including the proof that Review Focus #5 cites.**

- **Task 7 `downloadUrl_withHostileFilename_signsResponseHeaders`** ("URL builds; X-Amz-Signature present"). The presigner percent-encodes any string, so this passes for every input, including a disposition with raw CR/LF. Replace it with: parse the URL query, URL-decode `response-content-disposition`, and assert it equals `ContentDispositions.inline(…)` and matches `^[\x20-\x7E]*$`.
- **Task 3 `prefixShorterThanWindow_isStillDetected`** is the png row a second time. Drop it, or make it a JPEG fixture shorter than Tika's longest magic offset.
- **Task 7 `confirmUploadedMedia_quicktime_isVideo` and `_gif_isImage`** pass on `main`, because `determineMediaTypeFromMime` already uses the `video/` prefix. D14's only new behaviour, an unparseable type throwing `IllegalStateException`, has no test. Add `confirmUploadedMedia_unparseableType_throwsIllegalState`, and label the other two as guards.
- **Task 7 converter `image_isImageResource` (gif) and `video_isFileResource` (webm)** pass on `main` too. Only `unknownType_isFileResource` (svg) is red first. Say so in Step 2, as the U2 review did for its passing guards.

### Minor

**M1. Task 6: the SDL never states the replace contract that W3 depends on** (SD principle 7, "Document with descriptions"). `confirmUpload` (`G:schema.graphqls:701-708`) and `deleteResource` say nothing about replace-on-confirm, yet W3 removes the client's delete because of it.
- Append to `confirmUpload`: "Replaces the caller's current profile picture; the previous file is deleted after commit. Do not deleteResource the old one."
- Add field docs to `UploadHeader.name` ("Lowercase header name"), `UploadHeader.value` and `UploadRejectedError.reason`.

**M2. Task 5: the `UploadRejectedError` doc omits the URL's expiry.** "After NOT_UPLOADED, PUT the file and confirm again" only works for 15 minutes. Add: "while the upload URL is valid; after it expires, request a new upload."

**M3. Task 5: `uploadRejectionReason_hasExactlyTheProducibleValues` compares the SDL to a literal set.** Compare it to `Arrays.stream(UploadRejectionReason.values()).map(Enum::name)` instead. A Java value missing from the SDL fails only at serialization time, so the SDL and the Java enum should not be able to drift.

**M4. Task 1: the D1 gate checks `X-Amz-SignedHeaders` only.** A checksum carried as a query parameter (`x-amz-checksum-crc32`, `x-amz-sdk-checksum-algorithm`) would pass this test, and every browser PUT would then fail. The 2.41.23 presign path adds none (see I4), so the risk is low. Still, add one assertion: the query parameter names are exactly `{X-Amz-Algorithm, X-Amz-Credential, X-Amz-Date, X-Amz-Expires, X-Amz-SignedHeaders, X-Amz-Signature}`. It costs one line and catches an SDK upgrade regression.

**M5. D7: `deleteResource` takes no slot lock.**
- Sequence: Remove photo in one tab while a replace is in flight in another. The replace's bulk delete takes the old row's lock. The Remove's entity delete then waits on it, and after the replace commits it affects 0 rows. Hibernate's row-count check throws, and the client gets a top-level error.
- Impact: rare, and the end state is correct (the new picture stays).
- For U3: record it under D7's accepted residuals.
- For U4, which routes logo removal through `deleteResource`, add to Later: "for single purposes, `deleteResource` takes `lockOwnerSlot` first."

**M6. Task 6: `replaceCurrent` keys the slot on `pending.getOwnerEntityId()`.** This is correct while `linkOwnerEntityId` is always null for single purposes. To make that explicit, add `Assert.state(linkOwnerEntityId == null, …)` inside the `single()` branch, or key on the final owner.

**M7. D13: the stored `filename` keeps the declared extension while the served name changes.** `Resource.filename` would show `photo.jpg` for a stored PNG that downloads as `photo.png`. Optional: rewrite the stored filename's extension at confirm when the detected format differs from the declared one. `ContentDispositions` then only encodes, and the API and the download agree.

**M8. Task 7: the length of `response-content-disposition` is unbounded.** Take a 255-code-point emoji name. `filename*` comes to about 3 KB, and the presigner encodes it again (`%` → `%25`), giving about 5 KB in the URL. Cap `name` at 150 UTF-8 bytes before encoding, cutting on a code-point boundary, and add a `ContentDispositionsTest` row for it.

**M9. W1/W3: nothing tests that the gallery and the avatar pass `uploadHeaders`.** TypeScript enforces only that a third argument exists. In `profile-avatar.test.tsx` (W3) and `game-media-gallery.test.tsx` (W2), assert `uploadToS3` was called with `(file, url, headersFromRequest)`. In chat, the Playwright `if-none-match` assertion already covers the wiring.

**M10. W-U3 Merge order and D17.**
- Step 4's `schema:sync` cats the working tree of `../playground-backend` (`git ls-files` + `cat`). Add "`git -C ../playground-backend status --porcelain -- src/main/resources/graphql` is empty and HEAD is `origin/main`".
- Step 1 commits a schema before its backend merges, which deviates from C10's letter. Step 4's re-sync satisfies C10's intent, so say so in one line.
- D17's "cannot be avoided" overstates the case. A two-step flip would avoid the window: first ship `uploadHeaders` plus `UploadRejectedError` additively, then W-U3, then turn on signing. Reword D17 to "avoidable with a two-step flip; not worth it while nothing is deployed".

**M11. Task 5 Files: the cited range misses two `objectExists` uses in `ResourceServiceImplConfirmTest`.** The range "`:168-205` (the VerifyAndPromote nest)" leaves out `:217` (`verify(s3StorageClient, never()).objectExists(...)`) and `:224` in the `ConfirmUpload` nest. Both become `verify(uploadVerifier, never()).verify(any())` and a verifier stub. The compile and the Task 9 grep would catch them anyway.

**M12. PO-U3-3 is not a decision.** Nothing changes, so it does not belong in the PO table. Move it to Verified facts ("cleanup timing unchanged; rejected bytes deleted at once") so the PO table lists only real choices.

---

## Part 1: API shape

| Item | Rule | Assessment |
|---|---|---|
| `uploadHeaders: [UploadHeader!]!` on `RequestUploadResponse` | `SD:194-198` list nullability; review §3.3; C3 (only fields a client consumes) | **Holds.** It is a transport contract, not an internal detail. A list of `{name, value}` is typed, where a `JSON` map is not. `name`/`value: String!` are correct. W1 consumes it, so C3 is met. D15's "lowercase as signed" holds: `DefaultS3Presigner.initializePresignedRequest` builds `signedHeaders()` keys by splitting `X-Amz-SignedHeaders`, which SigV4 lowercases. Add field docs (M1) |
| `UploadHeader` name | GQL naming | OK. It is not a `Result`, and it needs no type resolver (not in a union) |
| `UploadRejectedError implements Error { message, reason: UploadRejectionReason! }` | C1 (a typed member of every result union), C8 (full-word enums), C9 (record named exactly the type) | **Holds.** `InvalidInputError` is wrong here: C1 limits it to argument rules a form can map, and stored bytes are not an argument. A closed per-type set belongs in an enum, as with `InvalidGameStatusTransitionError.currentStatus`; `InvalidInputError.code` is a `String` because its codes are open across mutations. The record name and the `dto.error` placement satisfy C9 through the scanning `SchemaConventionsTest` |
| `UploadRejectionReason { NOT_UPLOADED, CONTENT_MISMATCH }` | C6 (no unproducible values), review §3.2 | **Holds.** Both are producible on all three paths. `SIZE_MISMATCH` appears only on the D1 fallback (I4 lists what that branch misses) |
| Placement in `G:errors.graphqls` | C12, U2 D11 | Correct: three modules' unions share it |
| Added to `ConfirmUploadResult`, `ConfirmGameMediaUploadResult`, `SendChatMessageResult` | C1 | Correct and additive. A text message can never produce it, which is acceptable on a shared union |
| Error as data vs top-level | C1, C2 | **Correct split.** NOT_UPLOADED and CONTENT_MISMATCH are things the user can act on, so they are data. S3 403/5xx/timeouts stay top-level INTERNAL_ERROR, because they are server faults (state it, I3) |
| Shape matches U1/U2 | U1: domain errors on the core and chat paths; U2: `InvalidInputError` codes at request, shared upload errors in `errors.graphqls` | Consistent. The confirm paths keep their domain errors (`GameNotInProgressError`, `ChatRoomReadOnlyError`) and add one shared upload error |
| Renames and removals | — | None. Every SDL change is additive. Doc changes: `size` (measured), `mimeType` (verified), `downloadUrl`, `UploadContextInput`, `requestUpload`, `confirmUpload`. The one breaking change is the PUT contract, which is not schema (D17) |
| Module placement (D11) | Modulith | Verified. `resource.service`, `resource.domain` and `dto.error` are `@NamedInterface`s that core and notification already allow (`J:core/package-info.java`, `J:notification/package-info.java`). `resource.service.exception` is not in either list |
| Client breakage table | — | Verified row by row. `errorFragment` (`... on Error { message }`) absorbs the new member. Chat shows the server message (`handleSendError`). The old client's `deleteResource(old)` gets `ResourceNotFoundError` and only `console.warn`s |

## Part 2: Correctness

**D1, the presign contract.** The gate and the branches are right, and the SDK reading in I4 makes the primary outcome likely. What fails if a header is not signed:
- **`if-none-match` unsigned.** The uploader can re-PUT the served key for 15 minutes after confirm, swapping verified bytes for anything else. The forced `response-content-type` limits the XSS exposure, but not the content swap. Stopping is correct.
- **`content-length` unsigned.** Size is enforced only at confirm, and the exposure is about 5 GB per URL (I4).
- **An extra body-derived header.** Every browser PUT fails. Stop. A static-valued header is harmless, which is why I4 narrows the rule.
- **A query-string checksum.** It is not caught today (M4).

**D4/D5, the sniff rules.**
- The acceptance rule is right. The category equality keeps the per-category `maxBytes` honest, because `UploadPurpose.maxBytes` is per category. The HEAD size equals the declared size, which already passed `maxBytes`, so plan-U2's "HEAD size against maxBytes" is subsumed.
- Delete on mismatch, the row staying REQUESTED, and ETag-bound reads are correct under the row lock.
- An ETag 412 on `readPrefix` cannot happen under write-once. If it ever does, it surfaces as a top-level error, which is acceptable.
- The risk is in which formats Tika's magic recognises, not in the rule (I2).

**D13/D14, serving.**
- The overrides are signed into the GET, so S3 returns exactly the stored type and the encoded disposition.
- Inline is right: every `FileFormat` is IMAGE or VIDEO, and the content type is forced.
- The RFC 8187 `attr-char` set in Task 7 is exact.
- The quoted fallback keeps `;` (legal inside a quoted-string) and maps `"`, `\` and `%`, which is correct.
- Gaps: no length cap (M8), a vacuous test (I5), and the stored name drifting from the served name (M7).

**D6, confirm order and S3 I/O.**
- Verified: S3 runs after every check on all three paths:
  - generic: `lockPendingUpload` → verify
  - game: lock → `requireReadableGame` → `authorizeCreateAction` → status → verify (`J:core/service/impl/GameMediaServiceImpl.java:157-178`; the game row is **not** locked here, plain `findById`)
  - chat: room → `SEND` → read-only → DM gate → lock → message INSERT → verify (`ChatMessageServiceImpl.java:203-255`)
- In chat, S3 runs while the transaction holds the message INSERT's `FOR KEY SHARE` on `chat_room`. That blocks only writes to the room's key columns, and the `last_modified_date` UPDATE runs after S3. Acceptable.
- Not acceptable: the budget arithmetic and the scope (I3).

**D7/D8, SINGLE replace.** Sound.
- **Flush order.** The derived finder and the JPQL bulk delete auto-flush. At that moment `pending` is unmodified, and `verify` returns a record without mutating it, so the promote's UPDATE cannot reach the index before the old row's DELETE.
- **Stale entities.** The old entities stay managed but are never dirtied, so no stray UPDATE is issued.
- **READ COMMITTED.** The `findBy…` after the advisory lock is a new statement, so the second replacer sees the first's committed row.
- **Lock order** is pending row → slot → old rows. The cleanup locks only REQUESTED rows and the replace only PERMANENT ones, so they never overlap. `deleteResource` takes no slot lock, which is no deadlock risk but leaves a rare top-level error (M5).
- **The native query.** `':'` inside the quotes is skipped by Hibernate's parameter parser, and `cast(...)` avoids `::`. `hashtextextended(text, int4→bigint)` resolves.
- **The tests.** `lockOwnerSlot_returnsOne` proves the SQL parses. The concurrency test proves serialization: without the lock, `awaitWaiters(2)` times out. `pg_blocking_pids` covers advisory locks, so `GameRowLockGate` works unchanged.
- **D8.** The parameterized index test pins the IN-list to `UploadPurpose.single()`. Verified: no existing test seeds two PERMANENT single-purpose rows for one owner, except the one being deleted (`ResourceMetadataRepositoryTest.java:143-150`).

**D17, the merge order.** Sound: the W-U3 selection cannot validate against the pre-U3 schema, and Step 4's empty-diff check catches review-time SDL edits. M10 adds a clean-tree precondition.

## Part 3: Gaps

**Review §5 U3 and plan-U2 Later coverage.** Every item maps to a task (the plan's self-review mapping checks out). There are no orphan requirements.

**Interfaces checked across tasks.** The pairs below match:
- T1 `PresignedUrlResponse.headers` → T2
- T4 `readPrefix` and `getObjectAsBytes` → T5 stubs
- T4 `UploadRejectedException(reason)` → T5 controllers
- T5 `verifyAndPromote` order → T6's "before any setter"
- T6 List overloads beside the existing `Window` finders (Java overloads, distinct arity)
- T7 `generatePresignedDownloadUrl(key, type, disposition)`: no test calls it today

The exceptions are I1 (T8 vs the Delete test) and M11.

**Client checklist (focus 3).**

| Requirement | Task | Status |
|---|---|---|
| Send exactly `uploadHeaders`, nothing from `file.type` | W1 | Covered, and the unit test distinguishes `image/jpg` from `image/jpeg`. The explicit `content-type` header overrides the `Blob` type the browser would otherwise add |
| 412 means already uploaded, so confirm | W1 | Covered. It is useful: browsers may transparently retry an idempotent PUT on a reset connection |
| Drop the old-avatar delete | W3 | Covered. `deleteResource` is the only other caller (`profile-avatar.tsx:157`, Remove); no other client path deletes avatars (grep) |
| Map each `reason` | W2 | Covered for both values, with no copy-key collisions in `messages/en.json`. Missing: `SIZE_MISMATCH` on the fallback (I4) |
| Wiring at all three call sites | W1 | TypeScript only (M9) |
| `.m4v` accepted | W1 | Covered. `getAcceptAttribute` and `isVideoMimeType` read the same list, so the picker and `message-bubble` follow |

## Part 4: Product-owner decisions

| # | Is it a PO call? | Default right? |
|---|---|---|
| PO-U3-1 copy | Yes | Yes. NOT_UPLOADED is nearly unreachable from the shipped flow (a 2xx or 412 always precedes confirm), so its copy matters little |
| PO-U3-2 accept same-kind substitutes | Already recommended by review §4.5; keep it as a confirmation | Yes |
| PO-U3-3 cleanup timing | **No.** Nothing changes (M12) | n/a |
| PO-U3-4 unrecognised real files | Yes, **but only for rare variants** | Yes for ftyp-less MOV. A mainstream miss is an engineering stop, not a PO default (I2) |
| PO-U3-5 replace deletes the old avatar | Yes (research §6.7) | Yes |

**A question the plan misses.** The binding rule "GIF for game and chat only" leaves profile pictures (and, in U4, logos) as JPEG, PNG and WebP. Animated WebP and APNG pass that format rule, so U3 will accept **animated avatars**. If "no GIF" meant "no animation", that is a PO call: either accept animated WebP/PNG avatars, or reject animation for single purposes (a later sniff rule). Recommended default: accept, and note it in the PR. Nothing listed as a D-decision needs a PO.

## Verified (beyond the plan's table)

- SDK 2.41.23:
  - `PutObjectRequestMarshaller` binds `Content-Length` and `If-None-Match` as headers.
  - The SigV4 ignore list is `connection, x-amzn-trace-id, user-agent, expect, transfer-encoding, x-forwarded-for`.
  - The presigned signer drops `x-amz-content-sha256`.
  - The S3 auth scheme sets no checksum algorithm.
  - The S3 jar ships no classpath `execution.interceptors`.
- `ResourceServiceImpl.java:128-182`: `confirmUpload` hard-codes `USER_PROFILE_PICTURE` with the owner = principal id, and the row lock precedes the Cerbos `CONFIRM` check.
- `GameMediaServiceImpl.confirmUploadedMedia` takes no game row lock.
- `UploadPurpose.maxBytes` is per category, and `FileFormat.fromMime` is an exact match today (`UploadPolicyTest.java:44-46` pins the three rows Task 2 reverses).
- `UploadFilenameSanitizer` strips control, format and separator characters but keeps `"`, `\`, `;` and `%`, so `ContentDispositions` must still encode them, as the plan does.
- The integration suites all request `image/png` at 1024 bytes, so `stubStoredObject(png(), 1024)` matches every existing confirm.
- `application.yaml`: virtual threads on, Hikari at defaults, `lock_timeout = '10s'` set per connection.
- Client: `uploadToS3` has three call sites. The avatar uploads the selected `File` unmodified, so `file.size` equals the declared size. `game-media-gallery.test.tsx` already has an upload harness that mocks `confirmGameMediaUpload` and `uploadToS3`.
