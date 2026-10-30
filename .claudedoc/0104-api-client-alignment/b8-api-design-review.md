# B8 calendar feeds: API-shape review (pre-implementation)

Reviewer role: backend `design` agent (`.claude/agents/design.md`). Read-only review of the GraphQL surface planned in `task-B8.3-brief.md`, `task-B8.4-brief.md` and `task-B8.5-brief.md`, checked against the ratified design (`.claudedoc/0104-api-client-alignment/design.md` §2 C1–C12, §3 I8, §3a gql-16, §4, §5), the current SDL on backend main (`4284db81` B7 merged, plus `645d5dc6`), and the skills `graphql-best-practice` (SKILL.md + `references/`) and `springboot-security`.

Path prefixes: `G:` = `src/main/resources/graphql/`, `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `GBP:` = `.claude/skills/graphql-best-practice/`, `SBS:` = `.claude/skills/springboot-security/SKILL.md`, `D:` = `.claudedoc/0104-api-client-alignment/design.md`.

## Verdict: APPROVE WITH CHANGES

| Class | Count |
| --- | --- |
| Blocking | 0 |
| Should-change | 5 |
| Optional | 7 |

The core shape is sound: a nullable, server-computed `CalendarFeed` value object on `League` and `Group`, gated through `readableLeagueIds` and the membership batch, with no typed error. Two changes matter most. **S1:** delete the raw-secret field `CurrentUser.icalToken` (and stop returning the secret from `rotateIcalToken`) instead of deprecating it, because no client selects it. **S5:** give anonymous viewers of a PUBLIC league the tokenless URL. S5 needs a product-owner decision. The rest are doc fixes.

---

## Q1. `CalendarFeed { url: String!, isPersonal: Boolean! }`

**Confirmed, no change:**
- `url: String!` matches how the repo types URLs: `GameMedia.url: String!` (`G:game-media.graphqls:77`) and `Resource.downloadUrl: String!` (`G:resource.graphqls:31`). There is no URL scalar. The skill limits scalars to the four in-repo `Coercing` classes and forbids `graphql-java-extended-scalars` (`GBP:SKILL.md:37-52`). A new scalar for one field is not justified.
- `isPersonal` follows the `is<State>` naming used for boolean facts: `isRead` (`G:user.graphqls:202`, `G:league/notification.graphqls:20`) and `isSkipped` (`G:group/game-series.graphqls:89`). The `viewer*` prefix is for facts about the viewer's relationship (C3, `D:73`). Bare verbs are only for `viewerCan` members. So `isPersonal` is correct.
- An explicit boolean is better than having clients sniff `?token=` from the URL. Keep it.
- `CalendarFeed` correctly does not implement `Node`. It is a computed value object with no identity, like the `*ViewerCan` objects. `GBP:SKILL.md:14` applies to entity types.
- Nothing else belongs on it:
  - `webcalUrl` is a scheme swap the client can do itself (I8 Client, `D:745-750`).
  - A separate `token` field would expose the credential outside the URL.
  - `expiresAt` does not apply: the token has no expiry, only rotation.
  - Do not add `calendarFeed` to `interface Owner` until a client control needs it polymorphically. This is the same rule as C3, "New fields are added only when a client control consumes them" (`D:79`).

**S3 (Should-change): the descriptions are incomplete or inaccurate.**
1. `CalendarFeed` has no type-level description. `GBP:references/schema-design.md:238` requires descriptions on types and fields.
2. "Absolute https URL" is false in local development. `playground.api-base-url` is `http://localhost:8080` in `application-local.yaml` (B8 Global Constraints, Base URL). A client that swaps only `https://` for `webcal://` will produce a broken link locally.
3. The URL embeds a versioned token (`v1.`, then `v2.` after a keyring rotation, PO Q7 at `D:1421`). Clients must treat the URL as opaque. The SDL should say so, and must not document the token format.

   `GBP:references/schema-design.md:239`: "No internal details in schema".

Recommended SDL (`G:league-common.graphqls`):
```graphql
"""
A calendar subscription (iCalendar, RFC 5545) for a League's or Group's games, computed
for the viewer on every request and never stored. When `isPersonal` is true the URL is a
bearer credential: anyone holding it reads the feed as the viewer until the viewer calls
`rotateIcalToken`.
"""
type CalendarFeed {
  """
  Absolute feed URL (`https://` in every deployed environment; `http://` only in local
  development). Opaque: do not parse it or build feed URLs client-side. For calendar apps,
  replace the scheme with `webcal://`. When `isPersonal`, never log it and never cache it
  across viewers.
  """
  url: String!
  """
  True when `url` carries a credential for the viewer (groups and UNLISTED leagues); show a
  "do not share" warning. False for PUBLIC leagues, whose URL is the same for everyone.
  """
  isPersonal: Boolean!
}
```

## Q2. `League.calendarFeed` / `Group.calendarFeed`: nullability, placement, caching

**Confirmed, no change:**
- Both fields are nullable. That is correct under C6's first bullet ("Response fields that may be gated are nullable", `D:95`) and `GBP:references/schema-design.md:194-196`.
- Do not make `Group.calendarFeed` non-null just because non-members "cannot reach a Group". The plan admits the null branch exists (`CalendarFeedControllerTest.groupFeed_noActiveMembership_isNull`). With `!`, any future path that reaches a Group without re-checking membership would null the whole parent object. C6's third bullet ("do not declare nullable for a state the service cannot produce") does not apply, because the service does produce null.
- The field belongs on the parent rather than in a viewer-scoped root such as `CurrentUser.calendarFeeds`:
  - the UI needs it on the league or group page;
  - it batches with `@BatchMapping` (`GBP:references/resolvers.md:61-82`, `:167`);
  - it follows C7's parent-scoped lookups (`D:101`).
- Caching:
  - The backend has no response cache, no persisted or automatic persisted queries, and no response logging. Checked `application*.yaml`; the logging in `J:configuration/graphql` records only principal ids and session ids.
  - DataLoaders are per request.
  - `LeagueGraphQLDto` and `GroupGraphQLDto` are plain classes without `equals`, so the `@BatchMapping` keys use identity equality. That makes C3's subscription rule safe even though `League` is reachable from `gameEvents` through `Game.league` (`J:league/competition/controller/dto/LeagueGraphQLDto.java:8`, `D:83-85`).
  - On the client, C3's client caching rule already lists `calendarFeed` (`D:88`). No new rule is needed.

**S4 (Should-change): neither field doc uses C6's "Null when …" form.** C6 requires the doc to state when the value is null (`D:95`). "Null otherwise" (Group) does not say when. Recommended text, which also covers the S5 outcome:
```graphql
extend type League {
  """
  Calendar subscription for this league's games. PUBLIC: the same tokenless URL for every
  viewer, members and anonymous viewers included (`isPersonal: false`). UNLISTED: a personal
  URL (`isPersonal: true`) for viewers who can read the league (members and admins of the
  owning Organization). Null when the viewer cannot read the league. Changes when
  `visibility` changes; re-fetch after updating it.
  """
  calendarFeed: CalendarFeed
}
extend type Group {
  """
  Personal calendar subscription (`isPersonal: true`) for this group's games and upcoming
  series occurrences. Null when the viewer has no active membership, anonymous viewers
  included.
  """
  calendarFeed: CalendarFeed
}
```
If the PO rejects S5, replace the PUBLIC sentence in the League doc with: "PUBLIC: the same tokenless URL for every signed-in viewer (`isPersonal: false`). Null when the viewer is anonymous or cannot read the league."

**S5 (Should-change, needs PO confirmation): anonymous viewers of a PUBLIC league get null.**
- I8 exists to stop the client hardcoding `/ical/league/{org}/{league}.ics` for PUBLIC leagues (I8 Problem, `D:697-700`). The plan's `publicLeague_anonymous_isNull` brings that hardcoding back for the logged-out public league page: either the page hides "Subscribe" or it builds the URL itself.
- The tokenless URL is not a secret:
  - `league.yaml:22-33` allows `read` to the `anonymous` role on PUBLIC leagues;
  - the feed endpoint serves PUBLIC feeds without a token (B8.4 `publicLeague_servedWithoutAToken`);
  - `G:league/league.graphqls:26-28` says PUBLIC schedules are "readable without authentication".
- The skill allows public queries "depending on the use case" and gives public listings as an example (`GBP:references/security.md:51`, `:88`).
- With this change, the value on a PUBLIC league becomes viewer-independent. Only UNLISTED feeds and groups stay viewer-specific.
- I found no stated rationale for the anonymous null in the design, `recommendations-review.md` or `plan-review-backend.md`. It looks inherited, not decided.

Recommended change:
1. Drop the "anonymous → all null, no calls" shortcut from the League batch. Instead, resolve a null principal to `SecurityUtil.getAnonymousUser()` and run the same `readableLeagueIds` path. Anonymous viewers can read only PUBLIC leagues, so the UNLISTED `issue(...)` branch is never reached for them.
2. Keep the Group shortcut as it is.
3. Replace the test `publicLeague_anonymous_isNull` with `publicLeague_anonymous_getsTheSameTokenlessUrl`.

This does cost one anonymous-principal build per batch, which is the accepted deferred perf item 15 in `plan-backend-B1-B3.md:815`. Alternatively, because C4 already gates every League-typed field, an anonymous viewer can only ever hold PUBLIC League DTOs, so `dto.visibility == PUBLIC` is enough without a Cerbos call. Pick one. I recommend the uniform `readableLeagueIds` path.

If the PO prefers "sign in to subscribe", keep the current behaviour, but use the fallback League doc text in S4 so the rule is visible in the schema.

**O1 (Optional): settle where the SDL goes.** The brief leaves the location open ("`league.graphqls` and `group.graphqls` … or a single `extend type` block each in `league-common.graphqls`"). Settle it, so a reviewer does not have to guess. The repo precedent for a feature that adds one field to both aggregates is to keep the type and both extensions together in one file: `G:invite/invitation.graphqls:672` (`extend type League`) and `:689` (`extend type Group`), next to the invite types.

Recommendation: `CalendarFeed` plus both `extend type` blocks in `G:league-common.graphqls`. This also satisfies C12 (`D:132`) and keeps one declaration per field.

**O2 (Optional): field naming.** I considered `viewerCalendarFeed`, for consistency with the viewer-dependent `viewerMembership` and `viewerIsAdmin`. Keep `calendarFeed`, for three reasons:
- the ratified C3 and C6 client text already names it (`D:88`, `D:98`);
- gated fields such as `chatRoom` and `owner` are unprefixed;
- with S5, the value on a PUBLIC league is not viewer-specific.

## Q3. Deprecating `CurrentUser.icalToken`; the `rotateIcalToken` doc

**S1 (Should-change): delete `CurrentUser.icalToken` instead of deprecating it, and stop returning the raw secret from `rotateIcalToken`.**
- No client selects either field. A grep of `playground-web-client/src` for `icalToken`, `rotateIcalToken`, `calendarFeed` and `/ical/` finds nothing, and `recommendations-review.md:202` reached the same finding.
- Deprecation is the wrong tool for a field no client selects:
  - the current skill says "No breaking-change anxiety … always aim for the most correct design" (`GBP:SKILL.md:16`);
  - the ratified gql-16 update is explicit: "Use `@deprecated` … only to bridge a field the deployed client still selects … Never deprecate a field the client does not select; delete it." (`D:1295`, applied amendment row `D:1248`).
- The plan also contradicts the design's own timing. I8 deprecates the field "once the client reads `calendarFeed`" (`D:721`), but the brief deprecates it in B8, before any client exists. The §4 removal trigger, "after the calendar UI reads `calendarFeed`" (`D:1406`), never fires as a bridge, because the field never had a consumer to bridge.
- After B8, the value is no longer a feed credential (B8.4: "Raw `icalToken` values in `?token=` stop working"). It is the per-user secret inside the MAC, which is an internal detail (`GBP:references/schema-design.md:239`; `GBP:references/security.md:131`).
- The repo already forbids raw tokens in GraphQL output: `SchemaConventionsTest.noInvitationTypeExposesAToken` (`T:configuration/graphql/SchemaConventionsTest.java:254-263`), and `InviteLink` returns only `tokenPreview` (`G:invite/invitation.graphqls:190-194`). Leaving `icalToken` would make it the one raw secret the schema still returns.
- The brief's planned doc, "kept only as the rotation handle", is misleading: `rotateIcalToken` takes no argument, so clients never need the value.

Recommended SDL (`G:user-ical.graphqls`). Remove the `extend type CurrentUser { icalToken }` block and the `UserIcalTokenController.icalToken` `@SchemaMapping` (`J:user/controller/UserIcalTokenController.java:32`), and change the response type:
```graphql
type RotateIcalTokenResponse {
    """When the new secret took effect. Personal `calendarFeed` URLs issued before this stop working."""
    rotatedAt: DateTime!
}
```
`upsert` already sets `created_at = NOW()` (`J:user/repository/UserIcalTokenRepository.java` upsert). The service can return that instant, or take it from an injected `Clock` and write it explicitly.

Replace Task 5's checks with:
- `currentUserHasNoIcalTokenField`;
- `rotateIcalTokenResponseExposesNoSecret`. This could extend `noInvitationTypeExposesAToken` into a general rule: no type exposes a raw token.

Migrate `T:user/controller/UserIcalTokenControllerGraphQlTest.java`. B8.4 already moves the `icalToken(...)` call sites in `IcalFeedIntegrationTest` and `LeaguePersonaJourneyIntegrationTest` to `calendarFeed { url }`. Drop the "Removal is deferred" sentence from the PR description, and drop `CurrentUser.icalToken` from the §4 deferred list.

*Fallback if the PO keeps the deprecation.* The reason `"Use League/Group.calendarFeed"` already has the gql-16 shape `Use <replacement>`. Fix the doc text, and name the removal PR in the §4 list as gql-16 requires (`D:1248`). Recommended doc:
```graphql
"""
Deprecated: feed URLs no longer accept it. It is only the per-user secret that personal
`calendarFeed` URLs are derived from; `rotateIcalToken` replaces it. Removed in <named PR>.
"""
icalToken: String! @deprecated(reason: "Use League/Group.calendarFeed")
```

**S2 (Should-change): give the full replacement text for `rotateIcalToken`.**
- The brief says to "replace that sentence". The current text (`G:user-ical.graphqls:17-20`) is one sentence with two clauses: "…go empty on their next refresh; re-subscribe with the new token."
- If only the first clause is replaced, "re-subscribe with the new token" survives, and that clause is false after B8.
- The planned test checks only for the absence of "go empty on their next refresh", so it would not catch this.

Specify the whole description:
```graphql
"""
Rotates your calendar-feed secret. Every personal `calendarFeed` URL issued to you (groups,
UNLISTED leagues) stops working: those subscriptions return an empty calendar on their next
refresh. Re-fetch `calendarFeed` for new URLs and re-subscribe. PUBLIC league feeds are
tokenless and keep working. Limited to 5 rotations per hour (`RateLimitedError`).
"""
rotateIcalToken: RotateIcalTokenResult!
```
- The text keeps the "PUBLIC league feeds keep working" substring, so the planned `rotateIcalToken_docMentionsPublicFeedsKeepWorking` test still applies. Add the assertion `doesNotContain("with the new token")`.
- The 5-per-hour limit matches `J:user/service/IcalTokenRateLimiter.java:23-24` and PO §5 (`D:1424`).
- Doc basis: `GBP:references/schema-design.md:238`; `recommendations-review.md:70`.

**O3 (Optional): rename `rotateIcalToken`.** If S1 lands, the schema no longer exposes anything called an "iCal token". A name such as `rotateCalendarFeedSecret` would match the concept clients actually see. No client consumes the mutation (`GBP:SKILL.md:16`). This is cosmetic; skip it if churn matters.

## Q4. Security of the API shape

**Confirmed, no change:**
- **No cross-viewer credential path.** The personal URL is computed from the *request* principal and is never stored. GraphQL can therefore return only the caller's own credential, and only to a caller already authenticated with a stronger credential (their JWT).
  - `personalUrl_differsPerViewer_andPerOwner` pins this.
  - C3's per-push re-resolution with the subscriber's principal (`D:83`) covers `Game.league.calendarFeed` inside `gameEvents`.
  - Identity-equal DTO keys prevent DataLoader reuse across pushes.
- **No typed error.** `calendarFeed` is a read field. C1 typed errors belong to mutation result unions (`D:55-60`). A denied or anonymous read returns null (C6) and is not logged, because C2 treats field-level read gating as advisory and not logged (`D:69`).
  - An unexpected failure (for example a codec bug) surfaces as a generic top-level error through the existing advice (`GBP:references/security.md:118-125`).
  - Ensure no exception message built in the codec or URL builder ever includes the key, token or MAC (`SBS:114`; C2 "Never log tokens, MACs").
- **Introspection** exposes descriptions, never values. The recommended docs in S3 deliberately say nothing about the token format.
- **No persisted queries and no response logging** on the backend (see Q2). The client logs nothing from response bodies: `W:src/lib/graphql-request.ts:76,84` warn only about access-token fetches.
- **userId in `v1.<userId>.<MAC>`.** Accept it. `User.id: ID!` is already public on every `User` (`G:user.graphqls:4-5`), and the 256-bit MAC carries the security. What a leaked URL adds is a link to an account: the path plus the userId reveals that user X is in UNLISTED league Y. But whoever holds the URL can already read that league's calendar, so the extra disclosure is small, and rotation revokes it. The S3 type doc ("bearer credential … reads the feed as the viewer") tells clients enough. An opaque lookup handle would need a stored, indexed column, which the I8 decision rejected ("No version column and no migration", `D:720`).
- **Credential in the query string.** This stays covered by the existing external gate: the nginx log-format fix ships before the calendar UI (B8 Global Constraints; `SBS:114`; `recommendations-review.md:220-222`). It does not affect the API shape.

**O4 (Optional): treat the `ANONYMOUS_USER_ID` principal like `null`.** Anonymous WebSocket subscribers to `gameEvents` carry a principal with id `-1`, not `null`. The plan's "anonymous → null" check covers only `principal == null`. The result is still safe:
- `readableLeagueIds` never returns an UNLISTED league for id `-1`;
- `findActiveForUserByGroups(-1)` returns an empty map.

Mirror the existing guard anyway, `principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())` (`J:league/competition/controller/LeagueController.java:383`), so `issue(-1, …)` is impossible by construction.

**O5 (Optional): no writes on the read path.** `getOrCreateIcalToken` runs `INSERT … ON CONFLICT DO NOTHING` on every call (`J:user/service/impl/UserIcalTokenServiceImpl.java:28-33`). `calendarFeed` would then issue a write on every UNLISTED league or group page view, and on every `gameEvents` push that selects `Game.league.calendarFeed`. Call B8.4's new `findIcalToken` first, and fall back to `getOrCreateIcalToken` only when it is empty. This keeps queries effectively read-only and is not visible in the API.

**O6 (Optional, pre-existing, not B8): introspection in prod.** `GBP:references/security.md:104-114` says to disable introspection in production. `application-prod.yaml` does not set `spring.graphql.schema.introspection.enabled: false`. Record it as a follow-up; B8 does not make it worse.

## Q5. Contradictions with graphql-best-practice or repo conventions

| Plan item | Conflicts with | Finding |
| --- | --- | --- |
| Deprecate unselected `CurrentUser.icalToken` | `GBP:SKILL.md:16`; gql-16 (`D:1248`, `D:1295`); I8 timing (`D:721`); `SchemaConventionsTest.java:254-263` precedent | S1 |
| `RotateIcalTokenResponse.icalToken` still returns the raw secret | `GBP:references/schema-design.md:239`; `GBP:references/security.md:131` | S1 |
| `CalendarFeed` without a type description; "https" claim | `GBP:references/schema-design.md:238` | S3 |
| "Null otherwise" / "Null for …" docs | C6 (`D:95`) | S4 |
| PUBLIC + anonymous → null | I8 Problem (`D:697-700`); `league.yaml:22-33`; `GBP:references/security.md:51,88` | S5 |
| Partial replacement of the `rotateIcalToken` sentence | `GBP:references/schema-design.md:238` (accuracy) | S2 |
| SDL location left as an "or" | C12 (`D:132`); precedent `G:invite/invitation.graphqls:672,689` | O1 |

No other conflicts. Checked:
- naming: `GBP:SKILL.md:72-78`; C8 `GraphQLDto` suffix on `CalendarFeedGraphQLDto`;
- the `Result` suffix (C8): `CalendarFeed` does not end in `Result`;
- nullability (`GBP:references/schema-design.md:194-198`);
- batching (`GBP:references/resolvers.md:61-82`): one `@BatchMapping` per type;
- C4: the field is not object-typed, so B2's allowlist does not list it, and it still runs through `readableLeagueIds`;
- C1: no new mutation, and `rotateIcalToken` keeps `@PreAuthorize`, enforced by `everyMutationMappingCarriesPreAuthorize`.

**O7 (Optional): document visibility changes.** `UpdateLeagueInput.visibility` (`G:league/league.graphqls:210`) can switch a league between PUBLIC and UNLISTED. Switching PUBLIC → UNLISTED silently empties every tokenless subscription. Signed-in readers can re-fetch `calendarFeed` for a personal URL. The S4 League text covers this ("Changes when `visibility` changes"). Optionally add one line to the `visibility` input doc: "Switching to UNLISTED empties existing PUBLIC calendar subscriptions; members must re-subscribe with their personal `calendarFeed` URL."

---

## Change list for the implementer

- **S1**:
  - `G:user-ical.graphqls`: remove `CurrentUser.icalToken`; change `RotateIcalTokenResponse` to `rotatedAt: DateTime!`.
  - Remove the `icalToken` `@SchemaMapping`.
  - Replace the Task 5 tests with field-absence checks.
  - Update the §4 deferred list and the PR description.
- **S2**: use the full `rotateIcalToken` description given above, and add `doesNotContain("with the new token")`.
- **S3**: use the `CalendarFeed` type and field docs given above.
- **S4**: use the C6-form docs for `League.calendarFeed` and `Group.calendarFeed`.
- **S5** (after PO confirmation):
  - remove the anonymous shortcut from the League batch;
  - change `publicLeague_anonymous_isNull` to `publicLeague_anonymous_getsTheSameTokenlessUrl`;
  - update design I8's League doc line (`D:711`).
- **Optional**: O1 (put the SDL in `league-common.graphqls`), O3 (rename the mutation), O4 (anonymous-id guard), O5 (read before create), O6 (prod introspection follow-up), O7 (doc on `visibility`).
