# Adversarial review: plan-B1 (lists privacy and blocking)

Reviewed: `.claudedoc/0109-log-played-game/plan-B1.md` (all 716 lines) against design D-L10, §9 B1, §10 B1 row, §12 R9/R11/R12 and product questions 1 and 6, adversarial review M6/M7/N5/m9/m11, the requirements (D19, T7, T9, open questions 4 and 9), the backend worktree at `20482f73`, and the client (`playground-web-client-w1a` and the `main` checkout of `playground-web-client`).

Query performance and index use were left to the other reviewer.

**Verdict: ready with changes.** The rule, the guard and its position, clause 10's exception and the feed's block clause are correct. No route into the `games` SQL bypasses the guard. No oracle on third-party blocks exists. Two test gaps need fixing before implementation: a mutation check that cannot fail as specified, and the feed's PRIVATE check, which nothing pins. The other findings are minor corrections to the plan's facts and wording.

---

## Major

### MAJ-1. The pagination test cannot catch the mutation it is built for, so Task 4 Step 4 will contradict the plan

**Claim attacked.** Task 4: `pagination_walksEveryGameOnce_inOrder` "catches: an unparenthesized OR letting the keyset bind to one disjunct". Step 4 applies that mutation by hand and expects this test to fail. K4 relies on the same test.

**Evidence.**
- `KeysetQueryBuilder.java:301-303` appends the keyset with a bare ` AND ` whenever the SQL contains `WHERE`.
- D6 puts the **team** `EXISTS` first and the **individual** `EXISTS` second (plan lines 134-144).
- The test data is "F plays in 5 tennis games". Singles are INDIVIDUAL (design F27; `TennisFormat.java:6-7`).

**Scenario.** Drop the parentheses and the WHERE clause parses as `EXISTS(team) OR (EXISTS(individual) AND (PRIVATE check) AND NOT EXISTS(block) AND <keyset>)`. Every game in the test matches only the second disjunct, which still carries the keyset, so pages walk correctly and the test passes. In production, team games (every non-singles sport) escape the keyset, the PRIVATE check and the block clause:
- every page repeats the newest team games;
- PRIVATE team games of followed users leak into the feed;
- blocked owners' team games come back.

The Step 4 mutation run will report "did not fail". The implementer then has to guess whether the plan or the code is wrong.

**Smallest fix.** Build the pagination data from team games, or a mix where the two games with the same `start_date` are basketball (`basketballGameWith(owner, F)`). State in Step 4 that the mutation must make the test fail on a team game.

### MAJ-2. Nothing tests the feed's PRIVATE check, and B1 rewrites the query around it

**Claim attacked.** D6 says "the PRIVATE check, byte-for-byte `FollowingActivityFeedServiceImpl.java:57-75`". Risk K-list and Task 4's tests treat it as unchanged and need no test.

**Evidence.**
- The feed runs no Cerbos plan. The game read is `gameRepository.findAllById` (`FollowingActivityFeedServiceImpl.java:149`), so this SQL clause is the **only** gate between a followed user's PRIVATE game and a viewer who has no role on it.
- `FeedIntegrationTest` has two tests (`showsFollowedUserGames`, `excludesNonFollowedUserGames`) and `FollowIntegrationTest:716-768` has two. None creates a PRIVATE game.
- None of the twelve tests in Task 4 creates one either.

**Scenario.** The implementer rebuilds `FEED_QUERY` from D6. Any of these passes every listed test while F's PRIVATE games (for example a group game, which is PRIVATE) appear in every follower's feed:
- the `AND ( … )` around the PRIVATE check is lost;
- a disjunct is dropped while copying;
- the MAJ-1 mutation is applied with singles-only data.

**Smallest fix.** Add to `@Nested HistoryAndBlocks` `privateTeamGameOfAFollowedUser_absent_untilTheViewerIsInvited`:
- F is on a team in a PRIVATE basketball game and V is not involved, so the game is absent;
- O invites V (PENDING), and the game is present.

Use a team game so the same test also catches MAJ-1's precedence mutation on the PRIVATE conjunct.

---

## Minor

### MIN-1. Finding R12 and correction DC6 are wrong: `viewerFollowingUsers` is selected outside the feed

**Claim attacked.**
- R12: "`viewerFollowingUsers` is selected only by the feed".
- DC6: "The client selects it only in the feed … No change".
- W1b: "No feed change is required. Cards may list fewer …".

**Evidence.** The client selects it on Discover and on every infinite list:
- `W:src/app/[locale]/games/page.tsx:182`;
- `src/app/[locale]/game/actions.ts:541` (`loadMoreGames`, used by `discover-feed.tsx:116` and `game-infinite-list.tsx:40`);
- it is rendered by `game-card.tsx:163-165`.

The same holds on `playground-web-client-w1a`.

**Scenario.** After Task 5, Discover and My Games cards drop followed people whose history is off, and newly show followed singles players (the DC4 fix). Nothing breaks. The PR's "Behaviour changes" and W1b describe it as a feed-only change.

**Fix.**
- Correct R12 and DC6.
- In "Behaviour changes", say "on every game card (feed, Discover, My Games)".
- In W1b, note that no card change is required anywhere.

### MIN-2. The scope check that forbids new comments conflicts with "keep existing comments true"

**Claim attacked.** Global constraint "add no comments … Keep existing comments true", together with the Task 7 Step 3 check `git diff … | grep -nE "^\+\s*(//|/\*|\*)"`, which must return no hits.

**Evidence.**
- `GameServiceImpl.java:282` says "The viewerUserId is needed by organizedByMe, invitedToMe, and myGames filters." After D2 the id is set for every principal and clause 10 needs it, so the comment is stale.
- The interface Javadoc `FollowingActivityFeedService.java:14-19` ("which of the current user's followed users are participants") becomes untrue after Task 5, which keeps only followed users with history on.

Editing either comment produces a `+ //` or `+ *` line, so the grep fails.

**Fix.** Tell Task 3 to delete line 282 (a removed line passes the grep). Then do one of the following:
- let Task 5 change the one Javadoc sentence and exempt that file from the grep;
- tell Task 5 to delete the sentence.

### MIN-3. Q6 is built wider than the question the owner was asked

**Claim attacked.** The product assumption "Q6 = yes. Games you play in stay in your own lists (My Games, your profile, Discover)" and D1's last bullet.

**Evidence.**
- The question as asked: design §12 Q6 says "(My Games, your profile)", and requirements open question 9 and T9 say "your own game lists".
- D1 applies the exception to every `games` call by the viewer. That includes Discover and **other people's profile lists**: V viewing W's list sees a game owned by someone V blocked, because V plays in it.

**Scenario.** V blocks O to stop seeing O. O's game still appears when V browses Discover, or browses W's profile where W and V both played in O's game. This is harmless (V is on the game). It is still not what the owner answered.

**Fix.** Change the assumption and the PR line to: "everywhere you browse games (My Games, your profile, Discover, other people's lists)". Alternatively, get the owner's explicit yes before merge. No code change.

### MIN-4. Weak specs that let a wrong implementation pass

- **The "own games appear" test.** `viewersOwnGames_appear_evenWithTheViewersHistoryOff` does not say whether a followed user also plays in V's game. If one does, dropping `CAST(:userId AS bigint)` from the participant set still passes. **Fix:** state "V plays alone (no followed account on the game) and V's history is off".
- **Pending follow requests.** Nothing pins that a pending request does not count as following. D3 is correct: it reads `follow` only, and blocking or declining deletes requests (`FollowServiceImpl.java:305-306`). Still, an implementation that reuses follow-request state would pass. **Fix:** add a case to `private_trueForFollower_falseForNonFollowerAndAnonymous` where V has a pending request to a PRIVATE X, and expect false.
- **`gameHistoryVisible` and blocks.** The W1b contract says the field is "independent of blocks", but no test checks it across a block. An implementation that returns false across a block, copying `user(input)`'s null (`UserController.java:70-72`), passes everything. **Fix:** one integration case. X is PUBLIC with history on, X blocks V, and V reads X's `gameHistoryVisible` through a roster (`game(id) { participants … roster { gameHistoryVisible } }`) and expects true. Or drop "independent of blocks" from the W1b contract.

### MIN-5. Test labels in Task 1 contradict its RED step

**Claim attacked.** Task 1 labels `self_alwaysTrue_evenPrivateWithHistoryOff` and `publicHistoryOn_trueForViewerAndAnonymous` as `// guard`, and a guard is a test that passes before the change. Step 2 says "the 'visible'/'true' cases fail against the stub".

**Evidence.** The field does not exist until Step 2, and the stub returns `Set.of()`, so both tests fail at RED. In Task 2 the opposite happens: `noPreferencesRow_listsBoth_toViewerAndAnonymous` passes today, because there is no guard, but it is not labelled `// guard`.

**Fix.**
- Remove the guard labels in Task 1.
- Label `noPreferencesRow_listsBoth…` as a guard whose mutation target exists only after Step 3.

The TDD ledger will then match the logs.

### MIN-6. The plan's description of the client is out of date; the merge gate looks already met

**Claim attacked.**
- R12: "Profile page fetches the list **without auth**" (`W:` at `61a882d`).
- The merge gate: "stays draft until W1a is on `main`".

**Evidence.** The `playground-web-client` checkout is on `main` (`.git/HEAD`), fast-forwarded past `61a882d` to `4be2aeb` (`.git/logs/HEAD:75`). Its `src/app/[locale]/user/[username]/page.tsx:130-132` already uses `authQuery` when signed in. `loadMoreGames` also uses `authQuery` when signed in (`game/actions.ts:569`).

I checked no other client path that needs a token:
- the home page sends no `userId` (`page.tsx:206`);
- `games/page.tsx` never sends `userId`;
- `generateMetadata` reads only `user.displayName`.

On the backend, no integration test sends `games(input: { userId })`.

**Fix.**
- Refresh R12.
- Turn the gate into a recorded check: `git log` on client `main` shows the W1a commit.

*Unverified:* that `4be2aeb` is the W1a merge. I verified the file content, not the commit.

### MIN-7. Small factual error in finding R5

R5 says the block set exists "only for authenticated HTTP requests". `AuthenticationGraphQlInterceptor.java:71-76, 92-97` puts a `BlockedUserContext` into the context for **every WebSocket operation**, anonymous ones included (the anonymous one is built for id `-1` and loads nothing). It is harmless to B1. Correct the sentence, because B2a-1's `personScoped` will read this table.

---

## Attack results that found no defect (verified)

1. **Other routes to a hidden game list.**
   - `GameServiceImpl.getGames(QueryGameRequest, …)` has exactly one caller, `GameController.java:151`.
   - `GameQueryBuilder.build` is called only at `GameServiceImpl.java:302`.
   - Every other `getGames(Set<Long> ids, …)` caller reloads ids it already chose: invitations, participants, subscriptions, league notifications, notifications and stats.
   - `GameRepository` has no user-scoped finder (`GameRepository.java:46-116`).
   - The SDL has no other user-to-games field, game count, leaderboard by person, or nested `userId` in a game filter. `Season.games` and `Group.games` are context-scoped; standings are per team.
   - `GameFilterInput.userId` (`game.graphqls:444-447`) is the only entry. The guard covers it with every flag combination, including `userId` with `myGames`, `userId` equal to the viewer, and `userId: -1`.
   - Out of B1 by design: stats-by-user (R9, listed); `game(id)` walking (D-L13); and Discover plus rosters, see the pre-existing section.
2. **The rule.** D3 matches `isProfileVisibleTo` (`UserPreferencesService.java:80-91`) plus the history setting. Every case of the truth table comes out right:
   - self;
   - HTTP anonymous (null principal; `@AuthenticationPrincipal` and the context are both null);
   - WebSocket anonymous (context principal id `-1`, handled by step 1's exclusion and step 5);
   - follower, non-follower and pending request;
   - history off;
   - no preferences row;
   - an unknown id (no row, so the query runs and finds nothing; same answer as an empty list);
   - deactivated or deleted users: no such state exists, since `PlaygroundUser` has no status column;
   - admin or service principals: no global admin exists, and the system principal (`-2`, `SecurityConstants.java:13`) never reaches GraphQL.

   The guard as the first statement, with the raw principal, runs before the only substitution (`GameServiceImpl.java:290-292`) and before the Cerbos plan.
3. **Oracles.**
   - Clause 10, the D1 exception and the feed's block clause all read only the **viewer's** bidirectional set (`BlockedUserContextImpl.java:45-67`), so no viewer can observe a block between two other people.
   - A party to a block can already tell it exists, and in which direction: `user(input)` returns null (`UserController.java:70-72`) while `blockedUsers` lists only one's own blocks (`schema.graphqls:125-134`). D1 and D6 add nothing new.
   - `gameHistoryVisible` reads no block data.
   - Ownership transfer (`GameMemberServiceImpl.java:104-135`, no consent and no block check) moves only what *the viewer* sees of games the attacker manages. It gives no read on anyone else's block list. The B0-style hole does not recur, but see PRE-1 for the griefing use.
4. **The clause 10 exception.**
   - A participant blocked by the owner can already, through `game(id)`, read the game (the participant derived role has no visibility or block term, `game.yaml:37-48`, `derived_roles_game.yaml:18-22`), leave while the game is not FINALIZED, add media and livestream (`game_media.yaml:28-41`, no block term), and enter stats under the game's mode.
   - B1 only lists the game. No action or data path is new.
   - Invitations and editor management stay manager-only (`game.yaml:74-91`).
   - Editors and invitees who do not play get no exception, which Review Focus 5 pins.
5. **Feed versus lists.**
   - The contradiction is the ruling: design D-L10 (b) "whether or not the viewer is on it", T9 amended, ruling 8.
   - Both sides are pinned: `…staysInEveryList` (Task 3) and `viewerPlaysInABlockedOwnersGame_gameAbsentFromTheFeed` (Task 4).
   - The viewer's own games stay in their own feed whatever their setting. That is consistent with Q1's "through them".
   - DC4 is **true**. In `VIEWER_FOLLOWING_USERS_QUERY` (`FollowingActivityFeedServiceImpl.java:103-119`), `team_instance` always matches `tim` and the joins form the cross product `tim × ip`, so `COALESCE(ti.game_id, ip.game_id)` is always the team game for a user with any membership. Their singles games never match. Task 5's first test fails today as the plan says.
6. **Integration setups.** Every setup happens before the block, so B0's refusal of an organizer's add across a block does not bite.
   - V can self-join PUBLIC games.
   - O as owner may add V before the block.
   - `addGameEditor` needs only the owner (`GameMemberServiceImpl.java:49-73`).
   - The named recipes exist: `blockUser` (`DirectAddAdmissionIntegrationTest.java:466-474`), follow-then-go-private (`UserPreferencesIntegrationTest.java:153-179`), `JdbcTemplate` (`CoreCancelGameIntegrationTest.java:54`) and `stubBlockedUser` (`AbstractGraphQlTest.java:82`).
   - The existing builder test `blockedUsers_addsNotExistsSubquery` asserts today's text with `…IN (:blockedUserIds))`. D1's text does not contain that string, so the test is a valid guard for the null-viewer branch.

   Other wrong implementations are caught:
   - a guard in the controller (by the service unit tests);
   - a guard that fires only on `userId` alone (by `combinedWithSportType`);
   - a guard that checks history but not profile privacy (by `private_…emptyToNonFollower…`);
   - an exception correlated to any game the viewer plays in (by the N-versus-T test);
   - a one-directional block set (by the paired "owner blocks viewer" tests);
   - `COALESCE` dropped (by the no-row tests).
7. **Scope.**
   - D2 is required, not creep: D1 needs the viewer id when no flag is set.
   - The DC4 fix is incidental to the rewrite that Q1 forces anyway, and it is pinned by a test that fails today.
   - Every item in the design's B1 row is delivered by some task: the guard, `gameHistoryVisible`, the feed rewrite with history and owner blocks, the clause 10 exception, the `FeedController` context, the null-safe read and the EXPLAIN.

---

## Pre-existing problems B1 does not make worse

- **PRE-1. Ownership transfer can evade the feed's new owner-block clause** (design R12). B blocked by V creates a PUBLIC game, a person V follows self-joins, then B calls `transferGameOwnership` to any account (no consent, no block check, `GameMemberServiceImpl.java:104-135`). B stays an editor, and the game appears in V's feed. The reverse also works: an owner hands a game to someone V blocked, and it leaves V's feed although V plays in it. Before B1 the feed had no block filter, so nothing regresses. Logged games will be covered by B2a-1's `result_recorded_by_id` clause, which a transfer cannot change. *Suggest* one line in "Not in this pull request": "the owner-block exclusion follows the current owner; ownership can be transferred without consent (R12)".
- **PRE-2. Discover plus rosters rebuild a hidden history for PUBLIC planned games.** `games(input: { sportType: … })` needs no person filter (`GameFilterInputGraphQLDto.java:8-21` enforces no "at least one filter"), and every node exposes `participants`. Design D-L13 accepts this for planned games, and D-L4 removes logged games from Discover in B2a-1. *Suggest* listing it next to "Game pages and rosters" in "Not in this pull request", so the PR does not read as hiding a person's games everywhere.
- **PRE-3. A participant blocked by the owner can still post media and livestreams into the owner's game** (`game_media.yaml:28-41`). The owner cannot see these posts (blocked creator, `:15-20`), so cannot moderate them. T9 accepts it ("Media hidden by blocking stays hidden").
- **PRE-4. `user(input)` errors for a user without a preferences row** (`UserController.java:74`). The client's `generateMetadata` (`user/[username]/page.tsx:30-38`) makes that call signed out. The plan already lists this (DC5).
- **PRE-5. Across a block, `games(userId: X)` still lists X's games that X does not own.** The plan already lists this (D4, Not in this PR).

## Not verified

- Whether `@AuthenticationPrincipal` resolves to null for an anonymous WebSocket operation. I inferred it from `AuthenticationGraphQlInterceptor.java:74-77`, where no `SecurityContext` is set on that branch. If it resolved to the anonymous principal instead, D2 would set `viewerUserId = -1`, which no clause can match, so the effect is harmless either way.
- That client `main` at `4be2aeb` contains the W1a commit. I verified the file content only (MIN-6).
