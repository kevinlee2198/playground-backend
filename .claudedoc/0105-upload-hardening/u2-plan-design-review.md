# Plan review: 0105 U2 + W-U2 (design seat)

Reviewed `.claudedoc/0105-upload-hardening/plan-U2.md` against backend `2846fb2f` and client `21c2659`. Read-only: nothing was compiled or run. Runtime claims come from reading code, policies and V1, plus a scripted walk of bean constructors. Gate greps were run against `main`.

Citations: `GQL` = `.claude/skills/graphql-best-practice/SKILL.md`; `SD`/`RES`/`SEC` = its `references/schema-design.md`/`resolvers.md`/`security.md`; `SEC-B` = `springboot-security/SKILL.md`; `SP` = `springboot-patterns/SKILL.md`. `C1`-`C12` = `.claudedoc/0104-api-client-alignment/design.md` §2. Path prefixes are the plan's (`J:`, `T:`, `G:`, `V1:`, `W:`).

**Classes.** Blocking: as written, the plan cannot go green, or it ships a defect no gate catches. Should-change: the plan text is wrong or incomplete, and the failure is loud or small. Optional: an improvement or a recorded residual risk.

## Verdict: APPROVE WITH CHANGES

The design holds. The API shape is right, the guard SPI is sound, the C2 order leaks nothing, D6 and D7 hold, no undeclared error is produced, and the merge order is safe. All findings are text, test or copy fixes. None reopens a decision.

| Class | Count |
|---|---|
| Blocking | 2 |
| Should-change | 8 |
| Optional | 7 |

---

## Findings

### Blocking

**B1. Task 4: the read-only room tests cannot pass as specified.**
`member_readOnlyRoom_returnsInvalidInputError` says `jdbc: update chat_room set read_only_at = now()`, and `nonMember_readOnlyRoom_…` needs the same setup. The rooms these suites create come from `createGroupChat` (`room_type = 'GROUP'`). `V1:1747-1748` has `chat_room_read_only_by_type CHECK (read_only_at IS NULL OR room_type IN ('LEAGUE', 'CASUAL_GROUP'))`, so the update fails with a constraint violation and Task 4 cannot be green.

Replace both test comments with:

```java
// Room must be CASUAL_GROUP or LEAGUE (V1 chat_room_read_only_by_type). Create it with createGroup, find it
// with onlyChatRoomId(admin) as ChatRoomViewerCanIntegrationTest does, then
// jdbc: update chat_room set read_only_at = now() where id = ?
// The group creator is the member. A provisioned non-member covers nonMember_readOnlyRoom_….
```

Copy `onlyChatRoomId` from `T:integration/ChatRoomViewerCanIntegrationTest.java`, or call `archiveGroup` and wait as `awaitSendMessageFalse` does. Add one line to Task 4's Interfaces naming that helper.

**B2. W3: `game.media.errors.rateLimited` already exists and is in use. The plan silently changes shipped copy.**
`W:messages/en.json` has `"rateLimited": "Too many links added recently. Try again in {seconds} seconds."`, read by `W:src/components/game/add-link-dialog.tsx:127,154` in the same `game.media` namespace (`:45`). W3's table assigns that key "Too many uploads. Try again in {seconds}s."

- If the key is overwritten, the link dialog tells users about uploads.
- If it is left alone, the upload toast tells users about links.
- `grep rateLimited __tests__ tests` has no hits, so no test catches either outcome.

Replace in W3:

```ts
export type UploadFailureReason =
  | "invalidType" | "fileTooLarge" | "uploadRateLimited"
  | "notPermitted" | "targetUnavailable" | "targetNotFound";
```

In the mapping table, `errorType === "RateLimitedError"` → `uploadRateLimited`. In the copy table, rename the row key to `uploadRateLimited` in all three namespaces. Add: "Do not touch `game.media.errors.rateLimited`; the link dialog owns it." The profile sentence becomes "uses `invalidType`, `fileTooLarge` and `uploadRateLimited` only".

### Should-change

**S1. Task 6: the file list omits three tests that stop compiling.** Task 6 adds a constructor parameter to `ResourceServiceImpl`. `T:resource/service/impl/ResourceServiceImpl{Confirm,Delete,GameMedia}Test.java` each call `new ResourceServiceImpl(` (`:66`, `:78`, `:66`). Task 4 lists them for its parameter; Task 6 does not. The commit's `git add` path covers them, so this only misleads. Add to Task 6's Test list: `T:resource/service/impl/ResourceServiceImpl{Confirm,Delete,GameMedia}Test.java (constructor)`.

**S2. Task 6: `thirtyFirstRequestInAMinute_returnsRateLimitedError` is timing-dependent.** The plan mandates greedy bands (matching `ResolveUrlRateLimiterImpl`). A greedy 30/minute band adds one token every 2 seconds, so if the 31 HTTP GraphQL requests take over 2 seconds on a loaded CI box, the 31st succeeds. Replace with:

```java
@Test void repeatedRequestsInAMinute_eventuallyReturnRateLimitedError() {
  /* Up to 40 requests as one user: at least 30 succeed; a RateLimitedError with retryAfterSeconds >= 1
     appears by the 40th. Exactness is pinned by the unit test defaultLimits_areThirtyPerMinute. */
}
```

**S3. Plan-mandated: test skeletons that assert nothing.** A task reviewer rates these Important. Their empty bodies or comments name no assertion:
- Task 3 `oneGuardPerNonLogoPurpose_builds`
- Task 2 `secondPermanentProfilePicture_sameOwner_isAllowedUntilU3`
- Task 5 `sizeAtTheLimit_isAccepted`, `gifOnGameMedia_isAccepted`, `badFile_writesNothing`
- Task 6 `underTheMinuteLimit_passes`

Add to Global Constraints, Test conventions:

> Every test ends in an assertion. "Does not throw" cases use `assertThatCode(...).doesNotThrowAnyException()`. "Accepted" cases assert the returned `PresignedUrlResponse.url()` and `verify(repo).save(any())`. `secondPermanentProfilePicture…` flushes and asserts two rows through `findByPurposeAndOwnerEntityIdInAndResourceStatus`.

**S4. Task 4: D10's `field: null` contradicts the type's own docs** (`SD:238`, C6 "the doc states when they are null"). `G:errors.graphqls` says "An input field broke a rule…" and "Input field path, null when the rule spans fields." A target lifecycle rule neither concerns a field nor spans fields. Add to Task 4's `G:errors.graphqls` edit:

```graphql
"""A rule only the server can check was broken, on an input field or on the mutation's target."""
type InvalidInputError implements Error {
  message: String!
  """Input field path. Null when the rule is about the target or spans fields."""
  field: String
```

In the `Error` doc comment, change "reports server-only field rules" to "reports server-only input and target-state rules".

**S5. W1: the stated red step cannot happen.** "Expected: type errors at the three call sites" is false. `!r.success || !r.resourceId` narrows the new union fine, and `if (r.uploadUrl)` is legal on `string`. `it("always PUTs…")` also passes on today's code when the mock returns a URL, so the test pins nothing the code does not already do, and it fails no TDD check (C11). `game-media-gallery.test.tsx` also has only two moderation tests and no upload harness. Replace Steps 1-2 with:

> W1 is a removal, with no new behaviour, so there is no failing test. Step 1: run `npx tsc --noEmit` and the Step 4 Playwright command on the unchanged client to record the baseline. Drop `it("always PUTs…")`.

Then the Step 4 Playwright run pins the behaviour through the new `route("**/test-s3-put")` handler. Make that handler assert it was called: `let putCalled = false; …; expect(putCalled).toBe(true)`.

**S6. Task 2 Step 2: the expected failure is wrong.** `findByPurposeAndOwnerEntityIdIn_matchesPurposeOnly` and any `setPurpose` call do not compile until Step 3, so the whole test source set fails. "Repository tests fail on the missing `purpose` column; `uploadUrlIsNonNull` fails with `String`" cannot be observed (C11, global "see them fail for the stated reason"). Replace with: `Expected: compile failure (findByPurpose… is not defined).`

**S7. Task 3 and O3: the full-context test does not prove what the plan says.** Task 3 leaves `ResourceServiceImpl` with no dependency on `UploadTargetGuards`, so a cycle is impossible at that commit. The first commit that can have one is Task 4. The claim itself is true: a constructor walk from `GameServiceImpl` covers `GameMetadataServiceImpl`, `LocationServiceImpl`, the three resolvers, `GamePermissionPrincipals`, `LeaguePrincipalAttributeContributor` and `PermissionServiceImpl`, and none reaches `ResourceServiceImpl`, `GameMediaServiceImpl` or `ChatMessageServiceImpl`. Only the attribution is wrong.
- Task 3 test comment: `// full context: proves the three guards are wired`.
- O3: "Task 4's first `@SpringBootTest` run is the proof, because it adds the `ResourceServiceImpl` → `UploadTargetGuards` edge."

**S8. Plan-mandated duplication in Task 6.** `UploadRateLimiter` repeats the two-band builder from `ResolveUrlRateLimiterImpl.createBucketEntry` and the literal rounding from `UserIcalTokenController.java:35`. A reviewer reads this as verbatim duplication and rates it Important, labelled plan-mandated. `resource` cannot use core, and an extraction into `common` would touch core and user, outside U2's scope. Record the decision in Task 6 and in the PR's flagged list:

> Third per-user Bucket4j limiter, a deliberate copy: `resource` may not depend on `core`, and a shared helper in `common` is a separate chore.

### Optional

**O-1. Timing oracle (residual, no change).** A missing id returns before the participant, invitee and Cerbos work, so an unknown id may answer measurably faster than an unreadable one. Every other read path has the same property, ids are sequential, and C2 scopes the rule to responses. Record it as accepted in the PR.

**O-2. Task 3: `UserProfilePictureUploadGuard` denial logging.** `otherId → NotFound` has no log, but Global Constraints say each denial logs once. It is unreachable through the API, because the controller always passes `principal.id()`. Either add `(log READ/NOT_FOUND)` to the table row or add "(unreachable; no log)".

**O-3. Task 4: put the limits in the SDL** (`SD:238`). The review calls the client's allowlist a stale copy, and nothing in the schema states the real one. On the arms: `userProfilePicture` "JPEG, PNG or WebP, up to 5 MiB."; `gameMedia` and `chatMedia` "JPEG, PNG, WebP or GIF up to 10 MiB; MP4, MOV or WebM up to 100 MiB." (Task 5 would own this, since the policy lands there.)

**O-4. W3: use the client's contract helper.** `it("selects field, code and retryAfterSeconds…")` only inspects the object. `__tests__/helpers/schema-contract.ts` `validateOperation("mutation", callArg)` validates the spreads against the committed schema, and the settings, chat and game action tests already use it. It would also catch a W-U2 built on an unsynced schema, which is the only way the merge order can go wrong.

**O-5. Task 3 / W3: the chat `Denied` branch is unreachable under today's policies.** `chat-room:read` and `chat-message:send` both resolve to `chat_room_member` (`cerbos/policies/chat_room.yaml`, `chat_message.yaml`), so the second check never fails and `chat.media.errors.notPermitted` cannot appear. Keeping both follows C2 and survives a policy change, at one extra Cerbos call per upload. Leave as is, or drop the chat `notPermitted` copy and fall back to the server message.

**O-6. Task 7: sanitizer.** Adequate as specified; see Q4 below. If U3's `Content-Disposition` is a concern, widen step 3 to `[\p{C}\p{Zl}\p{Zp}]`, because U+2028 and U+2029 are not in `\p{C}`. Step 2's "fails with INTERNAL_ERROR" is probably imprecise: a NUL is likely to surface as SQLState 22021, which `handleDataIntegrityViolationException` answers as BAD_REQUEST. Not verified. Say "fails with a top-level error".

**O-7. Tasks 5-7: specify the negative-path helper.** `UploadTestFixtures.requestUpload` hardcodes `f.bin` and size 1024, inlines values and extracts `resourceId`, so it cannot serve these tests or carry a NUL. Add to Task 5's Interfaces: `RequestUploadIntegrationTest.request(tester, contextLiteral, filename, mimeType, size)`, which sends `$input` as a variable and returns `__typename`, `field` and `code`. The W3 snippet's `getMaxSizeLabel(file.type)` also needs a note: the profile avatar's file is `selectedFile`, and `profile.picture.errors` has no `{limit}`, so pass nothing there.

---

## Part 1: API-shape review

### Q1. SDL shape

Sound. Every item conforms or is a documented deviation; two doc fixes are S4 and O-3.

| Item | Judgement | Grounding |
|---|---|---|
| `UploadTargetNotFoundError { message, targetId: ID! }` | Good. Echoes only the caller's id. Generic type justified because `resource` cannot build per-domain errors. The record name and `Long` → `ID!` follow `GameNotFoundError` | C2 step 2, C9, `SD:238` |
| `UploadNotPermittedError implements Error & AuthorizationError` | Good. Lists both interfaces. Name deviates from `Insufficient<Domain>RoleError`, and the SDL says why. `SchemaConventionsTest` restricts only names matching `Insufficient\w*RoleError`, so no test objects | C8, C1, review §3.2 |
| `InvalidInputError` codes `UNSUPPORTED_FILE_TYPE`, `FILE_TOO_LARGE` on `mimeType`, `size` | Good. Bare field names match `maxUses`, `expiresAt` | C1 |
| `TARGET_NOT_ACCEPTING_MEDIA`, `TARGET_READ_ONLY` with `field: null` | Acceptable. The field is already nullable; review prefers this over a new type. Docs must follow (S4) | C1, C6, review §3.2 |
| `RateLimitedError` member | Good. The type is reused, and `common` is an OPEN module, so `resource` may import it | C1, `J:common/package-info.java` |
| `…Input` renames | Good. The Java DTOs follow `…InputGraphQLDto` | `GQL:77` |
| `uploadUrl: String!` | Good. Always present once LOCAL is gone | `SD:195`, C6 |
| Remove `InvalidUploadContextError` | Good. `@oneOf` runs first. Only `T:…/ResourceControllerGraphQlTest.java:84,120` name it, and Task 4 covers both | `GQL:15`, `SD:130-147` |
| `@PreAuthorize`, typed errors in a service transaction | Unchanged and correct | `SEC:129`, `SEC-B:61`, `RES:171` |
| Placement in `G:errors.graphqls` | Good | C12 |

### Q2. D6, D7 and undeclared errors

**Both hold.**
- **D6.** With `USER_PROFILE_PICTURE` the only generic purpose, `confirmUpload` already passes `principal.id()` as the expected owner, so no target failure exists. Declaring the members now would describe a state the service cannot produce. The non-uploader `deleteResource` staying FORBIDDEN matches C1's legacy rule and is pinned by a named test. U4 is recorded in "Later PRs".
- **D7.** Confirm keeps domain errors, and the request and confirm rules share one source: `GameMediaCreateCheck`, `isReadable` and `MEDIA_ADD_STATUSES` for games; `chat-message:send` and `readOnlyAt` for chat.

**No undeclared union error.** Exception by exception:

| Path | Thrown | Declared? |
|---|---|---|
| `requestUpload` | `UploadTargetNotFoundException`, `UploadNotPermittedException`, `InvalidInputException`, `UploadRateLimitException` | All caught; union members exist in the commit that introduces each throw (T4, T4, T4, T6) |
| `confirmUpload`, `confirmGameMediaUpload`, `sendChatMessage` after T8 | `ResourceNotFoundException` for `resource_metadata` | `ResourceNotFoundError` is in all three unions; the two domain controllers split on resource name (`GameMediaController` by `"game"`, `ChatMessageController` by `RESOURCE_NAME`) |
| `deleteResource` after T9 | `ResourceNotFoundException`, `AccessDeniedException` | Union and top-level FORBIDDEN (D6) |

`InvalidInputException(null, …)` must never reach `GraphQLExceptionAdvice:111` (`Map.of` NPE on null). The controller catches it; a Task 10 step 6 checklist item already requires that every exception is caught. `forPurpose`'s ISE is unreachable until U4 adds context arms.

### Q3. Existence leaks

**No response reveals a private game or chat room.**

| Step | Stranger on private game | Non-member on room |
|---|---|---|
| Shape (`@Valid`) | Reads no target | Same |
| Load | Missing → `NotFound` | Same |
| Read | Denied → same `NotFound`, same message, echoed id | Same, before `getReadOnlyAt()` |
| Action | Not reached | Not reached |
| Lifecycle | Not reached | Not reached |
| File policy | Not reached (`guardRefusal_winsOverBadFile`, `strangerWithPdf…`) | Same |
| Rate limit | Not reached, so a limited stranger still sees `NotFound` | Same |

The switch is the first statement, `generateKey` moves after it, and Tasks 5 and 6 append in order. The plan's text and C2 agree. Task 9's purpose check sits before Cerbos, so game and chat ids stop answering FORBIDDEN versus not-found. Task 8 closes the same distinction on confirm. A profile-picture id still answers FORBIDDEN on delete (D6), which is harmless because the data is public and is no game or room. The only residual is timing (O-1).

### Q4. Security of the guards

- **SPI and startup check: sound.** Placement matches `GameFinalizationHook`. `core` and `notification` already allow `resource :: domain` and `resource :: service`, so no `allowedDependencies` edit is needed. There is no `@ApplicationModuleTest` anywhere, and slices do not scan `@Component`, so the startup throw cannot break a partial context. No bean cycle exists (S7). No `@Lazy` (`SP:135,188`).
- **Transactions: sound.** Guards return decisions, use `Optional` finders and do not catch, so S11 cannot recur. `isReadable` is a plain method.
- **D8: sound.** A move, not a copy. `isReadable` already uses the enriched principal (C2 step 2).
- **Rate limit (D9, PO-U2-1): placed and keyed correctly.** Runs after authz and policy, matching `GameMediaServiceImpl:108-113,126-128`. Keyed on the authenticated id, so an attacker cannot exhaust another user's budget. Consuming before the write means a failed insert costs one token, which is acceptable. It meters minted URLs only, so refused requests remain unmetered database and Cerbos work, like every other mutation. Single-instance memory is fine for local-only. O2's no-eviction is bounded by users.
- **Keys and sanitizer: adequate.** `{prefix}/{target}/{uuid}.{ext}` contains no user input, and `format` is resolved from the allowlist. Step order is right: `\p{C}` removal runs before the `..` test, so `.​.` is caught. Java's `\p{C}` includes surrogates. `Normalizer` tolerates lone surrogates. The 255 cap is nearly unreachable behind `@Size(max = 255)` (only NFC growth), but harmless. Removing `Cf` also removes ZWJ and ZWNJ, which is a cosmetic cost in a display-only name.

### Q5. W-U2 coverage and merge order

**Coverage is complete.** The table's rows cover every breaking change; request-time refusals of SCHEDULED, CANCELLED and non-participant targets fall under "New union members", since the client sees them as toasts. Verified against the client:
- `InvalidUploadContextError` has no hits in `src`, `__tests__` or `tests`.
- Context inputs are inlined in `__args`.
- `deleteResource` is called only from `profile-avatar.tsx:126,152`.
- `uploadUrl: null` appears once, in `tests/fixtures/mock-data/chat.ts:184`, and only one spec uploads (`chat.spec.ts:190`).
- The game and chat allowlists match the policy; only the profile differs.
- `requestProfilePictureUpload` sends `placeholder: true`, which stays valid.

**Merge order is safe, with no broken window.** With U2 merged and W-U2 pending, the client works: the PUT is unchanged, `errorFragment` matches every new member, and `... on RequestUploadResponse` selects a now-non-null field. The reverse order would be the failure: W3's spreads on a union without those members fail GraphQL validation on every upload. The plan's numbered order prevents that, and O-4 would catch it mechanically.

---

## Part 2: Pre-flight table

### Task pairs (shared file or interface)

| Pair | Produces → consumes | Found |
|---|---|---|
| T1 → T2 | Six enum names → V1 `CHECK` literals, `@Enumerated` | Match. `keyPrefix` values match today's `ResourceKeyGenerator` prefixes |
| T1 → T3 | `isLogo()` → startup check | Match |
| T1 → T5 | `fromMime`, `allows`, `maxBytes` → `acceptedFormat` | Match. `allows` runs before `maxBytes`, so video at 0 gives `UNSUPPORTED_FILE_TYPE` |
| T1 → T7 | `extension()`, `mimeType()` → key and write | Match |
| T1 → T9 | `confirmedGenerically()` → `deleteResource` | Match. False only for game and chat |
| T1 → W2 | Profile formats and 5 MiB → client constants | Match (`1024²`, PO-U2-2) |
| T2 → T3 | `GameMediaServiceImpl` both | Separate regions (`:158` vs ctor and `authorizeCreateAction`) |
| T2 → T4 | 4-arg ctor, `RequestUploadRequest(purpose, targetId, …)`, arm mapping, `fixtures.purpose` → `+UploadTargetGuards`, `toRequest`, `seedPendingUpload(String purpose, …)` | Match. T2's test list is complete: `ResourceControllerGraphQlTest` uses only `PresignedUrlResponse` with a real URL, so it needs no T2 edit |
| T2 → T7 | `generateKey(purpose, id, filename)` → `(purpose, id, format)` | Planned change. One caller, no direct test |
| T2 → T8 | `lockPendingUpload` signature → last-check rewrite | Match. The `canUserPerformAction` overload exists, and `ResourceMetadata` satisfies its bound |
| T2 → T9 | `get/setPurpose` → `deleteResource`, test `setUp` | Match |
| T2 → T10 | Deletions → gate greps | Match. All gate greps are empty or expected on `main` today |
| T3 → T4 | `forPurpose`, sealed decision → guard switch | Match. **S7** (cycle-proof attribution) |
| T3 → T10 | No `package-info` edit | Holds. Verified in `core` and `notification` |
| T4 → T5 | Controller `InvalidInputException` catch, union member → file errors | Match. Available before T5 throws |
| T4 → T6 | Union, exact-members test, ctor → `+RateLimitedError`, `+UploadRateLimiter` | Test handled. **S1** (ctor tests unlisted) |
| T4 → T8 | `GameMediaUploadIntegrationTest` both | No overlap. T8's `:95-110` test uses `player` and is not one of the migrated seven |
| T4 → T9 | New integration tests use real `requestUpload` | Valid. They run on started games and member rooms |
| T5 → T6 | `acceptedFormat` → `consume` after it | Match, InOrder-tested. T5's doc gains T6's sentence |
| T5 → T7 | `format` local → sanitize, key, `setMimeType` | Match. In T5's own commit the return value is unused; acceptable for one commit |
| T8 → T9 | `ResourceServiceImpl`, `ResourceService`, `schema.graphqls` | Separate methods and docs. Line numbers shift after T5 and T6; "locate by name" covers it |
| T2 → W1 | `String!` → `uploadUrl: string` | Match |
| T4, T5, T6 → W3 | Codes, type names, `retryAfterSeconds`, `AuthorizationError` → `uploadFailureReason` | Exact string match; both fragments are valid once W1 syncs |
| T9 → W-U2 table | Delete restriction → "none" | Holds |
| W1 → W3 | `RequestUploadResult`, three call sites | Applies in order; W3 extends the failure branch W1 defines |
| W2 → W3 | `en.json`, `getMaxSizeLabel` | **B2** (key collision). "Only game and chat call it" conflicts with W3's "each call site" (O-7) |
| W1 → W4 | Mock, comments → grep | Clean after W1 |

### Tasks (self-consistency and green commits)

| Task | Agrees with itself? | Commit green? |
|---|---|---|
| T1 | Yes. `gameAndChat_allowEveryFormat` is written `@Test` with an EnumSource comment; make it `@ParameterizedTest` | Yes |
| T2 | No: Step 2 expected text (**S6**). Otherwise accurate; a grep of `src/test` finds no reference to the removed API outside its list | Yes |
| T3 | No: cycle claim (**S7**). Guard table consistent with the code; `findById` and `isReadable` exist; the `GameMediaServiceImplTest:120` ctor is the only instantiation. **S3** applies | Yes |
| T4 | No: **B1**. Files list omits `InvalidInputError.java`, though Interfaces and `git add` include it. All seven migrations verified by tracing each test's seeding; no eighth exists | Once B1 is fixed |
| T5 | Yes. "Pass unchanged" verified: all three suites use `image/png`. **S3**, **O-7** apply | Yes |
| T6 | No: **S1**. **S2**, **S3**, **S8** apply | Yes; the `git add` path covers the unlisted tests |
| T7 | Yes. All sanitizer rows trace correctly through the six steps. **O-6** | Yes |
| T8 | Yes | Yes. The `ResourceControllerGraphQlTest` confirm cases use `ResourceNotFoundException` |
| T9 | Yes | Yes |
| T10 | Yes | n/a |
| W1 | No: **S5** | Yes |
| W2 | Yes. Existing tests stay valid; `MAX_IMAGE_SIZE + 1` is still too large for a profile picture | Yes |
| W3 | No: **B2**. The gallery tests need a new upload harness (the file has none). `actions.test.ts` exact-shape assertions are correctly listed for update | Once B2 is fixed |
| W4 | Yes | n/a |

### Plan-mandated items a task reviewer would flag

- Tests with no stated assertion: **S3**.
- Verbatim duplication: **S8**. D8 is a move and not a finding.
- Test that passes before the change: `it("always PUTs…")`, **S5**. `nonUploader_deleteProfilePicture_staysTopLevelForbidden` also passes first, but the plan says so and it pins D6.
- Timing-dependent test: **S2**.
