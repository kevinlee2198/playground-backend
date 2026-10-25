# 0104 — Adversarial review of the open-question recommendations

Reviewed 2026-10-23 against `main` of playground-backend, playground-infra and playground-web-client.
Grounding read: backend `CLAUDE.md` (V1 rule at :99), `design.md` §2 C1/C2/C9/C12, I5, I6, I8, I9, I11, N1, N2, N8, N9, §4 and §5; `plan-backend-B1-B3.md` open issues 1 and 8; `plan-backend-B4-B6.md` O18; `plan-backend-B7-B8.md` open issues 7–10; skills `cerbos-patterns`, `postgres-patterns`, `springboot-security`.

Abbreviations: `P:` = `cerbos/policies/`, `G:` = `src/main/resources/graphql/`, `J:` = `src/main/java/com/wilton/playground/`, `INFRA:` = `/home/kevinlee/workspace/playground/playground-infra/`, `WEB:` = `/home/kevinlee/workspace/playground/playground-web-client/`.

## Verdict table

| # | Recommendation | Verdict | Cited evidence correct? |
|---|---|---|---|
| A | 6 permanent exemptions + 8 temporary | **AGREE WITH CHANGE**: all 14 are permanent, for three different reasons | Partly. The "deniable today" grouping of the 8 is wrong |
| B | Bad/rotated iCal token is treated as anonymous | **AGREE**, with two doc fixes | Yes |
| C | rotateIcalToken 5/hour; move RateLimitError/Exception to `common` | **AGREE WITH CHANGE** | Yes, but it misses the core duplicate `RateLimitedError` |
| D | `playground.api-base-url` with local/dev/prod values | **AGREE WITH CHANGE** | Values are correct. The cited docs are stale; `lib/config.ts` is the authoritative source |
| Q1 | Defer leagues on profiles | **AGREE** | n/a |
| Q2 | PUBLIC league member list members/admins only | **AGREE WITH CHANGE**: the privacy rationale is mostly hollow, and a real leak sits next to it | The "rosters already public" note understates the problem |
| Q3 | Admins may enter per-player stats; add derived roles to stat YAMLs in B5 | **AGREE WITH CHANGE**: YAML alone is a silent no-op | No. Java changes are required |
| Q4 | Manager post-confirm edits: audit row only | **AGREE WITH CHANGE**: not free, so schedule it | n/a |
| Q5 | Dispute notes in notifications, ≤1000 chars | **AGREE WITH CHANGE**: suppress the note across blocks | n/a |
| Q6 | Hide email invites; sending is a "near-term" follow-up | **AGREE WITH CHANGE**: hiding is right, "near-term" is overstated | Partly. The plumbing exists, but there are no templates or callers and SES is in sandbox |
| Q7 | Accept one-time iCal break pre-launch | **AGREE**, but decide HMAC key rotation separately | n/a |
| Q8 | Keep editing V1 in place | **DECIDED BY PO** (2026-10-23): prod not deployed; V1 stays editable | n/a |

---

## A. AuthorizationError exemptions: AGREE WITH CHANGE

**What holds.** The six self-service mutations really have no role that can deny them:
- `createGroup`: `P:group.yaml:31-35`, `roles: [user]`.
- `createOrganization`: `P:organization.yaml:27-31`.
- `leaveLeague`: `P:league_membership.yaml:37-47`, identity rule `userId == principal.id`. The last-admin case is a state error.
- `leaveGroup` and `leaveOrganization`: same shape as `leaveLeague`.
- `redeemInviteLink`: `J:league/shared/service/impl/InviteLinkServiceImpl.java:159-162`. `redeem` is granted to any authenticated user.

**What is wrong.** None of the other eight can ever return a typed `AuthorizationError` either, so a "temporary allowlist removed by the C4+ UI PR" would force those PRs to add **unreachable union members**. That is the same dead-member situation the B1–B3 plan already flags for `RevokeInviteLinkResult` (open issue 4).

- **5 RSVP mutations + `createGameFromSeriesOccurrence`: read ≡ act.**
  - `P:game_series.yaml:19-25` grants `read`/`list` to `[group_member, group_admin]`. `:41-46` (`materialize`) and `:56-63` (`rsvp`, `withdraw_rsvp`, `standing_rsvp`) grant exactly the same derived roles.
  - `J:league/casual/service/impl/SeriesAccess.java:38-45` (`lockAsMember`) therefore collapses every denial to `GameSeriesNotFoundException`. This is correct under C2 Rule 0: anyone denied the action is also denied read.
  - Call sites: `OccurrenceRsvpServiceImpl.java:207,359`, `StandingRsvpServiceImpl.java:111,140`, `GameFromSeriesServiceImpl.java:107`.
  - Adding `InsufficientGroupRoleError` would be dead code unless the policy is changed to let non-members read series, and groups are deliberately member-only (`P:group.yaml:16-26`).
- **`reportGameIssue`: self-service on a readable game.**
  - `J:league/shared/service/impl/GameIssueReportServiceImpl.java:36-48` does a read check (`getGameStrict`), then a rate limit, then publishes. No action check exists.
  - `G:league/game-issue.graphqls:28-38` documents "a game the viewer can read". It belongs with the six.
- **`createScheduledGames`: already typed, per row.**
  - The batch union `G:league/schedule.graphqls:168-170` carries only `BatchCapExceededError`, because authorization is per row. Each row's `CreateScheduledGameResult` already includes `InsufficientLeagueRoleError` (`:158-166`).
  - A batch-level role error is meaningless, because rows can target different leagues.

**Alternative.** Use one permanent allowlist in `SchemaConventionsTest`, keyed by mutation name, with a mandatory reason enum:
- `SELF_SERVICE`: the 6 plus `reportGameIssue`.
- `READ_EQUALS_ACT`: the 5 RSVP mutations plus `createGameFromSeriesOccurrence`.
- `PER_ROW_TYPED`: `createScheduledGames`.

For `PER_ROW_TYPED`, a better long-term rule is to teach the test to accept an `AuthorizationError` member on a list-typed union field of the response. Optionally, add a Cerbos `P:game_series_test.yaml` case asserting that a non-member is denied both `read` and `rsvp`. That way, if someone later relaxes series read (e.g. a PUBLIC group), the `READ_EQUALS_ACT` exemption fails loudly instead of silently becoming a Rule-0 gap.

## B. Bad/rotated token → anonymous: AGREE

**Verified:**
- Current behaviour: `J:league/ical/service/impl/IcalFeedServiceImpl.java:219-233`. An unknown token falls back to `SecurityUtil.getAnonymousUser()`.
- The PR-13 test pins it: `src/test/java/com/wilton/playground/integration/IcalFeedIntegrationTest.java:56-60` (a rotated token on PUBLIC still serves events).
- UNLISTED parity is pinned at `:63-81`: stranger, no-token, `not-a-token` and unknown-slug all produce byte-identical bodies and headers.

**Why each claim holds:**
- *No leak:* `leagueFeed`/`groupFeed` output depends on the principal only through the read check, so a PUBLIC feed is identical with or without a token. A scoped token presented on another owner's URL fails the MAC, falls back to anonymous, and gets the same answer any anonymous caller gets.
- *Public subscriptions survive rotation:* true. After B8, PUBLIC URLs are tokenless anyway (I8 SDL).

**Two doc fixes are required in B8:**
1. I8 backend-plan step 4 says an invalid MAC or rotated token "return[s] the same 200 empty calendar". Reword it to "is evaluated as anonymous; for every feed an anonymous viewer cannot read, this is the same empty calendar".
2. `G:user-ical.graphqls:18` says "Calendar subscriptions using the old one go empty". After B, that is false for PUBLIC league feeds. Change it to "Private feeds (groups, UNLISTED leagues) go empty; PUBLIC league feeds keep working."

## C. Rate limit and moving rate-limit types to `common`: AGREE WITH CHANGE

**Verified:**
- `user` may depend only on `common` (`J:user/package-info.java:1`).
- `common` is an OPEN module (`J:common/package-info.java:1`), so `user` can import anything there.
- League types: `J:league/exception/RateLimitException.java` and `J:league/shared/controller/dto/error/RateLimitError.java`. The SDL type is declared at `G:invite/invitation.graphqls:387`.
- 5/hour per user is reasonable. The action only invalidates the caller's own feeds, so the limit only guards against write spam.

**What the recommendation misses:**
1. **A second, identical rate-limit family already exists in core:**
   - `J:core/controller/dto/error/RateLimitedError.java`, `J:core/service/exception/RateLimitExceededException.java`, SDL `G:game-media.graphqls:428`.
   - The live client depends on the name `RateLimitedError`: `WEB:src/app/[locale]/game/media-actions.ts:42,98,149,190` and `WEB:src/components/game/add-link-dialog.tsx:124,151`.
   - Moving the league pair to `common` creates a "shared" type that is visibly not the only one. **Do not** rename or merge the core type in B3, because that breaks the live client. Record it as a known duplicate (a follow-up can migrate the client first).
2. **Move the SDL declaration too.** Move `type RateLimitError` from `G:invite/invitation.graphqls:387` to `G:errors.graphqls` (C12: shared error types live there). Add the row to the C12 placement table.
3. **Only the exception and DTO move, not the limiter.** `LeagueRateLimiter` (`J:league/shared/security/LeagueRateLimiter.java:67-133`) centralises league bucket kinds in an enum. Moving it would put league policy in `common`. Give `user` its own single-bucket Bucket4j limiter, `rotateIcalToken:{userId}`, 5 per hour.
4. Do the move as a separate commit at the start of B3, not inside the rotate change. It touches 5 league controllers plus `GameIssueReportService`.

## D. `playground.api-base-url`: AGREE WITH CHANGE

**Verified values:**
- Backend:
  - `application.yaml:53-55` holds the default `web-base-url: 'http://localhost:3000'`.
  - The dev and prod overrides are at `application-dev.yaml:25` and `application-prod.yaml:16`, as cited.
  - `IcalFeedServiceImpl.java:90` reads `${playground.web-base-url}` for event links.
- Infra: the authoritative source is code, not the cited docs.
  - `INFRA:lib/config.ts:22-24` (dev: `api.dev.sports-playground.fyi`) and `:33-35` (prod: `api.sports-playground.fyi`).
  - `INFRA:scripts/configs/nginx.conf:48-68` proxies **every** path on the API domain (`location /`) to `api:8080` over TLS. So `/ical/...` is reachable at `https://api[.dev].sports-playground.fyi/ical/...` with no port.

**Evidence corrections:**
- `INFRA:docs/plans/2026-03-08-single-ec2-dev-design.md:25` says dev uses certbot `--staging`. That is stale: `INFRA:scripts/dev-init.sh:85-91` (header still says "staging") runs certbot **without** `--staging`. This matters because calendar clients reject staging certs. Cite `config.ts` and `nginx.conf` instead.
- The B7–B8 plan open issue 9 ("No API hostname exists in the repo") is true only for the backend repo.

**Changes:**
1. **No default in `application.yaml`.** Put `http://localhost:8080` in `application-local.yaml` (the B8 plan already does this, `plan-backend-B7-B8.md:438`) and the https values in `application-dev.yaml` / `application-prod.yaml`.
   - Reason: B8's startup check allows `http` for localhost. If localhost were the base default, any profile that forgets the override (a future staging profile, or a prod yaml edit) would boot and silently emit `http://localhost:8080` feed URLs.
   - With no default, a missing value fails fast. (This deliberately deviates from the `web-base-url` pattern.)
2. The hostnames are not secrets. Once they are checked into the profile yamls, the plan's prod prerequisite "`PLAYGROUND_ICAL_PUBLIC_BASE_URL` must be set in prod before deploy" (`plan-backend-B7-B8.md:560`) is no longer needed. Delete it, and rename `playground.ical.public-base-url` throughout the B8 plan (`:438`, `:560`) and design I8 step 1.
3. Tests need the property: set it in `AbstractIntegrationTest`'s `@DynamicPropertySource` beside the HMAC key.

## Q1. Leagues on profiles: AGREE

There is no v1 UI (I9). Deferring is free and leaves the recorded contract intact.

## Q2. PUBLIC member list members/admins only: AGREE WITH CHANGE

The reversibility argument is sound: opening later is additive. But the privacy rationale in N8 is mostly hollow, and the recommendation missed a real leak right next to it.

- **The ACTIVE member set of a PUBLIC league is already public.**
  - `P:league_player.yaml:18-29` grants `read`/`list` to `anonymous` when `leagueVisibility == PUBLIC`.
  - `League.players` (`J:league/competition/controller/LeaguePlayerController.java:222-230`) has no viewer gate beyond reaching the League.
  - It returns every ACTIVE player with `user: User` (`:253-260`), and real-user players are auto-created on invitation or link accept (`G:league/league-player.graphqls:5-6`).
  - The restricted `members` connection therefore hides only `role`, `joinedAt`, and members who joined without becoming players.
- **The REMOVED list N8 calls "concrete harm" is already public via rosters.**
  - `P:league_team.yaml:19-30` makes teams publicly readable.
  - `LeagueTeam.roster` (`J:league/competition/controller/LeagueTeamController.java:222-230`, `rosterRepository.findByTeamId` with no `removedAt` filter) returns "Active + departed roster entries" (`G:league/league-team.graphqls:24`). Each entry carries `removedAt`.
  - Each entry's `player` resolves regardless of `PlayerStatus`, and `LeaguePlayer.status: REMOVED` is a public field (`G:league/league-player.graphqls:21`). League removal sets that status (`LeaguePlayerServiceImpl.java:282`).

**Alternative.** Keep `members` members/admins-only (cheap and reversible), but put the actual harm into scope in B2 next to N8:
- Return only active roster entries (`removedAt IS NULL`) from `LeagueTeam.roster` to non-admins.
- Do not resolve `REMOVED` players to non-admins (or null their `user`).

Otherwise, record explicitly that PUBLIC means a public player roster including departures, and drop the "concrete harm" sentence from N8. Ask the PO Q2 with this fact on the table: "the player list is already public; do you also want roles public?"

## Q3. Admin per-player stat entry: AGREE WITH CHANGE

The decision is sound and consistent with N1/N2: admins already correct team scores, and per-player stats do not feed standings. But "add `game_league_admin` and `game_group_admin` to `P:*_stats.yaml`" **does nothing on its own**. It fails closed, so there is no security bug, but the feature silently never works:

- Both derived roles need `request.resource.attr.game_group_id` / `game_league_id` (`P:derived_roles_game.yaml:57-65`; N2b mirrors it). The stat resource enricher `ResourceAttributeEnrichers.statisticContext` (`J:common/security/ResourceAttributeEnrichers.java:399-420`) sets neither attribute.
- They also need the **enriched** principal (`groupAdminIds` / `leagueAdminIds`). Stat writes and deletes check with the plain principal:
  - `J:statistic/service/impl/AbstractStatisticService.java:215-216` calls `canUserPerformActionStrict(permissionService, principal, ...)`, which converts via `SecurityUtil.convertPlaygroundUserToPermissionPrincipal` (`SecurityUtil.java:191-206`).
  - `:259-273` (`assertBatchPermitted`) does the same.
  - Only the read plan uses `gamePermissionPrincipals.build` (`:98`).

**Required changes (B5, after N2b):**
- Wrap `statisticEnricher` (`AbstractStatisticService.java:283-292`) with `withGameGroup(..., game.getGroupId())` and `withGameLeague(..., game.getLeagueId())`.
- Build `gamePermissionPrincipals.build(...)` once per save/delete batch and pass the `PermissionPrincipal` overloads.
- Make `GameCapabilityService.enterStats` build the identical resource, and cover it with the I2 parity test.
- Add integration cases per C11: a league admin and a group admin create/update a stat on a FINALIZED game; a plain member is denied.
- Update `design.md` N2 (`:1019` "Per-sport stat policies are unchanged"), §5 Q3, and `plan-backend-B4-B6.md` O18 (`:86`) and the client contract (`:934`).
- There is no query-plan adapter impact: stat `read` rules are `roles: [anonymous, user]` (`P:basketball_stats.yaml:9-13`), so the new derived roles never enter a stat read plan.

**Semantics to confirm with the PO:**
- Admins become owner/editor-equivalent: any player's stats, in any mode (SELF_REPORT included), and after FINALIZED (the owner/editor rule `:16-23` has no status term). This matches N1's "managers can still correct".
- `delete` stays `game_owner` only (`:54-59`). Editors cannot delete today either, so leaving admins out is consistent. State it explicitly.

## Q4. Manager post-confirm edits: audit row only: AGREE WITH CHANGE

The choice is fine, but it is not free and it is not scheduled.
- `game_result_audit.action` is CHECK-constrained to `('DISPUTE','VOID','UNFINALIZE')` (design I11 step 5). Add `SCORE_EDIT` in V1.
- Score edits happen in core. The only signal is `GameScoreUpdatedEvent(gameId, occurredAt, participantId, participationType)` (`J:core/service/dto/event/GameScoreUpdatedEvent.java:6-8`, published at `GameParticipantServiceImpl.java:385,439,509,561`). It carries no actor and no before/after values, and `actor_id` and `snapshot` are NOT NULL.
- Implementing this needs either an actor plus snapshot on that event, or a second synchronous core SPI. Mirror `GameFinalizationHook`, for the same "a listener can drift to after-commit" reason given in N1.
- Filter to FINALIZED league games that have a confirmed result row.
- Put it in the B4 follow-up list with an owner, or say "deferred" in §4. Do not leave it as an implied 0104 deliverable.
- Consequence to accept explicitly: captains get no signal when a confirmed W/L flips.

## Q5. Dispute note in notifications: AGREE WITH CHANGE

There is precedent: `GameIssueReportedNotification.note` (`G:league/notification.graphqls:237`). The 1000-char bound matches, the dispute bucket is 1 per 24h (`LeagueRateLimiter.java:100-107`), and React escaping covers rendering.

**Missed: blocks.** The league fanout does no block filtering (`J:league/listener/LeagueNotificationFanoutListener.java` has no block reference), and the notification game resolvers only gate `game`. So a captain whom the reporter has blocked can still deliver 1000 characters of free text to them.

**Change:** still deliver the dispute (the reporter must learn that the report was cleared), but resolve `note` to null when either party has blocked the other. Use `BlockedUserContext` in a `note` field resolver, which keeps the stored row intact for admins. Apply the same rule to `GameIssueReportedNotification.note` for consistency.

## Q6. Email invitations: AGREE WITH CHANGE

Hiding them in 0104 is right. Calling sending a "near-term follow-up" overstates readiness.

**Present:**
- `J:notification/service/impl/EmailServiceImpl.java` uses `JavaMailSender` with Thymeleaf. The after-commit listener is `EmailEventListener.java:23-35`.
- Infra wires SES SMTP into the API container: `INFRA:scripts/configs/docker-compose.yml:127-133` and `docker-compose.prod.yml:101-107`.
- SES domain identities exist for both environments: `INFRA:lib/ses-stack.ts:22-43`, `INFRA:lib/config.ts:26-27,37-38`.

**Absent:**
- `J:notification/service/dto/EmailTemplate.java:3-6` is an **empty enum**. The only template file is `templates/email/base-layout.html`.
- `EmailPublisher` has no callers outside its own interface and impl.
- **SES is in sandbox** (`INFRA:docs/superpowers/specs/2026-03-17-ses-smtp-design.md:5,231-237`): only verified recipients, 200 per day. Production access is a manual AWS support request, and nothing in IaC or docs shows it was done. Inviting people who are not yet users is the whole point of email invites, and sandbox mode blocks exactly that.
- No bounce or complaint handling exists (`ses-stack.ts` has no configuration set or SNS). AWS expects this for production access.
- `EmailEventListener` logs and drops failures. An invitation row would exist with no delivered email and no signal to the sender.

**Real prerequisites for a follow-up:**
- SES production access, which Keycloak's signup emails need before launch anyway.
- Bounce/complaint handling.
- An invitation template plus an `EmailTemplate` value.
- The N9 hashing, decline-by-token and `pendingInvitations` work already listed in §4.
- A delivery-failure story (at least: resend exists).

Call it "next after launch prep", not "near-term".

## Q7. One-time iCal break: AGREE

The impact is effectively zero: no client code builds or shows feed URLs today (no `icalToken`, `/ical/` or `webcal` matches under `WEB:src`), and prod is not deployed (PO). With B, PUBLIC subscriptions do not break at all.

**What the recommendation skipped.** The PO question (design §5 Q7) also covers breaking **again on every HMAC key rotation**, which recurs post-launch. The token format already carries a version (`v1.<userId>.<mac>`). Make the key a keyring indexed by that prefix: sign with the newest key, accept any configured key. Rotation then becomes "add v2, wait, drop v1" with no break. If that is out of scope, record key rotation as emergency-only (leak response) in the I8 text.

## Q8. V1 Flyway: DECIDED BY PO

Per the PO (2026-10-23), prod is not deployed anywhere and V1 may keep being edited in place. Not investigated further.

When prod first deploys, four things change:
- Freeze V1 and use V2+ from then on. Flyway validates checksums at startup, so an edited V1 against a migrated DB stops the app from booting.
- Update `CLAUDE.md:99`, `postgres-patterns:15,112`, `jpa-patterns:100` and `springboot-verification:61` together (design §5 Q8).
- Drop the "dev DB must be dropped and recreated" PR-description rule.
- Decide whether dev keeps resetting.

---

## Material items the recommendations missed

1. **Feed tokens are written to CloudWatch by nginx.** `INFRA:scripts/configs/nginx.conf:6-9` logs `"$request"`, which includes the query string with `?token=`. The nginx container uses the `awslogs` driver (`INFRA:scripts/configs/docker-compose.yml:19-25`, `docker-compose.prod.yml` likewise). The official nginx image symlinks `access.log` to stdout, so today's raw `icalToken` and B8's scoped tokens land in the `playground-nginx-<env>` log group.
   - The B8 plan dismisses log masking as "outside this repo" (open issue 10). Design I8 step 5 requires it, and `springboot-security` SKILL.md:114 says logs must be free of tokens.
   - **Fix in playground-infra before the calendar UI ships:** in the API server block, use a log format that logs `$uri` (not `$request`/`$args`), or `map` the args to redact `token=`.
2. **The REMOVED-player leak via public rosters** (Q2 above). It undercuts N8's stated rationale and is cheap to close in B2.
3. **The Q3 YAML change is a silent no-op without Java** (enricher plus enriched principal). As recommended, it would ship "done" with admins still denied.
4. **`RateLimitedError` (core) vs `RateLimitError` (league)** are two identical public error types. The `common` move should acknowledge this and not pretend to unify.
5. **SDL text drift after B:** `G:user-ical.graphqls:18`, and the I8 "invalid MAC → empty calendar" wording.
6. **The "temporary" allowlist in A would steer C4+ PRs into adding dead union members.** Make the exemption permanent with reasons.
7. **Stale infra evidence:** the dev cert doc says `--staging` but the script does not. If anyone re-adds `--staging`, every calendar client will refuse the dev feed. Worth a one-line note in the B8 manual test steps: verify the cert chain of `api.dev` before testing subscriptions.
