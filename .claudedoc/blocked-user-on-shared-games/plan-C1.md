# Blocked users on shared games, web client C1 (C1a and C1b): tolerant selections and "Hidden player": Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The web client accepts a game where a user the viewer is in a block with appears as a `HiddenUser`, before the backend starts sending one. Every selection of a field that becomes a union validates against today's schema and against the backend's next two schemas. A hidden entry renders as "Hidden player". The stats tables never show a name beside a hidden side.

After C1a a user:
- opens a game whose team roster contains a hidden member and sees the team with a "Hidden player" row (placeholder avatar, muted text, no profile link, never marked "You", no remove control yet), counted in the team size. The team's derived name counts the hidden member in its "+N" without naming them;
- opens a singles game with a hidden side and sees "Hidden player" in the side's card, score block and hero. The side keeps its remove control, labelled "Remove member Hidden player";
- sees, in a singles game's stats, only the rows of players the page lists as a User side. The rows of a former player, of anyone not on the game, and any hidden row are left out;
- keeps receiving live basketball stats correctly when hidden rows arrive.

After C1b a user (an organizer):
- sees a hidden editor in Manage Editors as "Hidden player", with no username, no transfer control and no remove control;
- sees a hidden invitee in Sent Invitations as "Hidden player", with no username and with its Cancel control;
- sees "You've been invited!" without an "Invited by" line when the inviter is hidden.

Against today's backend every hidden branch is dead code. The one change visible today is the singles stats filter (see the PR outlines).

**Two pull requests.** The whole change is about 1,430 changed lines, over the 1,200 line limit, so it is split along the backend's own split:
- **C1a** covers the fields backend B1a-1 turns into unions (team rosters, singles sides) and the stats filter that must already be in place when B1a-1 ships (design D13 "Stats filter"). It also changes the stats selections, which are valid today. **C1a must merge before backend B1a-1.** About 1,000 lines, Tasks 1–6.
- **C1b** covers the fields only backend B1b changes (game editors, invitations). **C1b must merge before backend B1b**; it is not needed for B1a-1. About 430 lines, Tasks 7–9. It needs C1a's `HiddenUser` type and message key, so it is cut from `main` after C1a merges.

**Not in C1a or C1b** (do not drift into them):
- `npm run schema:sync`, `HiddenUser.id`, `gameUserWithHandleFragment`, the remove control on a hidden team member, `HiddenUser:${id}` keys (all C2a);
- the remove control on a hidden editor, hidden stat rows shown as "Hidden player", the reducer keyed by `${__typename}:${id}` (all C2b);
- `Game.selfRemovedUsers` (a later W2a PR, after B1a);
- notification `addedBy` / `inviter` (`graphql-fragments.ts:379`, `:383`) and `GameMedia.addedBy` (`:63`): other types, design F5;
- `GameRecording.recordedBy`: already nullable and already handled (W2a-1).

**Architecture:**
- One shared selection, `gameUserFragment = { __typename: true, __on: [{ __typeName: "User", ...userRefFragment }] }`, replaces `userRefFragment` at every roster and stats position that uses the full user. Server-action responses that select fewer fields use the same shape inline (`{ __typename: true, __on: [{ __typeName: "User", id: true, displayName: true }] }`).
- Types: `HiddenUser { __typename: "HiddenUser" }`, `GameUser = UserRef | HiddenUser`, and the guard `isUserRef`. Stats node types get a type parameter (`StatsNode<U extends GameUser = UserRef>`), so the data coming from the server is typed `<GameUser>` while the twenty stats tables and forms keep reading `UserRef` rows unchanged.
- Rendering: `HiddenUserAvatar` (Lucide `UserRound`, `aria-hidden`) plus the muted text "Hidden player" (`game.participants.hiddenPlayer`), wherever a person's place is listed.
- The stats filter lives in `game-stats.tsx`'s `groupByTeam`: every group keeps only rows whose `user` is a `User` listed on the page as a roster member or a singles side.

**Tech stack:** Next.js 16.1.6 (App Router), React 19, TypeScript strict, next-intl ^4.8.2, json-to-graphql-query 2.3.0, graphql-js 16.12.0 (through `__tests__/helpers/schema-contract.ts`), Vitest 4.0.18 + Testing Library (jsdom, `fireEvent`), Playwright with Next `testProxy` + MSW, lucide-react ^0.563.0.

**Spec:**
- `/home/kevinlee/workspace/playground/playground-backend-blocked/.claudedoc/blocked-user-on-shared-games/design.md`: §0, D1–D5, **D13 (the C1 part; C2a and C2b are context only)**, D14, D15 (C1 row), D18, §4 (owner questions, built on their defaults), §7 item 4.
- The backend plan that depends on C1a: `plan-B1a.md` (same folder), Task 4G Step 2 (the client gate).
- Every file and line reference below was read in `/home/kevinlee/workspace/playground/playground-web-client-w2a` at client `main` `a935945` (W2a-1 merged; its files are identical to `c467a55`). Locate code by name; line numbers are hints.

## Global Constraints

- **Worktree and branch.**
  - Worktree: `/home/kevinlee/workspace/playground/playground-web-client-c1`.
  - C1a branch `feat/blocked-user-c1a-hidden-players`, cut from client `main` `a935945`. C1b branch `feat/blocked-user-c1b-hidden-editors`, cut from client `main` after C1a has merged and been pulled, in the same worktree.
  - The controller creates the worktree and branch, runs `npm ci` in it, and copies this plan to `/home/kevinlee/workspace/playground/playground-web-client-c1/.claudedoc/blocked-user-on-shared-games/plan-C1.md` before Task 1 (C1a), and creates the C1b branch before Task 7. Implementers read the plan there; that copy is never staged. Implementers never create branches, merge or rebase; Step 0 of Tasks 1 and 7 checks.
  - Every command starts with `cd /home/kevinlee/workspace/playground/playground-web-client-c1 &&`. A subagent's shell starts in another directory and resets between calls.
  - Logs go to `/home/kevinlee/workspace/playground/playground-web-client-c1/.superpowers/sdd/c1/` (git-ignored by `.superpowers/sdd/.gitignore`, which a fresh worktree does not have: Task 1 Step 0 creates it). Name them `t<N>-red.log`, `t<N>-green.log`, `t<N>-pw-red.log`, `t<N>-pw-green.log`.
  - Diff bases: `.superpowers/sdd/c1/base-c1a.txt` (Task 1 Step 0) and `.superpowers/sdd/c1/base-c1b.txt` (Task 7 Step 0).
- **Skills.** Before writing code, load `/vercel-react-best-practices` (every task) and `/web-design-guidelines` (Tasks 2, 4, 7, 8), and read `.claude/skills/json-to-graphql-query-guidelines/SKILL.md` (Tasks 1, 7, 8). The guideline rules this PR must meet are already written into the Decisions below, so a failed guideline fetch does not block a task.
- **TDD.**
  - Each task writes its failing tests first and records the RED run in its log.
  - A test that passes before the change is a **guard**; it is marked "guard" below and its passing run is recorded.
  - A test that fails to import or compile before its task (a new export, a new type member) is RED, not a guard. A test that fails today because the component throws on a `HiddenUser` is RED.
  - Every non-guard test names the break it catches ("catches: …" below).
- **Required mutations.** Each task lists them. The reviewer applies each by hand with the Edit tool, runs the named test, sees it fail, and undoes it with the Edit tool. Mutations are never committed.
- **Schema contract.**
  - Every selection this plan changes, and every D13 selection that needs no change, gets a `validateOperation` (or `validateDocument`) test from `__tests__/helpers/schema-contract.ts`, plus an assertion on its shape. Validation alone cannot fail today (a direct selection on a `User` field is valid now); the shape assertion is what fails if a selection is reverted. Validation is what fails against the next schema.
  - The helper builds the schema from `git show HEAD:schema.graphqls`. This plan does not change `schema.graphqls`.
  - `... on HiddenUser` must never appear in C1a or C1b: it is invalid against today's schema ("Unknown type HiddenUser"; probed).
  - **Backend B1a-1's client gate** (`plan-B1a.md` Task 4G Step 2) checks out client `main`, swaps in B1a-1's SDL, and runs every test file under `__tests__` that contains `schema-contract`. It expects `__tests__/[locale]/game/participant-actions.test.ts` to be one of them (C1a Task 1 adds that import), and every such file to pass. So every contract test in C1a must hold against a schema where `TeamInstance.roster` is `[GameUser!]!` and `IndividualParticipantWho` includes `HiddenUser`; the shapes below do (probed against a patched schema).
- **Commands.**
  - Vitest: `npm test -- run <files> 2>&1 | tee <log>`. Quote paths with brackets: `"__tests__/[locale]/game/actions.test.ts"`.
  - Type check: `npx tsc --noEmit` (it includes `__tests__/` and `tests/`). Lint: `npm run lint`. Neither needs a lock.
  - **Every Playwright run** is: `flock <lock> npx playwright test --project=chromium --reporter=list <spec files> 2>&1 | tee <log>`. Never run Playwright outside the lock. The controller names the lock path in every dispatch; use that one. The path written in this plan, `/tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock`, is only the planning session's scratchpad and is the default only when a dispatch names none.
  - `--reporter=list` is required: the config's `html` reporter opens a report server on failure and blocks the shell.
  - Before a Playwright run, check port 3000: `ss -ltnp 'sport = :3000'`. Playwright reuses a running server (`reuseExistingServer` is true locally). If one is listening, `readlink /proc/<pid>/cwd` must be this worktree; otherwise stop and report.
  - Read results from the log file. Never re-run a test only to grep for another part of its output.
  - During tasks run Playwright on the affected specs with `--project=chromium`. The bare three-browser `npx playwright test` runs once per PR, in the ready gates (Tasks 6 and 9). A chromium run is never called "the full suite".
- **Project rules (`CLAUDE.md`) that bind this plan.**
  - Response types use `field: T | null`, never `field?: T | null`.
  - No barrel files; import from the defining file.
  - GraphQL selections are `json-to-graphql-query` objects, never query strings.
  - All visible text goes through the Typography components (`TypographyMuted`, `TypographySmall`, …) and next-intl; every string lives in `messages/en.json`. The one new key is `game.participants.hiddenPlayer`.
  - `cn()` for conditional classes. Navigation imports (`Link`) come from `@/i18n/navigation`.
  - Ternaries, not `&&`, for conditional rendering in new code.
  - No new test packages; `fireEvent`, not user-event.
  - Engine traps: WebKit gives a broken `<img>` a 0×0 box (assert names as text, not avatar visibility); Firefox ignores synthesized `mouse.wheel`.
- **Comments.** None, in code or tests. `.claude/agents/comment-sicko.md` keeps only legal headers, vendor-forced gotchas, lint pragmas for faulty rules, public-API JSDoc and external issue links. Nothing in this plan qualifies.
- **Editing.** Source edits use the Edit and Write tools only (no `sed -i`, heredocs or shell redirection into source files; redirection into the log folder is fine). Never `git stash`, `git checkout -- <path>` or `git restore` over work.
- **Git.**
  - Stage explicit paths. Never stage `.claudedoc/` or `.superpowers/`.
  - One commit per task, after the checkpoint passes: `git add <paths> && git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
  - A denied `git add` or `git commit` is reported, never worked around.
- **Checkpoint after each task (run by the controller).** After the task's GREEN run: code simplifier, then the comment-sicko pass, then a code reviewer (who applies the required mutations), then fix rounds, then the commit. All on Opus. Implementers dispatch no subagents.
- **PR descriptions.** Never link `.claudedoc` files. End with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed ("deployed" means merged to `main` and pulled locally).

## Review Focus

Concrete cases a reviewer must see working, each with its proof.

1. **A game page with a hidden team member loads** (the crash this series fixes would otherwise move into the client: `UserAvatar` calls `getInitials(undefined)` and throws).
   - Expected: the team card lists "Hidden player" with a decorative placeholder avatar, no link, no "You" badge, no remove control; the badge counts the member ("2 members").
   - Tests: `game-participants.test.tsx` "shows a hidden team member as Hidden player, without a link, a You badge or a remove control" and "counts a hidden member in the team size" (Task 4); Playwright `game-detail-hidden-player.spec.ts` "team game" (Task 5).
2. **A singles game with a hidden side loads and keeps its remove control.**
   - Expected: "Hidden player" in the side card with a placeholder avatar and no link; a button "Remove member Hidden player" that removes that side by its `IndividualParticipant.id`; Join still offered to the viewer.
   - Tests: `individual-participant-list.test.tsx` (Task 2); Playwright "singles game" (Task 5).
3. **A singles stats table never shows a name next to "Hidden player"** (design D13 "Stats filter").
   - Expected: only rows whose user is a `User` side on the page. Between B1a-1 and B1b the hidden person's row still arrives with their name and is dropped here.
   - Tests: `game-stats.test.tsx` "keeps only the rows of a singles game's User sides" (Task 3); Playwright "singles game" ("Carol Hidden" absent, Task 5).
4. **Team names never name a hidden member and never miscount.**
   - Expected: `[Ann, hidden]` → "Ann +1"; `[A, B, hidden]` → "A, B +1"; only hidden → the fallback; `[hidden]` with guest Gus → "Gus +1". Unchanged without hidden members.
   - Tests: `participant-utils.test.ts` (Task 4).
5. **Live basketball stats do not collide on hidden rows.**
   - Expected: an incoming hidden row is skipped; an existing hidden row is left as it is, never replaced by another hidden row.
   - Tests: `game-live-reducer.test.ts` (Task 3).
6. **Every changed selection is tolerant now and pinned.**
   - Expected: every roster and stats-user selection is `__typename` plus `... on User`; all validate today; reverting any one fails a test.
   - Tests: Task 1 (C1a) and Tasks 7, 8 (C1b); backend B1a-1's client gate.
7. **A hidden editor gets no transfer and no remove control, and never "@undefined"** (C1b).
   - Tests: `manage-editors-dialog.test.tsx` (Task 7).
8. **A hidden invitee shows "Hidden player" and can still be cancelled; a hidden inviter leaves "Invited by" out** (C1b).
   - Tests: `invite-users-dialog.test.tsx`, `invitation-action-card.test.tsx` (Task 8).

---

## Findings (what the code does today)

All evidence is from `playground-web-client-w2a` at `a935945`.

| # | Area | Today | Evidence |
|---|---|---|---|
| F1 | Schema today | `TeamInstance.roster: [User!]!` (`schema.graphqls:1506`); `union IndividualParticipantWho = User \| GuestParticipant` (`:1526`); `GameMember implements HasUser & Node` with `user: User!` (`:1250-1252`); `GameInvitation.inviter: User!` (`:2839`), `invitee: User!` (`:2843`); each `*Stats.user: User!` (e.g. `BasketballStats`, `:8870`). | file named |
| F2 | Validity on today's schema (probed) | `roster { __typename ... on User { …userRef } }`, the same with `{ id displayName }`, `user: gameUserFragment` under each of the ten stats roots, and the member and invitee shapes in D2 all validate (`[]`) against the committed schema and against a scratch schema patched to B1a+B1b's shape (`[GameUser!]!`, `GameUser!`, `inviter: User`). Today's direct selections fail on the patched schema ("Cannot query field … on type GameUser"). `... on HiddenUser { id }` fails today ("Unknown type HiddenUser"). `gameUserFragment` prints `{ __typename ... on User { __typename id displayName username profilePicture { __typename ... on ImageResource { thumbnailUrl } } } }`. | `node` probe and throwaway Vitest in the scratchpad (see Self-review) |
| F3 | D13 references that moved (all in `src/`) | `graphql-fragments.ts` rosters `:277` (D13 `:271`) and `:317` (`:311`); `gameInvitationFragment` `inviter :405`, `invitee :406` (`:397`/`:398`); `viewerInvitationFragment.inviter :415` (`:407`); notification `addedBy :379`, `inviter :383` (`:371`/`:375`). `use-game-subscription.ts` `TeamRosterUpdatedEvent` roster `:91` (`:89`), `basketballStats.user :100` (`:98`), participant fragments `:75`/`:79` (`:73`/`:77`), plus a fourth roster through `participantDetailNodeFragment` at `:62` that D13 does not list. `game/actions.ts` `gameMemberSelection.user :45` (`:44`), `loadGameMembers` user `:568` (`:566`), `addGameEditor` use `:601` (`:599`), `transferGameOwnership` use `:666` (`:664`). Unchanged: `participant-actions.ts:50/:98/:161/:206/:248`; the ten save `RESPONSE_FIELDS` lines; `page.tsx` stats `user` at `:146 :186 :218 :248 :283 :310 :334 :374 :399 :424`; `load-game.ts:18`; `invitation-actions.ts:215`. | `grep -rnE "(roster\|user\|invitee\|inviter\|recordedBy\|addedBy\|participant): *(\{\|[a-zA-Z]+Fragment)" src` |
| F4 | D13's exit-check grep | `grep -rn "roster\|user: userRefFragment\|user: { id: true, displayName: true }\|invitee\|inviter" src` does **not** match `gameMemberSelection.user` (`actions.ts:45`, `user: { id: true, firstName: …`) nor `loadGameMembers`' multi-line `user: {` (`:568`). No selection of a changed field exists outside the D13 table; the other `user:` hits are `Query.user`, chat and follow selections (`user/[username]/page.tsx:40`, `:64`; `user/[username]/actions.ts:37`, `:86`, `:203`, `:271`; `chat/actions.ts`; `use-chat-subscription.ts`). | the grep above |
| F5 | Crash sites `tsc` will **not** flag | `individual-participant-list.tsx:45-49` narrows with a type predicate `participant: UserRef \| null`, so after the union widens `tsc` stays quiet while a `HiddenUser` side reaches `UserAvatar` (`:145`), whose `getInitials(user.displayName)` throws (`user-avatar.tsx:14-15`; probed: rendering `UserAvatar` with `{ __typename: "HiddenUser" }` throws). | files named; probe |
| F6 | Consumers `tsc` flags once the types widen | Dry run on a scratch copy, 22 errors: `game-participants.tsx:50`; `game-stats.tsx:78-79`; `invitation-action-card.tsx:64`; `invite-users-dialog.tsx:112`, `:346`, `:357`; `live/game-detail-client.tsx:185`; `manage-editors-dialog.tsx:125`, `:141`, `:152`, `:176`, `:193`, `:290`, `:319`; `score/participant-utils.ts:14`, `:32`; `team-card.tsx:73`, `:206-211`. After the drafted code of D3–D9: only `__tests__/components/game/live/game-live-reducer.test.ts:324` and `:327` (`e.node.user.id`). `eslint` on the drafted files is clean. | `npx tsc --noEmit` on the scratch copy |
| F7 | Stats grouping | `game-stats.tsx` `groupByTeam` (`:61-111`): team groups already keep rows by roster id (`:107-109`), and `users: team.roster` (`:79`) becomes the tables' `availableUsers`. A game without teams puts **every** row in one group (`stats: allStats`, `:99`), so a row of someone who is not a side (a former player, a hidden person) is shown. The group header count is `group.stats.length \|\| group.users.length`. `getStatsForSport` `:357`. | file named |
| F8 | Live reducer | `live/game-live-reducer.ts:51-73` keys incoming and existing basketball rows by `user.id`; hidden rows would all share the key `undefined` and overwrite each other. State types at `:7`, `:15`, `:19`. | file named |
| F9 | Team card | `team-card.tsx`: `isUserOnTeam` `:72-73`; badge count `team.roster.length` `:143`; roster map `:204-213` renders `RosterRow` (`:339-406`: `UserAvatar`, `Link` to `/user/${username}`, "You" badge, a remove button labelled "Remove member" when `isEditor`); `userToRemove` state `UserRef` `:70`. | file named |
| F10 | Names | `score/participant-utils.ts`: `deriveTeamName` `:7-22` (reads every roster member's `displayName`), `getParticipantName` `:24-34`. Consumers: `game-card`, `game-score-block`, tennis/pickleball/volleyball/simple scores, `game-detail-hero`, `game-detail-client:133`, `team-card:81`, `game-stats:77`. | files named |
| F11 | Editors and invitations | `manage-editors-dialog.tsx`: remove `:125`, transfer `:141`, `memberUserIds :152`, row `:173-219` (`getFullName(member.user)`, `@{member.user.username}`, Transfer and Remove buttons when `!isOwner`), descriptions `:290`, `:319`. `getFullName` returns `displayName` when there is no first and last name (`lib/utils.ts:41-49`), so a hidden editor would render an empty name and "@undefined". `invite-users-dialog.tsx`: `excludedIds :111-114`, invitation list `:335-376` (name `:346`, `@username :357`, Cancel labelled "Cancel" with no name). `invitation-action-card.tsx:64`: `invitation.inviter.displayName` (throws on null). | files named |
| F12 | Tests today | Baseline `npm test -- run`: **73 files, 965 tests, all pass.** Contract-test files: `graphql-fragments`, `use-game-subscription`, `use-notification-subscription`, `load-game`, and the actions tests of `feed`, `settings`, `upload`, `chat`, `components/notification`, `game/actions`. `participant-actions.test.ts` (643 lines) does not import the helper. Only `basketball-stats-actions.test.ts` exists for the save actions. No test files for `team-card` (rendered for real by `game-participants.test.tsx`), `manage-editors-dialog`, `invite-users-dialog`, `invitation-action-card`. | `grep -rln schema-contract __tests__`; baseline run |
| F13 | Page file | The ten stats queries sit inside `src/app/[locale]/game/[id]/page.tsx` (`:141-440`); a page file may not export them. W2a-1's precedent for page-file selections is a `readFileSync` scan in `__tests__/lib/graphql-fragments.test.ts:114-124`. | files named |
| F14 | Save actions | The 20 exported save functions (single and Bulk, six files) return early on `response.errors?.length > 0` before reading data, so a mocked `{ data: null, errors: [{ message: "stop" }] }` captures the sent selection with no `console.error`. All 20 inputs need only `userId` (+ `gameId` for single saves); every stat field is optional. `participant-actions.ts` and `game/actions.ts` (`addGameEditor`, `transferGameOwnership`) return early the same way; `loadGameMembers` reads `response.data?.game?.members?.edges ?? []`. | files named; probe |
| F15 | Playwright | No spec mocks stats today. The page queries stats only when signed in and the game is not SCHEDULED; the response shape is `{ data: { tennisStats: { edges: [{ node }] } } }`. `withMeGuardMap` routes by top-level field (`tests/fixtures/test-fixtures.ts:60-77`). The mocked viewer is user id `1` (`tests/fixtures/test-ids.ts`). `mockLoggedGame` is a COMPLETE singles tennis game with two User sides (`tests/fixtures/mock-data/games.ts:82-139`); `mockGame` defaults give the viewer `addParticipants` and `enterStats`. | files named |
| F16 | Base UI avatar | `<Avatar aria-hidden="true">` puts `aria-hidden` on the root `span[data-slot="avatar"]`; lucide's `UserRound` svg also carries `aria-hidden="true"` (probed render). | probe |

## Design corrections

| # | Design says | This plan does | Why |
|---|---|---|---|
| DC1 | D15: C1 is one PR of ~1,050 lines. | **Two PRs**: C1a (Tasks 1–6, ~1,000, before B1a-1) and C1b (Tasks 7–9, ~430, before B1b). | Measured production diff is ~470 lines, not ~365, and the tests D13 asks for come to ~960, so one PR would be ~1,430, over the 1,200 limit. The split follows the backend's: B1a-1 needs only C1a. |
| DC2 | D13 Types: `GameMember.user: GameUser`. | `GameMember.user: GameMemberUser \| HiddenUser`, with `GameMemberUser` gaining `__typename: "User"`. | The member selection has `firstName`/`lastName` and no `profilePicture`; the dialog calls `getFullName`. `UserRef` does not describe it. |
| DC3 | D13 Types: `GameInvitation.invitee: GameUser`, `inviter: UserRef \| null`. | `invitee: (InvitationUserRef & { __typename: "User" }) \| HiddenUser`; `inviter: InvitationUserRef \| null`; `ViewerGameInvitation.inviter: { id: number; displayName: string } \| null`. | The selections are `{ id username displayName }` and `{ id displayName }`; `UserRef` would claim fields that are not selected. |
| DC4 | D13 Types: "each `*StatsNode.user: GameUser`". | `StatsNode<U extends GameUser = UserRef>` and each sport node `XStatsNode<U extends GameUser = UserRef> extends StatsNode<U>`. Server-data positions use `<GameUser>`; the twenty tables and forms keep the default. | The tables and forms read `user.displayName` and `user.id` from rows that `groupByTeam` has already filtered to Users. A plain `GameUser` would force a narrowing edit in twenty files for rows that can no longer be hidden. |
| DC5 | D13: with a null `inviter`, "You're invited" without a name, as a new `messages/en.json` key. | The "Invited by" line is left out; no new key. | The card's title is already "You've been invited!" (`game.invitations.pendingTitle`). A second line saying the same adds nothing. |
| DC6 | D13 exit check: the `grep` in D13's first paragraph. | Replaced by the ready-gate checks of Tasks 6 and 9. | It misses both GameMember selections (F4). |
| DC7 | D13 lists `loadGameMembers`' selection (`:566`) as a second edit. | `loadGameMembers` uses `node: gameMemberSelection`, so the member shape is defined once. | Its inline node is identical to `gameMemberSelection` today; one shape means one edit now and in C2b. |
| DC8 | D13 Tests: "contract tests for … the ten stats queries". | Each of the ten stats roots is validated with `{ id: true, user: gameUserFragment }`, and a `readFileSync` scan of `page.tsx` pins `user: gameUserFragment` ten times and no `userRefFragment`. | The queries live in the page file, which cannot export them (F13); W2a-1 used the same scan. |
| DC9 | D13 Tests: unit tests for `team-card`. | They go into `__tests__/components/game/game-participants.test.tsx`, which already renders the real `TeamCard` with its mocks. Its `next-intl` mock learns `memberCount`'s `count`. | No `team-card` test file exists; the existing harness is the cheaper one. |
| DC10 | D13 Components: `manage-editors-dialog.tsx` and `invite-users-dialog.tsx` "render a hidden … as Hidden player". | They narrow on `user.__typename === "User"` inline, not with `isUserRef`. | `isUserRef` narrows to `UserRef`; these shapes are `GameMemberUser` and `InvitationUserRef`. |
| DC11 | D13 lists three subscription positions (`:73`, `:77`, `:89`). | The contract test covers all four rosters the subscription document contains (`:62`, `:75`, `:79` through `participantDetailNodeFragment`, `:91` direct). | The event game's participants at `:62` use the same fragment and are a roster position too. |

## Decisions

### D1. Types

`src/lib/types/game.ts` (Task 2), after `GuestParticipant`:

```ts
export interface HiddenUser {
  __typename: "HiddenUser";
}

export type GameUser = UserRef | HiddenUser;

export type IndividualParticipantWho = UserRef | GuestParticipant | HiddenUser;

export function isUserRef(
  member: GameUser | IndividualParticipantWho | null,
): member is UserRef {
  return member?.__typename === "User";
}
```

- Task 4: `TeamInstanceNode.roster: GameUser[]` and `TeamInstanceDetail.roster: GameUser[]`.
- Task 7: `GameMemberUser` gains `__typename: "User"` as its first member; `GameMember.user: GameMemberUser | HiddenUser` (DC2).
- Task 3, `src/lib/types/stats/base.ts`:

```ts
import type { GameUser, UserRef } from "@/lib/types/game";

export interface StatsNode<U extends GameUser = UserRef> {
  id: number;
  user: U;
  game?: GameRef;
}
```

  Each of the ten node interfaces in `baseball.ts` (3), `basketball.ts`, `football.ts` (3), `pickleball.ts`, `tennis.ts`, `volleyball.ts` becomes `export interface XStatsNode<U extends GameUser = UserRef> extends StatsNode<U> {`, importing `type GameUser, type UserRef` from `@/lib/types/game` (DC4). These positions use `<GameUser>` (Task 3): the ten `let` declarations in `page.tsx` (`:120-133`); the ten stats props of `GameDetailClient` (`live/game-detail-client.tsx:55-64`) and of `GameStats` (`game-stats.tsx` props); `LiveGameState.basketballStats`, the `SYNC_FROM_SERVER` action and `createInitialState` (`game-live-reducer.ts:7`, `:15`, `:19`); `BasketballStatsSavedEvent.basketballStats: BasketballStatsNode<GameUser>[]` (`src/lib/types/game-event.ts`).
- Task 8, `src/lib/types/game-invitation.ts` (DC3): `inviter: InvitationUserRef | null`; `invitee: (InvitationUserRef & { __typename: "User" }) | HiddenUser` (`import type { HiddenUser } from "@/lib/types/game"`); `ViewerGameInvitation.inviter: { id: number; displayName: string } | null`.

### D2. Selections

`src/lib/graphql-fragments.ts`, directly after `userRefFragment` (Task 1):

```ts
export const gameUserFragment = {
  __typename: true,
  __on: [{ __typeName: "User", ...userRefFragment }],
};
```

| Position | Today | After | Task |
|---|---|---|---|
| `participantNodeFragment` roster (`graphql-fragments.ts:277`) | `roster: userRefFragment` | `roster: gameUserFragment` | 1 |
| `participantDetailNodeFragment` roster (`:317`) | same | same | 1 |
| `use-game-subscription.ts:91` (`TeamRosterUpdatedEvent`) | `roster: userRefFragment` | `roster: gameUserFragment` | 1 |
| `use-game-subscription.ts:100` (`basketballStats.user`) | `user: userRefFragment` | `user: gameUserFragment` | 1 |
| `page.tsx` ten stats nodes (`:146 :186 :218 :248 :283 :310 :334 :374 :399 :424`) | `user: userRefFragment` | `user: gameUserFragment` | 1 |
| `participant-actions.ts:50`, `:161`, `:206`, `:248` | `roster: { id: true, displayName: true }` | `roster: { __typename: true, __on: [{ __typeName: "User", id: true, displayName: true }] }` (one line) | 1 |
| The ten `RESPONSE_FIELDS` `user` lines (`basketball :47`; `baseball :54 :193 :322`; `volleyball :44`; `tennis :49`; `pickleball :47`; `football :57 :198 :337`) | `user: { id: true, displayName: true }` | `user: { __typename: true, __on: [{ __typeName: "User", id: true, displayName: true }] }` (one line) | 1 |
| `gameMemberSelection.user` (`actions.ts:45`) | `user: { id, firstName, lastName, displayName, username }` | `user: { __typename: true, __on: [{ __typeName: "User", id: true, firstName: true, lastName: true, displayName: true, username: true }] }` | 7 |
| `loadGameMembers` node (`actions.ts:566-576`) | an inline copy of the member node | `node: gameMemberSelection` (DC7) | 7 |
| `gameInvitationFragment.invitee` (`graphql-fragments.ts:406`) | `invitee: notificationUserRefFragment` | `invitee: { __typename: true, __on: [{ __typeName: "User", ...notificationUserRefFragment }] }` | 8 |

- `page.tsx` and `use-game-subscription.ts` then have no use of `userRefFragment`; drop it from their imports and import `gameUserFragment` instead.
- **Unchanged and pinned by a guard:** `addIndividualParticipant`'s `participant` (`participant-actions.ts:98`, already `__typename` with `... on User` and `... on GuestParticipant`); the participant fragments' `participant` (`:284`, `:324`); `gameInvitationFragment.inviter`; `viewerInvitationFragment` (`{ id, status, inviter: { id, displayName } }`); `load-game.ts:18` `recordedBy`.

### D3. `HiddenUserAvatar` (`src/components/ui/user-avatar.tsx`, Task 2)

```tsx
export function HiddenUserAvatar({ size = "default" }: Pick<UserAvatarProps, "size">) {
  return (
    <Avatar size={size} aria-hidden="true">
      <AvatarFallback>
        <UserRound className="size-4" />
      </AvatarFallback>
    </Avatar>
  );
}
```

`import { UserRound } from "lucide-react";`. The avatar is decorative: the visible text "Hidden player" next to it is the accessible name of the entry (F16).

### D4. Singles side (Task 2)

`src/components/game/individual-participant-list.tsx`:
- Imports: `isUserRef, type GameParticipantDetail, type HiddenUser, type IndividualParticipantNode, type UserRef` from `@/lib/types/game`; `HiddenUserAvatar, UserAvatar` from `@/components/ui/user-avatar`.
- The `listedParticipants` predicate becomes `participant: UserRef | HiddenUser | null` (same filter expression: hidden sides stay listed).
- `currentUserParticipant = listedParticipants.find((p) => isUserRef(p.participant) && p.participant.id === currentUserId)`.
- In the card: `const who = participant.participant; const user = isUserRef(who) ? who : null; const name = user ? user.displayName : t(who ? "game.participants.hiddenPlayer" : "game.participants.formerPlayer");`.
- Avatar slot: `{user ? <UserAvatar user={user} size="lg" loading="lazy" /> : who ? <HiddenUserAvatar size="lg" /> : null}`.
- Everything else stays: the name sits in the existing `TypographySmall` with `text-muted-foreground` whenever `user` is null (the former-player styling), no `Link`, no hover lift; the remove button stays with `aria-label={`${t("game.participants.removeMember")} ${name}`}` ("Remove member Hidden player") and removes by `participant.id`.

`src/components/game/score/participant-utils.ts` `getParticipantName`, the individual branch:

```ts
const who = participant.participant;
if (who === null) return t("game.participants.formerPlayer");
if (who.__typename === "HiddenUser") return t("game.participants.hiddenPlayer");
return who.displayName;
```

### D5. Stats (Task 3)

`src/components/game/game-stats.tsx`:
- Imports: `isUserRef, type GameDetail, type GameUser, type IndividualParticipantNode, type TeamInstanceDetail, type UserRef` from `@/lib/types/game`.
- `groupByTeam`:

```ts
function groupByTeam<T extends StatsNode<GameUser>>(
  game: GameDetail,
  allStats: { node: T }[],
  fallbackGroupName: string,
  fallbackTeamName: string,
): TeamStatsGroup<T & { user: UserRef }>[] {
  function rowsOf(users: UserRef[]): { node: T & { user: UserRef } }[] {
    const userIds = new Set(users.map((u) => u.id));
    return allStats.filter(
      (edge): edge is { node: T & { user: UserRef } } =>
        isUserRef(edge.node.user) && userIds.has(edge.node.user.id),
    );
  }

  const teams: { name: string; users: UserRef[] }[] = [];
  for (const edge of game.participants.edges) {
    if (edge.node.__typename === "TeamInstance") {
      const team = edge.node as TeamInstanceDetail;
      teams.push({
        name: deriveTeamName(team, fallbackTeamName),
        users: team.roster.filter(isUserRef),
      });
    }
  }

  if (teams.length === 0) {
    const individualUsers: UserRef[] = [];
    for (const edge of game.participants.edges) {
      if (edge.node.__typename === "IndividualParticipant") {
        const participant = (edge.node as IndividualParticipantNode).participant;
        if (isUserRef(participant)) {
          individualUsers.push(participant);
        }
      }
    }
    if (individualUsers.length > 0) {
      return [{ teamName: fallbackGroupName, users: individualUsers, stats: rowsOf(individualUsers) }];
    }
  }

  return teams.map((team) => ({
    teamName: team.name,
    users: team.users,
    stats: rowsOf(team.users),
  }));
}
```

- `getStatsForSport(): { node: StatsNode<GameUser> }[]`. The `renderTable` casts (`group.stats as { node: TennisStatsNode }[]`, …) stay as they are.
- The fallback group's rows are now filtered too (F7): a former player's rows and rows of anyone who is not a User side disappear; its header count follows (`group.stats.length || group.users.length`). This is the one behaviour change visible today, and the design intends it ("the table and the participant list agree").

`src/components/game/live/game-live-reducer.ts`, `BasketballStatsSavedEvent` branch (imports `isUserRef, type GameDetail, type GameUser, type UserRef` from `@/lib/types/game`):

```ts
const incoming = event.basketballStats.filter(
  (bs): bs is BasketballStatsNode<GameUser> & { user: UserRef } => isUserRef(bs.user),
);
const incomingByUserId = new Map(incoming.map((bs) => [bs.user.id, bs]));

const updated = state.basketballStats.map((entry) => {
  const replacement = isUserRef(entry.node.user)
    ? incomingByUserId.get(entry.node.user.id)
    : undefined;
  return replacement ? { node: replacement } : entry;
});

const existingUserIds = new Set(
  state.basketballStats.flatMap((entry) =>
    isUserRef(entry.node.user) ? [entry.node.user.id] : [],
  ),
);
const appended = incoming
  .filter((bs) => !existingUserIds.has(bs.user.id))
  .map((bs) => ({ node: bs }));
```

Reading of D13's "skips rows whose user is not a User, in both the incoming and the existing lists": incoming hidden rows are dropped; an existing hidden row (from the server render) is never used as a key and is kept untouched. `GameStats` drops it from view anyway (D5 filter), so the other reading (removing it from state) shows the same page. C2b rekeys by `${__typename}:${id}`.

### D6. Teams (Task 4)

`src/components/game/score/participant-utils.ts` `deriveTeamName` (import `isUserRef` from `@/lib/types/game` as a value):

```ts
if (team.name) return team.name;

const visibleRoster = team.roster.filter(isUserRef);
const memberNames = [
  ...visibleRoster.map((u) => u.displayName),
  ...team.guests.map((g) => g.displayName),
].filter((n) => n.trim().length > 0);
const hiddenCount = team.roster.length - visibleRoster.length;

if (memberNames.length === 0) return fallback;
if (hiddenCount === 0 && memberNames.length === 2) return `${memberNames[0]} & ${memberNames[1]}`;
const shown = memberNames.slice(0, 2);
const overflow = memberNames.length - shown.length + hiddenCount;
return overflow === 0 ? shown[0] : `${shown.join(", ")} +${overflow}`;
```

Outputs without hidden members are unchanged (the existing tests are guards).

`src/components/game/team-card.tsx`:
- Imports: `isUserRef, type TeamInstanceDetail, type UserRef` from `@/lib/types/game`; `HiddenUserAvatar, UserAvatar` from `@/components/ui/user-avatar`.
- `isUserOnTeam = team.roster.some((u) => isUserRef(u) && u.id === currentUserId)`.
- The roster map:

```tsx
{team.roster.map((member, index) =>
  isUserRef(member) ? (
    <RosterRow
      key={member.id}
      user={member}
      isCurrentUser={member.id === currentUserId}
      isEditor={canManageParticipants}
      isPending={isPending}
      onRemove={() => setUserToRemove(member)}
    />
  ) : (
    <HiddenRosterRow key={`HiddenUser:${index}`} />
  ),
)}
```

- New, next to `RosterRow`:

```tsx
function HiddenRosterRow() {
  const t = useTranslations();

  return (
    <div className="flex items-center gap-3 py-2.5 px-1">
      <HiddenUserAvatar size="default" />
      <TypographyMuted as="span" className="truncate">
        {t("game.participants.hiddenPlayer")}
      </TypographyMuted>
    </div>
  );
}
```

  No link, no "You" badge, no remove control (C2a adds it with the handle). The badge count stays `team.roster.length` (D13: counted in the team size).
- `src/components/game/game-participants.tsx:50` and `src/components/game/live/game-detail-client.tsx:185`: `roster.some((u) => isUserRef(u) && u.id === currentUserId)`; add `isUserRef` to each file's `@/lib/types/game` import as a value import. Runtime is already safe there (a hidden entry has no `id`); the change is for the types.

### D7. Editors (Task 7)

`src/components/game/manage-editors-dialog.tsx`:
- `const tParticipants = useTranslations("game.participants");`; import `TypographyMuted` from `@/components/ui/typography`.
- `handleConfirmRemove`: `if (removeTarget?.user.__typename !== "User") return; const userId = removeTarget.user.id;` then the existing transition calls `removeGameEditor(gameId, userId)`. `handleConfirmTransfer` the same with `transferTarget` and `transferGameOwnership(gameId, userId)`.
- `memberUserIds = new Set(members.flatMap((e) => (e.node.user.__typename === "User" ? [e.node.user.id] : [])))`.
- In the row, `const user = member.user;` replaces `const name = getFullName(member.user);` and:
  - the name: `{user.__typename === "User" ? <span className="text-sm font-medium">{getFullName(user)}</span> : <TypographyMuted as="span">{tParticipants("hiddenPlayer")}</TypographyMuted>}`;
  - the username line: `{user.__typename === "User" ? <span className="text-xs text-muted-foreground">@{user.username}</span> : null}`;
  - the buttons: `{!isOwner && user.__typename === "User" ? (<div className="flex gap-1">…unchanged…</div>) : null}`. A hidden editor never gets a transfer control (D13); its remove control comes in C2b.
- The two descriptions: `name: removeTarget?.user.__typename === "User" ? getFullName(removeTarget.user) : ""` (and the same for `transferTarget`). They can no longer open for a hidden editor; this is for the types.

### D8. Invitations (Task 8)

`src/components/game/invite-users-dialog.tsx`:
- `const tParticipants = useTranslations("game.participants");`; import `TypographyMuted`.
- `excludedIds`: `...existingInvitations.flatMap((i) => (i.invitee.__typename === "User" ? [i.invitee.id] : []))`.
- The invitation row: the name is `{invitation.invitee.__typename === "User" ? <span className="text-sm font-medium">{invitation.invitee.displayName}</span> : <TypographyMuted as="span">{tParticipants("hiddenPlayer")}</TypographyMuted>}`; the username line renders only for a User (`: null`). The Cancel control is unchanged (it uses `invitation.id`).

`src/components/game/invitation-action-card.tsx:63-65`: `{invitation.inviter ? (<TypographyMuted className="text-sm">{t("invitedBy", { name: invitation.inviter.displayName })}</TypographyMuted>) : null}` (DC5).

### D9. Messages

`messages/en.json`, in `game.participants`, directly after `"formerPlayer": "Former player",`: `"hiddenPlayer": "Hidden player",` (Task 2). No other key changes in C1a or C1b.

### D10. Accessibility (from the web-interface guidelines)

- The placeholder avatar is `aria-hidden`; the entry's name is the visible text "Hidden player", so screen readers read the same as sighted users.
- "Hidden player" is plain text, never a link, so there is no focus stop that leads nowhere.
- The singles remove button keeps an accessible name that includes the entry ("Remove member Hidden player").
- Muted colour is not the only signal: the text itself says "Hidden player".
- No motion is added.

### D11. PR size

| Task | Content | Lines (±) |
|---|---|---|
| 1 | Roster and stats selections, contract tests | ~260 |
| 2 | Hidden singles side | ~120 |
| 3 | Stats types, filter, live reducer | ~320 |
| 4 | Hidden team members | ~170 |
| 5 | Playwright | ~130 |
| 6 | C1a ready gate | 0 |
| **C1a** | | **~1,000** |
| 7 | Editors: selection, types, dialog | ~220 |
| 8 | Invitations: selection, types, dialog, card | ~210 |
| 9 | C1b ready gate | 0 |
| **C1b** | | **~430** |

Production is about 470 lines in all (measured on a scratch copy), tests about 960.

## File map

**C1a**

**Create**
- `__tests__/[locale]/game/stats-save-selections.test.ts` (Task 1)
- `tests/pages/game-detail-hidden-player.spec.ts` (Task 5)

**Modify: source**
- `src/lib/graphql-fragments.ts`, `src/hooks/use-game-subscription.ts`, `src/app/[locale]/game/participant-actions.ts`, the six `src/app/[locale]/game/*-stats-actions.ts` files (`basketball`, `baseball`, `football`, `pickleball`, `tennis`, `volleyball`) (Task 1)
- `src/app/[locale]/game/[id]/page.tsx` (Tasks 1, 3)
- `src/lib/types/game.ts` (Tasks 2, 4), `src/components/ui/user-avatar.tsx`, `src/components/game/individual-participant-list.tsx`, `messages/en.json` (Task 2)
- `src/components/game/score/participant-utils.ts` (Tasks 2, 4)
- `src/lib/types/stats/base.ts`, `baseball.ts`, `basketball.ts`, `football.ts`, `pickleball.ts`, `tennis.ts`, `volleyball.ts` (all under `src/lib/types/stats/`), `src/lib/types/game-event.ts`, `src/components/game/game-stats.tsx`, `src/components/game/live/game-live-reducer.ts` (Task 3)
- `src/components/game/live/game-detail-client.tsx` (Tasks 3, 4)
- `src/components/game/team-card.tsx`, `src/components/game/game-participants.tsx` (Task 4)

**Modify: tests**
- `__tests__/lib/graphql-fragments.test.ts`, `__tests__/hooks/use-game-subscription.test.ts`, `"__tests__/[locale]/game/participant-actions.test.ts"` (Task 1)
- `__tests__/components/game/individual-participant-list.test.tsx` (Task 2)
- `__tests__/components/game/score/participant-utils.test.ts` (Tasks 2, 4)
- `__tests__/components/game/game-stats.test.tsx`, `__tests__/components/game/live/game-live-reducer.test.ts` (Task 3)
- `__tests__/components/game/game-participants.test.tsx` (Task 4)

**C1b**

**Create**
- `__tests__/components/game/manage-editors-dialog.test.tsx` (Task 7)
- `__tests__/components/game/invite-users-dialog.test.tsx`, `__tests__/components/game/invitation-action-card.test.tsx` (Task 8)

**Modify: source**
- `src/app/[locale]/game/actions.ts`, `src/lib/types/game.ts`, `src/components/game/manage-editors-dialog.tsx` (Task 7)
- `src/lib/graphql-fragments.ts`, `src/lib/types/game-invitation.ts`, `src/components/game/invite-users-dialog.tsx`, `src/components/game/invitation-action-card.tsx` (Task 8)

**Modify: tests**
- `"__tests__/[locale]/game/actions.test.ts"` (Task 7)
- `__tests__/lib/graphql-fragments.test.ts` (Task 8)

Nothing else. In particular, no `index.ts`, no `schema.graphqls` change, no `src/i18n/` change, and none of the files the parallel unsaved-changes-guard plan owns (the create form, its new hook, `BackButton`, the navbar search). `page.tsx` imports `BackButton` but C1a does not touch that import or its use.

---

## C1a

### Task 1: Tolerant roster and stats selections, with contract tests (about 260 lines)

No visible change. Every roster and stats-user selection becomes `__typename` plus `... on User`, and each is pinned.

**Files:** D2 (the Task 1 rows). Source: `graphql-fragments.ts`, `use-game-subscription.ts`, `[id]/page.tsx` (selections and import only), `participant-actions.ts`, the six `*-stats-actions.ts`. Tests: `graphql-fragments.test.ts`, `use-game-subscription.test.ts`, `participant-actions.test.ts`, `stats-save-selections.test.ts` (create).

**Interfaces:**
- Consumes: `validateOperation`, `validateDocument` from `__tests__/helpers/schema-contract.ts`.
- Produces: `gameUserFragment`; the contract test in `participant-actions.test.ts` that backend B1a-1's client gate expects.

- [ ] **Step 0: Preconditions.**
  - `mkdir -p /home/kevinlee/workspace/playground/playground-web-client-c1/.superpowers/sdd/c1`. If `.superpowers/sdd/.gitignore` does not exist, create it with the Write tool, content `*` and a newline.
  - `git branch --show-current` is `feat/blocked-user-c1a-hidden-players`; `git status --short` prints nothing (the untracked plan copy under `.claudedoc/` excepted); `git merge-base --is-ancestor a935945 HEAD` succeeds; `.claudedoc/blocked-user-on-shared-games/plan-C1.md` exists in the worktree. Otherwise stop and report.
  - `git merge-base HEAD main > /home/kevinlee/workspace/playground/playground-web-client-c1/.superpowers/sdd/c1/base-c1a.txt`.
- [ ] **Step 1: Write the failing tests.**
  - `__tests__/lib/graphql-fragments.test.ts`: import `gameUserFragment`, `participantDetailNodeFragment`, `userRefFragment` (add to the existing import). New `describe("gameUserFragment")`:
    - `it("selects __typename and the user reference fields under ... on User")`: `expect(gameUserFragment).toEqual({ __typename: true, __on: [{ __typeName: "User", ...userRefFragment }] })`. Catches: a field dropped, or `__typename` missing outside the inline fragment.
    - `it("is the roster selection of both participant fragments")`: for each of `participantNodeFragment` and `participantDetailNodeFragment`, `expect(f.__on).toContainEqual(expect.objectContaining({ __typeName: "TeamInstance", roster: gameUserFragment }))`. Catches: a card or the game page still selecting the roster directly.
    - `it.each(["basketballStats", "pickleballStats", "volleyballStats", "tennisStats", "footballOffensiveStats", "footballDefensiveStats", "footballSpecialTeamsStats", "baseballBattingStats", "baseballPitchingStats", "baseballFieldingStats"])("validates as the user of a %s row")`: `validateOperation("query", { [root]: { __args: { input: { gameIds: [1] }, first: 1 }, edges: { node: { id: true, user: gameUserFragment } } } })` is `[]`. Guard (today's schema accepts it; after B1b's sync this is what fails on a direct selection).
    - `it("is the stats user selection of all ten game page queries")`: `const source = readFileSync("src/app/[locale]/game/[id]/page.tsx", "utf8")`; `source.match(/user: gameUserFragment\b/g)?.length` is `10`, `source` does not contain `userRefFragment`, and `source` does not match `/user: \{/` (on `a935945` the page has no `user: {`, so this pins that no stats query selects its user inline). Catches: one stats query left on `userRefFragment` or written as a direct inline selection (DC8).
  - `__tests__/hooks/use-game-subscription.test.ts`, `it("selects every roster and the stats row's user through ... on User")`: render the hook as the neighbouring tests do and read `payload.query`. `const rosters = payload.query.split("roster { ").slice(1)`; `rosters` has length `4` and every entry starts with `"__typename ... on User { "`. `payload.query` contains `"basketballStats { id user { __typename ... on User { __typename id displayName username"`. `validateDocument(payload.query)` is `[]`. Catches: `TeamRosterUpdatedEvent` or the stats event selecting the user directly (DC11). The existing "subscribes with the full viewerCan selection …" test is the one B1a-1's negative gate run expects to fail on the pre-C1 client; leave it as it is.
  - `"__tests__/[locale]/game/participant-actions.test.ts"`: add `import { jsonToGraphQLQuery } from "json-to-graphql-query";` and `import { validateOperation } from "../../helpers/schema-contract";`. New `describe("selections")`, placed **last in the file**, with `beforeEach(() => { mockAuthMutate.mockReset(); mockAuthMutate.mockResolvedValue({ data: null, errors: [{ message: "stop" }] }); })` and `afterEach(() => mockAuthMutate.mockReset())` (add `afterEach` to the `vitest` import), so its default response never reaches the file's other tests, which all queue `mockResolvedValueOnce` after `vi.clearAllMocks()` (that clears calls, not implementations). The block contains:
    - `it.each([["addTeamParticipant", () => addTeamParticipant({ gameId: 1, name: "A", userIds: [2] }), "roster { __typename ... on User { id displayName } }"], ["updateTeamParticipant", () => updateTeamParticipant({ teamInstanceId: 1, name: "B" }), same], ["joinTeam", () => joinTeam({ teamInstanceId: 1, userId: 2 }), same], ["leaveTeam", () => leaveTeam({ teamInstanceId: 1, userId: 2 }), same], ["addIndividualParticipant", () => addIndividualParticipant({ gameId: 1, userId: 2 }), "participant { __typename ... on User { id displayName } ... on GuestParticipant { id displayName } }"]])("%s selects its users through inline fragments and validates", …)`: `await call()`; `const sent = mockAuthMutate.mock.calls[0][0]`; `jsonToGraphQLQuery({ mutation: sent })` contains the expected text; `validateOperation("mutation", sent)` is `[]`. Catches (first four): a roster selected directly. The `addIndividualParticipant` row is a guard (D13: "none").
  - `"__tests__/[locale]/game/stats-save-selections.test.ts"` (create). Mocks: `vi.hoisted` `mockAuthMutate`; `vi.mock("@/lib/graphql-request", () => ({ authMutate: mockAuthMutate }))`; `vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }))`. Import all 20 save functions from their six files (F14), `jsonToGraphQLQuery`, and `validateOperation` from `../../helpers/schema-contract`. `beforeEach`: `mockAuthMutate.mockReset(); mockAuthMutate.mockResolvedValue({ data: null, errors: [{ message: "stop" }] });`.
    - `it.each(rows)("%s selects the stat row's user through ... on User and validates")` over 20 rows `[name, () => call]`: single saves called with `{ userId: 2, gameId: 1 }`, Bulk saves with `(1, [{ userId: 2 }])`. Each: `await call()`; `const sent = mockAuthMutate.mock.calls[0][0]`; `jsonToGraphQLQuery({ mutation: sent })` contains `"user { __typename ... on User { id displayName } }"`; `validateOperation("mutation", sent)` is `[]`. Catches: any of the ten `RESPONSE_FIELDS` left direct (the Bulk and single save of each kind share one constant, so each constant is pinned twice).
- [ ] **Step 2: RED.** `npm test -- run __tests__/lib/graphql-fragments.test.ts __tests__/hooks/use-game-subscription.test.ts "__tests__/[locale]/game/participant-actions.test.ts" "__tests__/[locale]/game/stats-save-selections.test.ts" 2>&1 | tee …/t1-red.log`. Expected: the file loads (a missing named export arrives as `undefined` under Vitest). The three `gameUserFragment` tests (equality, participant fragments, page scan) fail on their assertions. The ten-root `it.each` **passes at RED** (json-to-graphql-query drops `user: undefined`, so the operation validates) and is a guard; so is the `addIndividualParticipant` row. The subscription test, the four roster rows and the 20 save rows fail on the expected text.
- [ ] **Step 3: Implement** the Task 1 rows of D2.
- [ ] **Step 4: GREEN.** The Step 2 command (`t1-green.log`), then `npm test -- run 2>&1 | tee -a …/t1-green.log` (expect **74 files, 1,004 tests**: 965 + 39), `npx tsc --noEmit`, `npm run lint`. All pass.
- [ ] **Step 5: Playwright guard.** `tests/pages/game-detail.spec.ts tests/pages/game-detail-logged.spec.ts tests/pages/games-list.spec.ts tests/pages/home.spec.ts` under the lock (`t1-pw.log`); all pass. Proves the new response shape (an extra `__typename`) changes nothing on the pages.
- [ ] **Required mutations:**
  - Put `roster: userRefFragment` back in `participantDetailNodeFragment` → "is the roster selection of both participant fragments" and the subscription test fail.
  - Revert `tennis-stats-actions.ts`'s `RESPONSE_FIELDS.user` to `{ id: true, displayName: true }` → the `saveTennisStats` and `saveTennisStatsBulk` rows fail.
  - Revert `joinTeam`'s roster → its row fails.
  - Change one `page.tsx` stats `user` back to `userRefFragment` (keeping the import) → "is the stats user selection of all ten game page queries" fails.
  - Remove the outer `__typename: true` from `gameUserFragment` → the equality test fails.
- [ ] **Step 6: Commit** (after the checkpoint): `fix(game): select rosters and stat-row users through "... on User" so hidden players can arrive`.

### Task 2: A hidden singles side (about 120 lines)

**Files:** D1 (the Task 2 part), D3, D4, D9. Modify `src/lib/types/game.ts`, `src/components/ui/user-avatar.tsx`, `src/components/game/individual-participant-list.tsx`, `src/components/game/score/participant-utils.ts` (`getParticipantName` only), `messages/en.json`, `__tests__/components/game/individual-participant-list.test.tsx`, `__tests__/components/game/score/participant-utils.test.ts`.

**Interfaces:**
- Consumes: nothing from Task 1.
- Produces: `HiddenUser`, `GameUser`, `isUserRef`, the widened `IndividualParticipantWho` (D1); `HiddenUserAvatar` (D3); the key `game.participants.hiddenPlayer` (D9). Tasks 3, 4, 7 and 8 use them.

- [ ] **Step 1: Write the failing tests.**
  - `individual-participant-list.test.tsx`: add `"game.participants.hiddenPlayer": "Hidden player"` to the `next-intl` mock's map. Add `const hiddenSide: GameParticipantDetail = { __typename: "IndividualParticipant", id: 14, participant: { __typename: "HiddenUser" }, metadata: null };`.
    - `it("shows a hidden side as Hidden player, with a decorative avatar and no profile link")`: `const { container } = renderList({ participants: [otherParticipant, hiddenSide] })`; `screen.getByText("Hidden player").closest("a")` is null; `screen.getAllByRole("link")` has length 1; `container.querySelectorAll('[data-slot="avatar"][aria-hidden="true"] svg')` has length 1. Catches: the side rendered through `UserAvatar` (throws today, F5), a link to `/user/undefined`, or an avatar announced to screen readers.
    - `it("names the hidden player in the remove button label and removes that side")`: `renderList({ participants: [otherParticipant, hiddenSide], canManageParticipants: true })`; `fireEvent.click(screen.getByLabelText("Remove member Hidden player"))`; `await waitFor(() => expect(removeIndividualParticipant).toHaveBeenCalledWith({ id: 14 }))` (import the mocked function from `@/app/[locale]/game/participant-actions`; add `fireEvent`, `waitFor` to the Testing Library import). Catches: the remove control dropped for a hidden side (design D13 ruling).
    - `it("never treats a hidden side as the viewer")`: `renderList({ participants: [hiddenSide], canJoin: true, canLeave: true })`; no "Leave Game"; "Join Game" present. Catches: the list throwing on a hidden side (today `UserAvatar` throws), or offering Leave on it. It cannot catch an id comparison that matches the hidden side: a hidden entry has no `id`, and `currentUserId` is a `number` that is never undefined here (the list renders only when `currentUserId != null`), so `tsc` is the check for that comparison (`p.participant.id` does not compile on `HiddenUser`). Not strengthened with `currentUserId: undefined`, which would test a state the app cannot reach.
  - `participant-utils.test.ts`:
    - `it("returns the hidden-player label for a hidden individual side")`: `getParticipantName({ __typename: "IndividualParticipant", id: 1, participant: { __typename: "HiddenUser" }, metadata: null }, t)` is `"game.participants.hiddenPlayer"`. Catches: `undefined` or "Former player" as a hidden side's name (cards, score blocks, hero).
- [ ] **Step 2: RED.** `npm test -- run __tests__/components/game/individual-participant-list.test.tsx __tests__/components/game/score/participant-utils.test.ts 2>&1 | tee …/t2-red.log`. Expected: the four new tests fail; the existing ones pass.
- [ ] **Step 3: Implement** D1 (Task 2 part), D3, D4, D9.
- [ ] **Step 4: GREEN.** The Step 2 command (`t2-green.log`), the full Vitest run appended (expect **74 files, 1,008 tests**), `npx tsc --noEmit` (the only file it flagged for this type change is `participant-utils.ts:32`, fixed by D4), `npm run lint`.
- [ ] **Required mutations:**
  - Return `t("game.participants.formerPlayer")` for a `HiddenUser` in `getParticipantName` → "returns the hidden-player label …" fails.
  - Remove `aria-hidden="true"` from `HiddenUserAvatar` → "shows a hidden side as Hidden player, with a decorative avatar …" fails.
  - Wrap the hidden name in the `Link` branch (use `who` instead of `user` for the link condition) → the same test fails.
- [ ] **Step 5: Commit** (after the checkpoint): `fix(game): show a hidden singles side as "Hidden player", keeping its remove control`.

### Task 3: Stats types, the stats filter and the live reducer (about 320 lines)

**Files:** D1 (the stats part), D5. Modify the seven files under `src/lib/types/stats/`, `src/lib/types/game-event.ts`, `src/app/[locale]/game/[id]/page.tsx` (the ten `let` types and the `@/lib/types/game` import only), `src/components/game/live/game-detail-client.tsx` (the ten stats prop types only), `src/components/game/game-stats.tsx`, `src/components/game/live/game-live-reducer.ts`, `__tests__/components/game/game-stats.test.tsx`, `__tests__/components/game/live/game-live-reducer.test.ts`.

**Interfaces:**
- Consumes: `GameUser`, `isUserRef` (Task 2); `gameUserFragment` selections (Task 1).
- Produces: `StatsNode<U>` and the ten generic node types; `groupByTeam`'s filter.

- [ ] **Step 1: Write the failing tests.**
  - `game-stats.test.tsx`. Add file-level mocks for the two tables the new tests render (the existing three tests only assert on `CollapsibleStats` buttons and still pass):
    - `vi.mock("@/components/game/tennis-stats-table", () => ({ TennisStatsTable: StubTable }))` and `vi.mock("@/components/game/basketball-stats-table", () => ({ BasketballStatsTable: StubTable }))`, where `StubTable` comes from `vi.hoisted` and renders `<div data-testid={`table-${teamName}`} data-rows={stats.map((s) => s.node.user.displayName ?? "?").join(",")} data-users={availableUsers.map((u) => u.displayName ?? "?").join(",")} />` (props typed loosely: `{ teamName: string; stats: { node: { user: { displayName?: string } } }[]; availableUsers: { displayName?: string }[] }`).
    - Helpers: `user(id, displayName)` returning a `UserRef`; `const hidden: HiddenUser = { __typename: "HiddenUser" }`; `row(id, u: GameUser)` returning `{ node: { id, user: u } } as { node: TennisStatsNode<GameUser> }` (and the same cast to `BasketballStatsNode<GameUser>` where needed).
    - `it("keeps only the rows of a singles game's User sides")`: tennis, COMPLETE, `enterStats`, sides Alice (`user(7, "Alice")`, side id 10), a hidden side (id 11) and a former-player side (`participant: null`, id 12); `tennisStats` rows Alice, Carol (`user(9, "Carol")`), and a hidden row. `screen.getByTestId(/^table-/)` has `data-rows="Alice"` and `data-users="Alice"`. Catches: the fallback group showing every row (F7), so a name sits beside "Hidden player".
    - `it("groups a team's rows by its User members and leaves hidden members out of the table's users")`: build the game `as unknown as GameDetail`, as the existing tests in this file do; `TeamInstanceDetail.roster` is still `UserRef[]` here and is widened in Task 4, not in this task. Basketball, COMPLETE, teams Home (`roster: [user(1, "Alice"), hidden]`) and Away (`roster: [user(2, "Bob")]`); `basketballStats` rows Alice, Bob, Carol (id 3) and a hidden row. `table-Home` has `data-rows="Alice"` and `data-users="Alice"`; `table-Away` has `data-rows="Bob"`. Catches: a hidden roster entry offered as a user to enter stats for, or a hidden row grouped by the key `undefined`.
  - `game-live-reducer.test.ts`:
    - Fix the existing "upserts basketball stats …" test, whose `e.node.user.id` no longer type-checks: replace the two `find` lookups and their expectations with `expect(nextState.basketballStats.map((e) => e.node.points)).toEqual([20, 15])`.
    - `it("skips an incoming hidden stats row")`: state `[makeStats(1, 8)]`; event rows `[makeStats(1, 20), { ...makeStats(3, 9), user: { __typename: "HiddenUser" } }]` (typed `BasketballStatsNode<GameUser>`); next `basketballStats.map((e) => e.node.points)` equals `[20]`. Catches: hidden rows appended under the key `undefined`.
    - `it("leaves an existing hidden stats row unreplaced and appends visible rows")`: state `[{ node: { ...makeStats(4, 4), user: { __typename: "HiddenUser" } } }]`; event rows `[{ ...makeStats(5, 9), user: { __typename: "HiddenUser" } }, makeStats(1, 20)]`; points equal `[4, 20]`. Catches: one hidden row overwriting another (F8).
- [ ] **Step 2: RED.** `npm test -- run __tests__/components/game/game-stats.test.tsx __tests__/components/game/live/game-live-reducer.test.ts 2>&1 | tee …/t3-red.log`. Expected: the four new tests fail; the rewritten upsert test and the rest pass.
- [ ] **Step 3: Implement** D1 (stats part) and D5. A clean `npx tsc --noEmit` proves only that the consumers compile: `StatsNode<UserRef>` is assignable to `StatsNode<GameUser>`, and the page's responses are `any`, so a `let` or a `GameDetailClient` prop left at the default `<UserRef>` still compiles. The grep in Step 4 proves those leaves were widened.
- [ ] **Step 4: GREEN.** The Step 2 command (`t3-green.log`), the full Vitest run appended (expect **74 files, 1,012 tests**), `npx tsc --noEmit`, `npm run lint`, and `grep -c "StatsNode<GameUser>" "src/app/[locale]/game/[id]/page.tsx" src/components/game/live/game-detail-client.tsx | tee -a …/t3-green.log`, which must print `10` for each file (the ten `let` declarations at `page.tsx:120-133`, one per line even where a declaration wraps; the ten props at `game-detail-client.tsx:55-64`; the files' imports name the types without a parameter, so nothing else matches). On the drafted scratch copy it printed 10 and 10; on `a935945` it prints 0 and 0.
- [ ] **Required mutations:**
  - Put `stats: allStats` back in the fallback group → "keeps only the rows of a singles game's User sides" fails.
  - Drop `<GameUser>` from `GameDetailClient`'s `initialTennisStats` prop → `tsc` stays clean and the Step 4 grep prints `9` for `game-detail-client.tsx`.
  - Use `users: team.roster as UserRef[]` instead of the filter → "groups a team's rows …" fails.
  - Replace `incoming` with `event.basketballStats` when appending (cast as needed) → "skips an incoming hidden stats row" fails.
  - Look up replacements with `incomingByUserId.get((entry.node.user as UserRef).id)` and key incoming rows the same way without the filter → "leaves an existing hidden stats row unreplaced …" fails.
- [ ] **Step 5: Commit** (after the checkpoint): `fix(game): show stats only for players listed on the game, and skip hidden rows in live stats`.

### Task 4: Hidden team members (about 170 lines)

**Files:** D1 (roster), D6. Modify `src/lib/types/game.ts`, `src/components/game/score/participant-utils.ts` (`deriveTeamName`), `src/components/game/team-card.tsx`, `src/components/game/game-participants.tsx`, `src/components/game/live/game-detail-client.tsx` (`:185` only), `__tests__/components/game/score/participant-utils.test.ts`, `__tests__/components/game/game-participants.test.tsx`.

**Interfaces:**
- Consumes: `GameUser`, `isUserRef`, `HiddenUserAvatar`, `game.participants.hiddenPlayer` (Task 2); `groupByTeam` already filters rosters (Task 3).
- Produces: `roster: GameUser[]`; `HiddenRosterRow` (module-private).

- [ ] **Step 1: Write the failing tests.**
  - `participant-utils.test.ts` (add `const hidden: HiddenUser = { __typename: "HiddenUser" }`):
    - `it("counts hidden roster members in the overflow, never by name")`: no name, roster `[user(1, "Ann"), hidden]` → `"Ann +1"`; roster `[user(1, "A"), user(2, "B"), hidden]` → `"A, B +1"`. Catches: a hidden member read as a blank name (throws today on `undefined.trim()`) or left out of the count.
    - `it("falls back to the unnamed label when every roster member is hidden")`: roster `[hidden, hidden]`, no guests → `"leagues.team.unnamed"`. Catches: "+2" with no name.
    - `it("names guests and counts hidden members")`: roster `[hidden]`, guests `[guest("g1", "Gus")]` → `"Gus +1"`. Catches: guests dropped beside hidden members.
  - `game-participants.test.tsx`:
    - Teach the `next-intl` mock values: `useTranslations: () => (key: string, values?: Record<string, unknown>) => key === "game.participants.memberCount" ? `${values?.count} members` : (map[key] ?? key)`, and add `"game.participants.hiddenPlayer": "Hidden player"`, `"game.participants.currentUser": "You"`, `"game.participants.removeMember": "Remove member"` to the map.
    - `const teamWithHidden: TeamInstanceDetail = { ...myTeam, roster: [...myTeam.roster, { __typename: "HiddenUser" }] }`.
    - `it("shows a hidden team member as Hidden player, without a link, a You badge or a remove control")`: `renderParticipants({ addParticipants: true }, [teamWithHidden])`; `screen.getByText("Hidden player").closest("a")` is null; `screen.getAllByText("You")` has length 1; `screen.getAllByRole("button", { name: "Remove member" })` has length 1; the hidden row's container (`screen.getByText("Hidden player").parentElement`) contains `[data-slot="avatar"][aria-hidden="true"]`. Catches: the row rendered through `RosterRow` (throws today), a link, a "You" badge rendered by `HiddenRosterRow`, or a remove control C1 cannot back. As in Task 2, it cannot catch an id comparison that matches the hidden entry (no `id`; `tsc` covers that).
    - `it("counts a hidden member in the team size")`: same render; `screen.getByText("2 members")` is present. Catches: the count changed to visible members only (D13: counted in the team size).
- [ ] **Step 2: RED.** `npm test -- run __tests__/components/game/score/participant-utils.test.ts __tests__/components/game/game-participants.test.tsx 2>&1 | tee …/t4-red.log`. Expected: the five new tests fail; the existing ones pass.
- [ ] **Step 3: Implement** D1 (roster) and D6.
- [ ] **Step 4: GREEN.** The Step 2 command (`t4-green.log`), the full Vitest run appended (expect **74 files, 1,017 tests**), `npx tsc --noEmit`, `npm run lint`.
- [ ] **Required mutations:**
  - Drop `+ hiddenCount` from `overflow` → "counts hidden roster members in the overflow …" fails.
  - Badge count `team.roster.filter(isUserRef).length` → "counts a hidden member in the team size" fails.
  - Render `RosterRow`'s remove `Button` inside `HiddenRosterRow` (pass `isEditor` through) → "shows a hidden team member … without … a remove control" fails.
- [ ] **Step 5: Commit** (after the checkpoint): `fix(game): show a hidden team member as "Hidden player" and count them in team names and sizes`.

### Task 5: Playwright, a game page with hidden players (about 130 lines)

**Files:** create `tests/pages/game-detail-hidden-player.spec.ts`. Fixtures stay local to the spec (no change to `tests/fixtures/`).

**Interfaces:**
- Consumes: everything from Tasks 1–4; `test`, `expect`, `withMeGuardMap` (`tests/fixtures/test-fixtures.ts`), `mockGame`, `mockLoggedGame`, `mockParticipant` (`tests/fixtures/mock-data/games.ts`), `buildConnection` (`tests/fixtures/mock-data/connection.ts`).

- [ ] **Step 1: Write the spec (RED).**
  - Local fixtures: `alice` (`__typename: "User"`, `id: "user-alice"`, `displayName: "Alice Example"`, `username: "alice"`, `profilePicture: null`), `bob` (`user-bob`, "Bob Example"), `carol` (`user-carol`, "Carol Hidden"), `hidden = { __typename: "HiddenUser" }`. A `statsNode(id, user, extra)` helper builds `{ id, user, ...nulls, ...extra }`, where `nulls` sets to `null` every other field of the matching node selection in `src/app/[locale]/game/[id]/page.tsx` (the basketball node, then the tennis node).
  - `test("team game: a hidden member shows as Hidden player and their stat row is left out")`:
    - Game: `mockGame({ id: "game-hidden-team", gameStatus: "COMPLETE", participants: buildConnection([mockParticipant({ id: "team-home", name: "Home", roster: [alice, hidden] }), mockParticipant({ id: "team-away", name: "Away", roster: [bob] })]) })` (basketball by default).
    - `msw.use(withMeGuardMap({ game: { data: { game } }, basketballStats: { data: { basketballStats: { edges: [alice, bob, carol, hidden].map((u, i) => ({ node: statsNode(i + 1, u, { points: 10 + i }) })) } } } }))`; `authenticatedPage.goto("/en/game/game-hidden-team")`.
    - Expect: `getByText("Hidden player").first()` visible; `getByRole("link", { name: "Hidden player" })` has count 0; `getByText("2 members")` visible; `locator("main table").first()` contains "Alice Example"; `locator("main")` does not contain "Carol Hidden".
  - `test("singles game: a hidden side keeps its remove control and the stats show only User sides")`:
    - Game: `mockLoggedGame({ id: "game-hidden-singles", participants: buildConnection([mockParticipant({ __typename: "IndividualParticipant", id: "participant-alice", participant: alice, metadata: null }), mockParticipant({ __typename: "IndividualParticipant", id: "participant-hidden", participant: hidden, metadata: null })]) })`.
    - `withMeGuardMap({ game: { data: { game } }, tennisStats: { data: { tennisStats: { edges: [alice, carol].map((u, i) => ({ node: statsNode(i + 1, u, { aces: 3 }) })) } } } })`; `goto("/en/game/game-hidden-singles")`.
    - Expect: `getByText("Hidden player").first()` visible (it also appears in the score block and hero); `getByRole("button", { name: "Remove member Hidden player" })` visible; `getByRole("link", { name: "Hidden player" })` count 0; `locator("main table").first()` contains "Alice Example"; `locator("main")` does not contain "Carol Hidden".
  - RED: the code of Tasks 2–4 is already committed, so the spec passes as written. Prove it can fail: with the Edit tool, make `team-card.tsx` render every roster entry through `RosterRow` (`user={member as UserRef}`) and make `groupByTeam`'s fallback group return `stats: allStats`; run the spec under the lock (`t5-pw-red.log`; expected: the team test fails on the error page, the singles test fails on "Carol Hidden"); undo both edits with the Edit tool.
- [ ] **Step 2: GREEN.** The spec under the lock (`t5-pw-green.log`), plus `tests/pages/game-detail.spec.ts tests/pages/game-detail-logged.spec.ts` as guards; `npx tsc --noEmit`; `npm run lint`.
- [ ] **Step 3: Commit** (after the checkpoint): `test(game): game pages with a hidden team member and a hidden singles side`.

### Task 6: C1a ready gate (about 0 lines)

- [ ] **Step 1:** `npx tsc --noEmit` and `npm run lint` (`gate-c1a-static.log`). Both clean.
- [ ] **Step 2:** Full Vitest: `npm test -- run 2>&1 | tee …/gate-c1a-vitest.log`. Expect 74 files and 1,017 tests (plus any `main` gained since `a935945`); record the totals.
- [ ] **Step 3:** `npm run build 2>&1 | tee …/gate-c1a-build.log`. It must pass.
- [ ] **Step 4:** The bare three-browser run, once: `flock <lock> npx playwright test --reporter=list 2>&1 | tee …/gate-c1a-playwright.log` (port 3000 check first). Record passed / failed / flaky per browser. A Firefox- or WebKit-only failure goes back to the task that owns the spec, then one more bare run.
- [ ] **Step 5: Scope checks** against `base=$(cat …/base-c1a.txt)`:
  - `git diff --name-only $base` equals the C1a file map (plus nothing under `.claudedoc/` or `.superpowers/`).
  - No added comments: `git diff $base -- '*.ts' '*.tsx' '*.mts' | grep -nE '^\+\s*(//|/\*|\*\s)|^\+.*\{/\*'` prints nothing.
  - No barrel files: `git diff --name-only --diff-filter=A $base | grep -E '(^|/)index\.tsx?$'` prints nothing.
  - No visible string outside `messages/en.json`: read every added JSX text node in `git diff $base -- 'src/**/*.tsx'`; there are none.
  - `git diff $base -- messages/en.json` adds only `game.participants.hiddenPlayer`.
  - **Selections (replaces D13's exit grep, DC6):**
    - `grep -rnE "(roster|invitee): (userRefFragment|notificationUserRefFragment|\{ id)|[^a-zA-Z]user: (userRefFragment|\{ id: true)" src/lib/graphql-fragments.ts src/hooks "src/app/[locale]/game"` (on `a935945` it prints 30 lines: exactly the D2 positions except `loadGameMembers`' multi-line `user: {`) now prints exactly two lines, both C1b's: `src/app/[locale]/game/actions.ts` `gameMemberSelection.user` and `src/lib/graphql-fragments.ts` `invitee: notificationUserRefFragment`. Also `grep -n "^\s*user: {$" "src/app/[locale]/game/actions.ts"` prints the `loadGameMembers` line (C1b's).
    - `grep -c "gameUserFragment"`: `src/lib/graphql-fragments.ts` 3, `src/hooks/use-game-subscription.ts` 3, `src/app/[locale]/game/[id]/page.tsx` 11.
    - `grep -rc '__typename: true, __on: \[{ __typeName: "User", id: true, displayName: true }\]' "src/app/[locale]/game"` totals 14 (four in `participant-actions.ts`, ten across the six save files).
    - `grep -c "userRefFragment"` is 0 in `page.tsx` and `use-game-subscription.ts`.
    - **Widened stats leaves (M1):** `grep -c "StatsNode<GameUser>" "src/app/[locale]/game/[id]/page.tsx" src/components/game/live/game-detail-client.tsx` prints `10` for each file.
    - `grep -rn "HiddenUser {" src` matches only the interface in `src/lib/types/game.ts`; `grep -rn "on HiddenUser\|__typeName: \"HiddenUser\"" src` prints nothing.
  - The backend gate's file is there: `grep -l schema-contract "__tests__/[locale]/game/participant-actions.test.ts"` prints the path.
- [ ] **Step 6: PR description outline (C1a).**
  - **Title:** `fix(game): accept hidden players on game pages before the backend sends them`.
  - **Goal:** the four "After C1a" bullets at the top. State that **this PR must merge before the backend's first blocked-user PR** (the one that turns team rosters and singles sides into a union with a hidden entry): that backend PR's client check runs this repository's contract tests against its schema, and the old direct roster selections fail it.
  - **Verification:** Vitest totals; `tsc`, lint and build clean; the three-browser Playwright totals per browser.
  - **Behaviour changes visible today:** the one change visible against today's backend: singles stats rows are dropped for former players and for anyone no longer a side of the game, including the viewer's own rows after they leave; the header count follows; team grouping is unchanged. The extra `__typename` in responses changes nothing rendered. Every "Hidden player" path is dead code until the backend change.
  - **Note for QA (by the design's rule, not a bug):** a team whose members are all hidden and that has no stats rows shows a different count in its stats header (`group.stats.length || group.users.length`, so 0) than on its team card (`team.roster.length`, counting hidden members). It cannot happen against today's backend.
  - **Design departures, one line each:** DC1 (split in two), DC4 (generic stats node types), DC8 (page-file stats queries validated per root plus a source scan), DC9 (team-card tests in `game-participants.test.tsx`), DC11 (the subscription's fourth roster). Reducer reading: existing hidden rows are kept, incoming ones skipped.
  - **Owner questions that touch the client, with the defaults built here:** Q1 (a "Hidden player" in the person's place; if the answer is "nothing", rosters drop the person and only the singles case is needed); Q2 (an organizer may remove a hidden member; this PR keeps the singles remove control, the team control comes with the handle in the next client PR); Q3 (the hidden entry looks the same whoever blocked whom); Q6 (accept that a blocked person is no longer readable through a roster; if not, the backend shows everyone in full and this PR's hidden branches stay unused).
  - **Not in this PR:** the "Not in C1a or C1b" list, and C1b (editors and invitations, before the backend's second blocked-user PR).
  - No `.claudedoc` links; the last line is `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.

## C1b

### Task 7: Hidden editors (about 220 lines)

**Files:** D1 (members), D2 (member rows), D7. Modify `src/app/[locale]/game/actions.ts`, `src/lib/types/game.ts`, `src/components/game/manage-editors-dialog.tsx`, `"__tests__/[locale]/game/actions.test.ts"`. Create `__tests__/components/game/manage-editors-dialog.test.tsx`.

**Interfaces:**
- Consumes: `HiddenUser`, `game.participants.hiddenPlayer` (C1a, on `main`).
- Produces: `GameMember.user: GameMemberUser | HiddenUser`.

- [ ] **Step 0: Preconditions.**
  - `git branch --show-current` is `feat/blocked-user-c1b-hidden-editors`; `git status --short` prints nothing (the untracked plan copy under `.claudedoc/` excepted); `grep -n "hiddenPlayer" messages/en.json` and `grep -n "export function isUserRef" src/lib/types/game.ts` both find C1a's code. Otherwise stop and report: the controller has not cut C1b from a `main` with C1a.
  - `mkdir -p …/.superpowers/sdd/c1` and the `.gitignore` as in Task 1 if missing; `git merge-base HEAD main > /home/kevinlee/workspace/playground/playground-web-client-c1/.superpowers/sdd/c1/base-c1b.txt`.
- [ ] **Step 1: Write the failing tests.**
  - `"__tests__/[locale]/game/actions.test.ts"` (add `import { jsonToGraphQLQuery } from "json-to-graphql-query";`). The expected text is `const memberUser = "user { __typename ... on User { id firstName lastName displayName username } }"`.
    - In `describe("loadGameMembers")`: `it("selects the member's user through ... on User and validates")`: `mockAuthQuery.mockResolvedValueOnce({ data: { game: { members: { edges: [] } } } })`; `await loadGameMembers(1)`; `jsonToGraphQLQuery({ query: mockAuthQuery.mock.calls[0][0] })` contains `memberUser`; `validateOperation("query", mockAuthQuery.mock.calls[0][0])` is `[]`. Catches: the load selecting the user directly (DC7).
    - In `describe("addGameEditor")`: `it("selects the member's user through ... on User and validates")`: `mockAuthMutate.mockResolvedValueOnce({ data: null, errors: [{ message: "stop" }] })`; `await addGameEditor(1, 2)`; same two assertions on `mockAuthMutate.mock.calls[0][0]` with `mutation`.
    - In `describe("transferGameOwnership")`: the same test with `transferGameOwnership(1, 2)`.
  - `__tests__/components/game/manage-editors-dialog.test.tsx` (create). Render inside `NextIntlClientProvider` with `locale="en"` and the real `messages/en.json` (precedent `add-link-dialog.test.tsx`). Mocks: `@/app/[locale]/game/actions` (`loadGameMembers`, `addGameEditor`, `removeGameEditor`, `transferGameOwnership` as `vi.fn`), `@/components/search/actions` (`searchUsers: vi.fn()`), `@/components/ui/toast` (`toast: { add: vi.fn() }`). `loadGameMembers` resolves `{ members: [owner, editor, hiddenEditor] }` with edges `owner = { cursor: "c1", node: { id: "m1", role: "OWNER", user: { __typename: "User", id: 1, firstName: "Olive", lastName: "Owner", displayName: "Olive", username: "olive" } } }`, `editor` (`m2`, `EDITOR`, id 10, "Bob Jones", `bob`), `hiddenEditor` (`m3`, `EDITOR`, `user: { __typename: "HiddenUser" }`). Render `<ManageEditorsDialog gameId={1} open onOpenChange={vi.fn()} />`.
    - `it("shows a hidden editor as Hidden player, without a username")`: `await screen.findByText("Hidden player")`; `screen.queryByText(/@undefined/)` is null; `screen.getByText("@bob")` present. Catches: an empty name and "@undefined" (F11).
    - `it("offers no transfer or remove control on a hidden editor")`: after `findByText("Hidden player")`, `getAllByRole("button", { name: "Transfer Ownership" })` and `getAllByRole("button", { name: "Remove Editor" })` each have length 1. Catches: transfer offered to a hidden editor (D13: never), or a remove control before C2b.
    - `it("transfers ownership to a visible editor by account id")`: click "Transfer Ownership"; `await screen.findByText("Are you sure you want to transfer ownership to Bob Jones? You will become an editor.")`; then click `screen.getByRole("button", { name: "Transfer Ownership" })`, which is now the confirm action (once the AlertDialog is open, Base UI hides the outer dialog from the accessibility tree, so exactly one button has that name; probed); `await waitFor(() => expect(transferGameOwnership).toHaveBeenCalledWith(1, 10))`. Guard: the narrowing in D7 keeps the handler working.
- [ ] **Step 2: RED.** `npm test -- run "__tests__/[locale]/game/actions.test.ts" __tests__/components/game/manage-editors-dialog.test.tsx 2>&1 | tee …/t7-red.log`. Expected: the three selection tests and the first two dialog tests fail; the transfer test passes (guard).
- [ ] **Step 3: Implement** D1 (members), D2 (member rows), D7.
- [ ] **Step 4: GREEN.** The Step 2 command (`t7-green.log`), the full Vitest run appended (expect 75 files and 1,023 tests on a `main` equal to C1a; more if `main` gained tests), `npx tsc --noEmit`, `npm run lint`.
- [ ] **Required mutations:**
  - Restore `user: { id: true, firstName: true, lastName: true, displayName: true, username: true }` in `gameMemberSelection` → the `addGameEditor`, `transferGameOwnership` and `loadGameMembers` selection tests fail.
  - Render the buttons on `!isOwner` alone → "offers no transfer or remove control on a hidden editor" fails.
  - Render the username line without the `User` check (`@{(user as GameMemberUser).username}`) → "shows a hidden editor as Hidden player, without a username" fails.
- [ ] **Step 5: Commit** (after the checkpoint): `fix(game): show a hidden editor as "Hidden player" with no transfer or remove control`.

### Task 8: Hidden invitees and inviters (about 210 lines)

**Files:** D1 (invitations), D2 (invitee row), D8. Modify `src/lib/graphql-fragments.ts`, `src/lib/types/game-invitation.ts`, `src/components/game/invite-users-dialog.tsx`, `src/components/game/invitation-action-card.tsx`, `__tests__/lib/graphql-fragments.test.ts`. Create `__tests__/components/game/invite-users-dialog.test.tsx`, `__tests__/components/game/invitation-action-card.test.tsx`.

**Interfaces:**
- Consumes: `HiddenUser`, `game.participants.hiddenPlayer` (C1a).
- Produces: the widened invitation types.

- [ ] **Step 1: Write the failing tests.**
  - `__tests__/lib/graphql-fragments.test.ts` (import `gameInvitationFragment`), new `describe("gameInvitationFragment")`:
    - `it("selects the invitee through ... on User and keeps the inviter's fields")`: `toEqual({ id: true, inviter: { id: true, username: true, displayName: true }, invitee: { __typename: true, __on: [{ __typeName: "User", id: true, username: true, displayName: true }] }, status: true, acceptedDate: true, createdDate: true })`. Catches: the invitee selected directly.
    - `it("validates under game.invitations")`: `validateOperation("query", { game: { __args: { id: "1" }, invitations: { __args: { first: 1 }, edges: { cursor: true, node: gameInvitationFragment }, pageInfo: { hasNextPage: true, endCursor: true } } } })` is `[]`. Guard (the shape `loadGameInvitations` sends, `invitation-actions.ts:208-221`).
  - New `describe("viewerInvitationFragment")`, `it("keeps the inviter to id and displayName and validates under game")`: `toEqual({ id: true, status: true, inviter: { id: true, displayName: true } })` and `validateOperation("query", { game: { __args: { id: "1" }, viewerInvitation: viewerInvitationFragment } })` is `[]`. Guard (D13: selection unchanged; the inviter becomes nullable in B1b).
  - `__tests__/components/game/invite-users-dialog.test.tsx` (create). `NextIntlClientProvider` with real messages. Mocks: `@/app/[locale]/game/invitation-actions` (`loadGameInvitations`, `sendGameInvitations`, `cancelGameInvitation`), `@/components/search/actions` (`searchUsers`), `@/components/ui/toast`. `loadGameInvitations` resolves `{ edges: [{ cursor: "c1", node: bobInvite }, { cursor: "c2", node: hiddenInvite }], pageInfo: { hasNextPage: false, endCursor: null } }` with `bobInvite = { id: "i1", inviter: null, invitee: { __typename: "User", id: 10, displayName: "Bob Jones", username: "bob" }, status: "PENDING", acceptedDate: null, createdDate: "2026-12-01T00:00:00Z" }` and `hiddenInvite` (`i2`, `invitee: { __typename: "HiddenUser" }`, PENDING). Render `<InviteUsersDialog gameId={1} open onOpenChange={vi.fn()} />`.
    - `it("shows a hidden invitee as Hidden player, without a username, and keeps its Cancel control")`: `await screen.findByText("Hidden player")`; `screen.queryByText(/@undefined/)` is null; `screen.getAllByRole("button", { name: "Cancel" })` has length 2; clicking the second calls `cancelGameInvitation` with `"i2"` as its first argument (`await waitFor`). Catches: "@undefined" and an empty name (F11); the Cancel control lost.
    - `it("shows a visible invitee's name and username")`: `await screen.findByText("Bob Jones")`; `screen.getByText("@bob")`. Guard.
  - `__tests__/components/game/invitation-action-card.test.tsx` (create). `NextIntlClientProvider` with real messages. Mocks: `@/app/[locale]/game/invitation-actions` (`acceptGameInvitation`, `declineGameInvitation`), `@/components/ui/toast`.
    - `it("shows a pending invitation without Invited by when the inviter is hidden")`: `invitation = { id: "i1", status: GameInvitationStatus.PENDING, inviter: null }`, `isParticipant={false}`, `isTeamBased={false}` → "You've been invited!" present; `screen.queryByText(/Invited by/)` is null; the "Accept" button present. Catches: the card throwing on a null inviter (F11).
    - `it("names the inviter when there is one")`: `inviter: { id: 1, displayName: "Olive" }` → "Invited by Olive". Guard.
- [ ] **Step 2: RED.** `npm test -- run __tests__/lib/graphql-fragments.test.ts __tests__/components/game/invite-users-dialog.test.tsx __tests__/components/game/invitation-action-card.test.tsx 2>&1 | tee …/t8-red.log`. Expected: the invitee shape test, the hidden-invitee test and the hidden-inviter test fail; the four guards pass.
- [ ] **Step 3: Implement** D1 (invitations), D2 (invitee row), D8.
- [ ] **Step 4: GREEN.** The Step 2 command (`t8-green.log`), the full Vitest run appended (expect 77 files and 1,030 tests on a `main` equal to C1a), `npx tsc --noEmit`, `npm run lint`.
- [ ] **Required mutations:**
  - Restore `invitee: notificationUserRefFragment` → "selects the invitee through ... on User …" fails.
  - Render the "Invited by" line whenever the card renders (`invitation.inviter?.displayName ?? ""`) → "shows a pending invitation without Invited by …" fails.
  - Render the invitee username line without the `User` check (cast) → "shows a hidden invitee as Hidden player …" fails.
- [ ] **Step 5: Commit** (after the checkpoint): `fix(game): show a hidden invitee as "Hidden player" and leave out a hidden inviter`.

### Task 9: C1b ready gate (about 0 lines)

- [ ] **Steps 1–4:** as Task 6 Steps 1–4, with logs `gate-c1b-*.log` and the Vitest totals of Task 8 Step 4.
- [ ] **Step 5: Scope checks** against `base=$(cat …/base-c1b.txt)`:
  - `git diff --name-only $base` equals the C1b file map (plus nothing under `.claudedoc/` or `.superpowers/`).
  - No added comments, no barrel files, no visible string outside `messages/en.json`: the three checks of Task 6 Step 5. `git diff $base -- messages/en.json` is empty.
  - **Selections:** the grep of Task 6 Step 5 (`(roster|invitee): …|user: …`) prints nothing; `grep -n "^\s*user: {$" "src/app/[locale]/game/actions.ts"` prints nothing; `grep -c '__typeName: "User", id: true, firstName: true' "src/app/[locale]/game/actions.ts"` is 1; `grep -c "node: gameMemberSelection" "src/app/[locale]/game/actions.ts"` is 1.
  - `grep -rn "on HiddenUser\|__typeName: \"HiddenUser\"" src` prints nothing.
- [ ] **Step 6: PR description outline (C1b).**
  - **Title:** `fix(game): accept hidden editors and invitees before the backend sends them`.
  - **Goal:** the three "After C1b" bullets. State that **this PR must merge before the backend's second blocked-user PR** (the one that changes stat rows, game editors and invitations), and that it is not needed for the first.
  - **Verification:** as C1a.
  - **Behaviour changes visible today:** none from this PR; every hidden branch is dead code until that backend change, and `loadGameMembers` now sends the shared member selection (the same fields). The one change visible against today's backend across C1 came with C1a: singles stats rows are dropped for former players and for anyone no longer a side of the game, including the viewer's own rows after they leave; the header count follows; team grouping is unchanged.
  - **Design departures, one line each:** DC2 (member user type), DC3 (invitation types), DC5 (no "Invited by" line instead of a new "You're invited" key), DC7 (one member selection), DC10 (inline `__typename` narrowing in the two dialogs).
  - **Owner questions:** as C1a (Q1, Q2 with "the editor remove control comes with the handle in a later client PR; a hidden editor never gets a transfer control", Q3, Q6).
  - No `.claudedoc` links; the last line is `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.

---

## Could not be determined from the code

1. **Backend B1a-1's and B1b's exact SDL.** Every new selection was validated against today's committed schema and against a scratch schema patched by hand to the design's D3 shape (both B1a and B1b fields changed at once). B1a-1's client gate is the real check for C1a; C2b's sync is the real check for C1b.
2. **Three-browser behaviour of the new spec.** Not run while planning. The spec asserts text and roles only, never avatar boxes, so the WebKit broken-image trap does not apply.
3. **Whether hidden entries reach the client last in a roster** (design D4). Nothing in C1a depends on the order; the hidden rows are keyed by index, which C2a replaces with the handle.
4. **The owner's answers to §4.** Built on the defaults; the PR outlines say what each other answer changes on the client.
5. **Base UI `Dialog` and `AlertDialog` in jsdom for the C1b tests** (Tasks 7, 8; no AlertDialog test exists in the repository). Probed in the scratch copy: an open `Dialog` renders its content and buttons; clicking a button that opens an `AlertDialog` shows its description, the outer dialog's buttons leave the accessibility tree, and clicking the `AlertDialogAction` fires its `onClick`. `add-link-dialog.test.tsx` already drives a `Dialog`. **If it does not hold in the C1b worktree** (a later Base UI or jsdom upgrade): the implementer adds file-level mocks of `@/components/ui/dialog` and `@/components/ui/alert-dialog` in the two dialog tests, each export a pass-through component (`Dialog`/`AlertDialog` render `children` only when `open`; `…Content`, `…Header`, `…Title`, `…Description`, `…Footer` render `children`; `AlertDialogAction`/`AlertDialogCancel` render `<button onClick>`), keeps every assertion as written, and reports the mock in the task's GREEN log. They do not drop the transfer guard.

## Self-review notes

- **Design coverage (D13, C1):**
  - Selections: every row of the D13 table → D2, Tasks 1, 7, 8; "none" rows (`participant`, `addIndividualParticipant`, `recordedBy`, `selfRemovedUsers`, `GuestParticipant.addedBy`, `GameResult`) → unchanged, with guards for the selected ones (Tasks 1, 8). The fragment → D2. The page file → Task 1 (selections), Task 3 (types).
  - Types → D1 (with DC2–DC4), Tasks 2, 3, 4, 7, 8; game-event and reducer types → Task 3.
  - Rendering: placeholder avatar and "Hidden player" → D3, D9; remove-control ruling → singles kept (Task 2), teams and editors without (Tasks 4, 7).
  - Components: `team-card` → Task 4; `individual-participant-list` → Task 2; `participant-utils` → Tasks 2, 4; `game-stats` and the stats filter → Task 3; `game-participants` and `game-detail-client` guards → Task 4; `manage-editors-dialog` → Task 7; the reducer → Task 3; `invitation-action-card` and the invitation list → Task 8.
  - Tests: contract tests for every D13 position (Tasks 1, 7, 8); the unit tests D13 lists (team-card via `game-participants.test.tsx`, DC9); Playwright (Task 5).
  - D14: C1a before B1a-1, C1b before B1b; both cut from `main` after W2a-1 (`a935945`).
  - §7 item 4: re-checked by probe (F2).
- **Probes run while planning** (scratchpad only, nothing in either repository changed): a `node` script with graphql-js against the committed schema and a patched one (F2); a throwaway Vitest config with the repository's `@` alias that called all 20 save actions, the five participant actions, `loadGameMembers`, `addGameEditor`, `transferGameOwnership` and `loadGameInvitations` against mocked request helpers and validated what each sends (all valid today); a scratch copy (`git archive HEAD`) with the drafted D1–D8 code, where `tsc`, `eslint` and Vitest ran (F6); a render of `HiddenUserAvatar` and of today's `UserAvatar` on a hidden entry (F5, F16); a baseline full Vitest run on `a935945` (F12).
- **Could not be turned into a task:** nothing in D13's C1 part. The remove controls for hidden team members and editors are C2a and C2b by design.
- **Placeholder scan:** every step names its files, tests, assertions, commands and the decision it implements.
- **Name consistency:** `HiddenUser`, `GameUser`, `isUserRef`, `gameUserFragment`, `HiddenUserAvatar`, `HiddenRosterRow`, `gameMemberSelection`, `GameMemberUser`, `InvitationUserRef`, `game.participants.hiddenPlayer`, `stats-save-selections.test.ts`, `game-detail-hidden-player.spec.ts` are spelled the same in the Decisions, the tasks and the gates.
- **Estimates:** Task 1 ≈ 260, Task 2 ≈ 120, Task 3 ≈ 320, Task 4 ≈ 170, Task 5 ≈ 130, Task 6 0 (C1a ≈ 1,000); Task 7 ≈ 220, Task 8 ≈ 210, Task 9 0 (C1b ≈ 430). Total ≈ 1,430. The review changes add only a few test lines (M4, M6) and no production lines; no estimate moved.

## Changes after review

From `plan-C1-review.md` (no Blocker, no Major, eight Minor) and the coordinator's instructions.

| Item | Change | Where |
|---|---|---|
| M1 | Task 3 no longer claims a clean `tsc` proves the widening. Added `grep -c "StatsNode<GameUser>"` on `page.tsx` and `game-detail-client.tsx`, `10` each (checked: 10 and 10 on the drafted scratch copy, 0 and 0 on `a935945`), plus a required mutation that only the grep catches. | Task 3 Steps 3–4 and mutations; Task 6 Step 5 |
| M2 | The hidden-roster stats test builds the game `as unknown as GameDetail`; the roster type widens in Task 4, not Task 3. | Task 3 Step 1 |
| M3 | **Catches lines corrected, not strengthened.** The test catches the list throwing or offering Leave on a hidden side; an id comparison matching the hidden side is covered by `tsc`. Strengthening would need `currentUserId: undefined`, a state the app cannot reach (the list renders only with a non-null `currentUserId`, typed `number`). Same correction on Task 4's "You" check. | Task 2 Step 1; Task 4 Step 1 |
| M4 | Accepted: the page scan also asserts `source` does not match `/user: \{/` (one line; `page.tsx` has no `user: {` today). | Task 1 Step 1 |
| M5 | Task 1's RED step now says what is seen: the file loads; the three `gameUserFragment` tests fail on assertions; the ten-root `it.each` passes at RED (guard). | Task 1 Step 2 |
| M6 | The new `describe("selections")` goes last in `participant-actions.test.ts`, resets the mock in `beforeEach` (as the new stats-save test does) and again in `afterEach`. | Task 1 Step 1 |
| M7 | The controller names the lock path in every dispatch; the path in the plan is only the planning session's, a default when none is named. Task 6 uses `flock <lock>`. | Global Constraints; Task 6 Step 4 |
| M8 | QA note: a team whose members are all hidden, with no stats rows, shows 0 in the stats header and N on its team card, by the design's rule. | Task 6 Step 6 (C1a PR outline) |
| Visible change | Both PR outlines state the one change visible against today's backend in the reviewer's words (singles rows dropped for former players and anyone no longer a side, including the viewer's own rows after they leave; header count follows; team grouping unchanged). | Task 6 Step 6; Task 9 Step 6 |
| Dialogs in jsdom | Added to "Could not be determined", with a probe result (Base UI `Dialog` then `AlertDialog` work in jsdom; the outer dialog leaves the accessibility tree while the confirm is open) and the C1b implementer's fallback (pass-through mocks of the two UI modules, assertions unchanged, reported in the GREEN log). Task 7's transfer test now finds the confirm by its description, then the single remaining "Transfer Ownership" button. | Could not be determined item 5; Task 7 Step 1 |
| Worktree | C1a branch `feat/blocked-user-c1a-hidden-players` in `/home/kevinlee/workspace/playground/playground-web-client-c1`, cut from `a935945`, ledger `.superpowers/sdd/c1/` there, the plan copied to `.claudedoc/blocked-user-on-shared-games/plan-C1.md` in that worktree (never staged; Step 0 checks it). The C1b branch is renamed `feat/blocked-user-c1b-hidden-editors` to match. Citations of where facts were read still name `playground-web-client-w2a`. | Global Constraints; Task 1 Step 0; Task 7 Step 0 |
