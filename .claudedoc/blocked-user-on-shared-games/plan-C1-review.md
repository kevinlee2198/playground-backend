# Adversarial review of plan-C1.md (C1a and C1b)

Reviewed against client `main` `a935945` (worktree `playground-web-client-w2a`), `design.md` (§0, D1–D5, D13–D15, §4, §7) and the B1a-1 client gate in `plan-B1a.md` Task 4G. I worked by reading only and ran nothing.

## Verdict

**Ready after changes.** I found no Blocker and no Major. The eight findings are all Minor. Most are wording fixes, and two add a one-line check. None of them changes the design, the split or the order. Findings 1 and 2 should be fixed before dispatch, because a fresh implementer who sees only Task 3 could otherwise go wrong without noticing (finding 1) or drift into Task 4 (finding 2). The rest can be fixed while editing.

Counts: Blocker 0, Major 0, Minor 8.

## Findings

### Minor

#### M1. Task 3 Step 3 says a clean tsc proves every position took `<GameUser>`. It does not for leaf positions.

- **Plan:** Task 3 Step 3 (line 585): "`npx tsc --noEmit` must then be clean; it is the check that every server-data position took `<GameUser>`."
- **Code:**
  - `src/app/[locale]/game/[id]/page.tsx:120-133` holds the ten `let` declarations typed `XStatsNode[]`. Their responses are `any`.
  - `src/components/game/live/game-detail-client.tsx:55-64` holds the ten stats props.
- **What goes wrong:** `UserRef` is a subtype of `GameUser`, so `StatsNode<UserRef>` can be assigned wherever `StatsNode<GameUser>` is expected.
  - Suppose an implementer leaves the page's `let`s, or GameDetailClient's props, at the default `<UserRef>`. tsc stays clean, because the values come from `any`, and a narrow type passes into a wider one.
  - The tests pin only GameStats's props, the reducer's state and the event type.
  - The result is a client that type-checks while claiming hidden rows can never reach GameDetailClient. A later reader of `GameDetailClient` then has no compiler help if they add a `row.node.user.displayName` use there.
  - Nothing crashes today. That is why this is Minor.
- **Fix:** replace the sentence with a grep check in Step 4.
  - `grep -c "Node<GameUser>\[\]" "src/app/[locale]/game/[id]/page.tsx"` should print 10.
  - The same grep on `src/components/game/live/game-detail-client.tsx` should print 10. Adjust the pattern if D1 spells the type differently, for example `BasketballStatsNode<GameUser>[]`.
  - Then reword the sentence: tsc proves only that the consumers compile; the grep proves the leaves were widened.

#### M2. Task 3's game-stats test puts a HiddenUser in a team roster that is still typed `UserRef[]`.

- **Plan:** Task 3 Step 1, "groups a team's rows by its User members …" (line 579): `roster: [user(1, "Alice"), hidden]`.
- **Code:** in `src/lib/types/game.ts`, `TeamInstanceDetail.roster` is `UserRef[]` until Task 4 widens it (Task 4 "Files", line 596).
- **What goes wrong:** written as a typed `GameDetail` literal, the fixture fails `tsc` in Task 3 Step 4. The implementer then either widens `roster` early, which takes Task 4's type change and its tsc fallout into Task 3, or adds an ad hoc cast without knowing it is intended. The existing tests in that file build games `as unknown as GameDetail`, but the plan does not tell the implementer to follow that pattern for this test.
- **Fix:** add one sentence to that test: "Build the game `as unknown as GameDetail`, as the existing tests do. The roster type widens in Task 4, not here."

#### M3. The "never treats a hidden side as the viewer" test cannot catch the mistake its "Catches" line names.

- **Plan:** Task 2 Step 1 (line 554). Task 4's "You" badge check has the same wording.
- **Code:**
  - `src/components/game/individual-participant-list.tsx:52` compares `p.participant?.id === currentUserId`.
  - In the test, `renderList` defaults `currentUserId: 1` (`__tests__/components/game/individual-participant-list.test.tsx:69`).
- **What goes wrong:**
  - A HiddenUser has no `id`, so `undefined === 1` is false whatever D4 does. The test passes for any implementation that does not throw.
  - It still has value as a crash guard: an implementation that reads through the hidden participant would throw. But "Catches: a hidden side matched as the viewer" overclaims. A reviewer may count it as coverage for a branch it does not exercise.
- **Fix:** reword the Catches line to "the list throwing, or offering Leave, on a hidden side (guard)". Or, if a real catch is wanted, also render once with `currentUserId: undefined`. In that case a bare `p.participant?.id === currentUserId` would match the hidden side and show "Leave Game".

#### M4. The DC8 page scan counts occurrences in the whole file, not per stats root.

- **Plan:** Task 1 Step 1, "is the stats user selection of all ten game page queries" (line 524). The same applies to the Task 6 count of 11 `gameUserFragment` in page.tsx (line 656).
- **Code:** in `src/app/[locale]/game/[id]/page.tsx`, the ten stats queries are at `:146` through `:424`. `load-game.ts` keeps `recordedBy: userRefFragment` in a separate file.
- **What goes wrong:** the two conditions "ten matches" and "no `userRefFragment` in the file" together do pin all ten in practice. The only case they miss is a query selecting the user inline as `{ id: true, displayName: true }` while another position gains an extra `user: gameUserFragment`. That is unlikely, so this is a note rather than a defect.
- **Fix (optional):** add "and `source` does not match `/user: \{/`" to the test.

#### M5. Task 1 Step 2 predicts "fail to import". The actual failure is different.

- **Plan:** Task 1 Step 2 (line 530): "the `gameUserFragment` tests fail to import; … the ten-root `it.each` … guards that pass once the import exists".
- **Code:** `__tests__/lib/graphql-fragments.test.ts` uses named ESM imports from `@/lib/graphql-fragments`. Under Vitest, a missing named export arrives as `undefined`; the file does not fail to load.
- **What goes wrong:**
  - The equality test and the two participant-fragment tests fail on assertions. They do not fail with an import error.
  - In the ten-root `it.each`, `user: undefined` is dropped by json-to-graphql-query, so `validateOperation` returns `[]`. The ten rows therefore pass at RED.
  - An implementer who expects an import error and sees 10 passes plus assertion failures may think something is wrong and stop.
- **Fix:** reword to: "the three `gameUserFragment` tests fail on their assertions (the export is `undefined`); the ten-root `it.each` passes at RED and is a guard".

#### M6. The new `describe("selections")` in participant-actions.test sets a persistent mock that leaks.

- **Plan:** Task 1 Step 1 (line 526): `beforeEach(() => { vi.clearAllMocks(); mockAuthMutate.mockResolvedValue(...) })`.
- **Code:**
  - `vitest.config.mts` has no `restoreMocks` or `mockReset`. `vi.clearAllMocks()` clears call records but keeps implementations.
  - Every existing test in `__tests__/[locale]/game/participant-actions.test.ts` uses `mockResolvedValueOnce`.
- **What goes wrong:** if the new describe is placed before existing describes, the `{ data: null, errors: [...] }` default persists. Any existing test that queues fewer `Once` values than the calls it makes then gets the "stop" error instead of `undefined`. I found no existing test that currently relies on falling through to `undefined`, so this is a latent hazard, not a predicted failure.
- **Fix:** add "place it last in the file", or use `mockAuthMutate.mockReset()` in the new `beforeEach` as the stats-save test does (line 528).

#### M7. The Playwright lock path is session-specific.

- **Plan:** Conventions (line 68), Task 6 Step 4 (line 647).
- **What goes wrong:** `/tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock` is one session's scratchpad. A later controller session has a different scratchpad, and agents in two sessions would not share the lock. Line 68 already says "If the controller names a different lock file in a dispatch, use that one". That makes this a process note only.
- **Fix (optional):** say that the controller must name the lock in every dispatch.

#### M8. A team whose members are all hidden shows a different header count in stats than on its team card.

- **Plan:** D5 and D6. The design intends this: D13 counts a hidden member in the team size but filters the stats.
- **Code:**
  - `src/components/game/game-stats.tsx` computes the header as `memberCount = group.stats.length || group.users.length`.
  - `team-card.tsx:143` shows the badge as `team.roster.length`.
- **What goes wrong:** for a team whose roster holds only hidden members and that has no stats rows, the stats header says 0 while the card says N. This does not happen today, because the roster cannot be hidden yet. It follows the design's own rule.
- **Fix:** none needed. Recorded so the QA pass does not report it as a bug.

## User-visible changes against today's backend

Today the backend never sends a `HiddenUser`, so every hidden branch is dead code. The only change a user can see is the stats filter in the fallback (singles) path of `groupByTeam`:

1. **Stats tables in singles games** now show only rows whose user is a current side of the game. Rows are dropped for:
   - a former player, where the side's `participant` is null;
   - anyone who is not a side, including the viewer's own rows after they left the game.
2. **The group header count** in that table follows the filtered rows.
3. **Team games:** grouping is unchanged.
4. **Response shape:** the extra `__typename` in the responses changes nothing rendered. Task 1 Step 5 guards this.

## Checked and found sound

- **Completeness:** every selection and consumer of a roster, a singles participant, a stats row user, a game member and an invitation invitee is covered, or correctly left out of scope. I checked:
  - the game page and `load-game.ts`;
  - `use-game-subscription.ts`, all four roster positions plus `basketballStats.user`;
  - `participant-actions.ts`, all four rosters, with `addIndividualParticipant` already using inline fragments;
  - the six `*-stats-actions.ts` `RESPONSE_FIELDS` (the save actions return ids only);
  - `game/actions.ts` (`gameMemberSelection`, `loadGameMembers`, `loadMoreGames` via `participantNodeFragment`);
  - `invitation-actions.ts`;
  - the feed, games list, home, profile and notification paths.

  No `HasUser` usage exists in the client.
- **Validity:**
  - Every planned selection validates on today's `schema.graphqls`.
  - It stays valid once rosters and singles sides become unions in B1a-1, and once stats rows, members and invitations do in B1b. The outer `__typename` is required so a `HiddenUser` returns `{ __typename }`.
  - C1a alone passes B1a-1's gate, which runs every `__tests__` file containing "schema-contract".
  - Nothing in C1a is valid at B1a-1 but invalid at B1b without C1b also fixing it.
- **Split and order:**
  - C1b depends only on C1a plus main.
  - Each task's tsc, lint and Vitest steps hold at its commit, except M2.
  - The counts are consistent: 965 → 1,004 → 1,008 → 1,012 → 1,017, then 1,023 → 1,030, with 74 → 75 → 77 files.
- **Tests:**
  - The RED expectations hold, apart from the wording in M5.
  - Each listed required mutation would turn the named test red.
  - The Task 6 grep of today's direct selections prints the expected lines.
- **Playwright (Task 5):**
  - The assertions use only text, role and `textContent`, so they are not engine-dependent. They hold under `content-visibility`, because `toContainText` reads textContent.
  - The mocks are shaped correctly. "Carol Hidden" models the full `User` row the server sends during the B1a-1 period. Hidden rows are `{ __typename: "HiddenUser" }`.
  - `main table` hits only the stats tables, because the score forms render tables only in edit mode.
  - The RED proof (render through `RosterRow` plus `stats: allStats`) fails both tests in the way stated.
- **Decisions and readings:**
  - DC1–DC11 and the two chosen readings agree with the code and with D13.
  - DC4 is sound: the reducer skips hidden incoming rows and leaves existing hidden rows in place.
  - `deriveTeamName` with a hidden count removes today's `undefined.trim()` throw.
- **Rules:**
  - No comments.
  - No barrels.
  - next-intl and Typography are used.
  - Tests use `fireEvent`.
  - Response types use `field: T | null`, and invitations use `inviter: … | null`.
  - `HiddenUserAvatar` is `aria-hidden`, and the remove label names "Hidden player".
  - Nothing is built for C2.

## Could not determine by reading

- **Dialogs in jsdom:** I could not confirm that the Base UI Dialog and AlertDialog behave in jsdom for the new C1b tests in Task 7 (lines 690–691) and Task 8 (line 716). No AlertDialog test exists in the repository. The ownership-transfer test clicks through an AlertDialog. The ScrollArea guard for `typeof ResizeObserver` is fine.
- **Probe results:** F14 says save inputs need only `userId` and `gameId`. Separately, the plan reports probe results in F2, F5, F6 and F16. I could not re-run any of them.
- **Backend SDL:** I did not see the actual SDL of B1a-1 and B1b. I checked validity against the design's description of the unions.
- **Firefox and WebKit:** behaviour of the new Playwright spec in those engines is unchecked. Task 6 Step 4 runs the bare suite once.
- **C1b gate:** whether B1b has its own client gate is unclear. If it does not, C1b is first checked at the C2b schema sync.
- **W2a-2 overlap:** overlap with the W2a-2 plan, which is being written now, is not assessed, as instructed.
