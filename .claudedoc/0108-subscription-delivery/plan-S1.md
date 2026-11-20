# 0108 Backend S1: A Subscriber Never Loses a Push When Two Events Reach It at Once — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **No schema, DB or Cerbos change. No dependency change.** The client needs nothing (no SDL change). If a task finds it needs any of these, it stops and reports BLOCKED.

**Goal:** When a user's live notification feed (or chat feed, or open game page) gets two updates at nearly the same moment, both arrive. Today one of them can vanish without any error, or the user's whole live connection can drop. This happens most often when someone reconnects after missing two or more notifications: the server sends the missed ones together, and in a stress test one was lost in 11 to 15 of every 20 reconnects. After this PR:
- Every live feed hands its updates to the connection one at a time, in the order they happened. Nothing is lost, and the connection is not dropped.
- Two notifications for the same person that are sent at the same instant by two different server threads are both delivered (Task 2, if the test shows it happens; see D3).
- Nothing else changes. A reconnecting user still gets the notifications they missed, as today (two product questions about that are below).

**Architecture:**
- **One flag, set once (Task 1).** A new `WebGraphQlInterceptor`, `OrderedSubscriptionEventsGraphQlInterceptor`, puts `SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED = true` into every request's `GraphQLContext`. graphql-java then emits each subscription's results inside its own lock, in source order, so Spring GraphQL's single-producer send queue gets one producer. Queries and mutations never read the flag.
- **Publishes for one recipient take turns (Task 2, conditional).** `Sinks.many()` sinks refuse a second thread's emit while one is in progress (`FAIL_NON_SERIALIZED`), and every publisher here ignores that result. If the unit test reproduces the drop, each of the three publishers wraps its `tryEmitNext` in `synchronized (sink)`. Every other emit outcome stays exactly as today.

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL 2.0.5 (webmvc WebSocket transport), graphql-java 25.0, Reactor 3.8.7, Spring Modulith, JUnit 5 + Mockito + AssertJ + Awaitility.

**Spec and sources:**
- The controller's rulings R1–R7 in `.superpowers/sdd/plan-S1/planner-brief.md`.
- Diagnosis: `../playground-backend/.superpowers/sdd/archive/a2b2/task-5-debug-report.md` (written at `62f78e4d`). Every `file:line` it cites that this plan relies on was re-read at `6a258024` and in the `-sources.jar` files on the runtime classpath (Verified facts).
- **Line numbers: backend `6a258024`.** Library lines: graphql-java 25.0, spring-graphql 2.0.5, spring-boot-graphql 4.1.1, spring-boot-graphql-test 4.1.1, reactor-core 3.8.7 (the only versions in the Gradle cache). If a range has moved, locate the code by name.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `GJ:` = graphql-java 25.0 sources, `SG:` = spring-graphql 2.0.5 sources, `SB:` = spring-boot-graphql(-test) 4.1.1 sources, `RC:` = reactor-core 3.8.7 sources.

## Global Constraints

- **Branch.** Worktree `/home/kevinlee/workspace/playground/playground-backend-subs`, branch `fix/0108-subscription-lost-push` from `main` @ `6a258024`. Logs go under `.superpowers/sdd/plan-S1/`.
- **Editing.** Backend source edits by Edit/Write only: no `sed -i`, heredocs, inline scripts or redirection into source. **Never `git stash`.**
- **No schema, migration or Cerbos change; no dependency change.** `git diff main -- src/main/resources build.gradle.kts cerbos` stays empty.
- **Logging and secrets.** Never log or print tokens, keys, URLs or header values. This PR adds **no** log statement and no `System.out`. Test failure messages name sessions by index and list received `__typename`s only.
- **TDD.** The failing test first; the report states the RED result. A test that passes before the change is a *guard*, and its run is recorded.
- **Tests.** No `Thread.sleep` beyond what the sibling subscription tests already use (this PR adds none). No retries, no `@RepeatedTest`, no raised timeouts. Capture every Gradle run with `2>&1 | tee .superpowers/sdd/plan-S1/<name>.log`.
- **A red full run is checked in its own command before any commit:** if `./gradlew test` fails, the failing classes are re-run alone to tell a flake (record it, see Later) from a regression (fix it) before committing.
- **Backend `CLAUDE.md`.** `@Autowired` on constructors with dependencies (the new interceptor has none); no wildcard imports or inline FQNs. Unit tests: `MockitoAnnotations.openMocks(this)`, `@Nested`, AssertJ. Integration tests extend `AbstractIntegrationTest`.
- **Skills.** Implementers load `websocket-best-practice`, `java-best-practice` and `springboot-test-driven-development`; the ready gate uses `springboot-verification`.
- **Git.** Stage explicit paths; never `.claudedoc/` or `.superpowers/`. Commits are logically grouped: one per implementation task. `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"` (use the attribution line the session gives, if it differs). PR body: no `.claudedoc` links, ends with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.
- **Checkpoints.** Each task is one checkpoint: implementer → simplifier → reviewer → fix rounds, before the next task starts.

## Decisions

**D1: Where the flag is set (R1): a new, dependency-free `WebGraphQlInterceptor`.**
- **Shape** (`J:configuration/graphql/OrderedSubscriptionEventsGraphQlInterceptor.java`, new, `@Component`):
  ```java
  /**
   * Makes graphql-java deliver each subscription's events one at a time, in the order the source published them.
   * Its default delivery calls the next subscriber from whichever thread finishes each event, without a lock, and
   * Spring GraphQL's WebSocket handler feeds those calls into a single-producer queue: two events finishing together
   * lose one silently or close the session ("Queue is full"). Queries and mutations never read this flag.
   */
  @Component
  public class OrderedSubscriptionEventsGraphQlInterceptor implements WebGraphQlInterceptor {
      @Override
      public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
          request.configureExecutionInput((_, builder) -> builder.graphQLContext(
                          ctx -> ctx.put(SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED, true))
                  .build());
          return chain.next(request);
      }
  }
  ```
  (The `Consumer<GraphQLContext.Builder>` overload, for consistency with `AuthenticationGraphQlInterceptor.java:93-97`.)
- **Why a new class, not `AuthenticationGraphQlInterceptor`.** That class's job is authentication; its WebSocket branch returns early (`:71-73`), so the line would have to sit above the branch, unrelated to anything around it, and its test is mock-heavy. A 20-line class names the concern, has no dependencies, and gets a one-assertion test. Interceptor order does not matter: both only add configurers, and `ExecutionInput.Builder.graphQLContext(...)` merges into one shared context (F4).
- **Why not a configuration hook.** There is none. Neither Spring GraphQL 2.0.5 nor Spring Boot 4.1.1 sets this key or offers a property for it (F9). A `GraphQlSourceBuilderCustomizer` can swap the `SubscriptionExecutionStrategy`, but the strategy reads the flag only from the context (`GJ:graphql/execution/SubscriptionExecutionStrategy.java:97-99`, `keepOrdered` is private). A graphql-java `Instrumentation` could set it too; the interceptor is preferred, not required: it has no dependencies, is per request, and takes a one-assertion test (plan review M-6).
- **It reaches WebSocket subscriptions** (the app's transport): the WebSocket handler is built on Boot's `WebGraphQlHandler` bean (`J:configuration/graphql/GraphQlWebSocketConfiguration.java:21-30`), which Boot builds from every `WebGraphQlInterceptor` bean (`SB:…/servlet/GraphQlWebMvcAutoConfiguration.java:111-113`); the request's configurers are applied in `toExecutionInput()` (`SG:…/support/DefaultExecutionGraphQlRequest.java:105-122`), called once per execution (`SG:…/execution/DefaultExecutionGraphQlService.java:86`). The existing interceptor's principal reaches subscription `@BatchMapping`s by this same path today. Task 1's integration test proves it end to end over a real WebSocket. The SSE transport (`GraphQlWebMvcAutoConfiguration.java:104-106, 124`) shares the handler and gets the flag too.
- **What it does to queries and mutations: nothing.** The key is read in one place, `SubscriptionExecutionStrategy.keepOrdered` (`:98`, the only reader in graphql-java 25.0). Queries and mutations use other strategies. The context gains one entry, visible only to code that asks for that key.
- **Cost, stated honestly.** With ordered delivery, a slow event holds back the events behind it **on that one subscription** until it finishes. Events still *execute* concurrently (graphql-java maps each source event as it arrives, `GJ:…/reactive/CompletionStageSubscriber.java:57-70`); only their hand-off waits for the head (`CompletionStageOrderedSubscriber.java:40-76`). How long: one event's execution, bounded by its slowest field. The bounds are: a lock wait by `lock_timeout` (10 s); getting a pooled connection by Hikari's `connection-timeout` (30 s default, not set in `application.yaml`); a Cerbos call by the SDK's default deadline (`CerbosConfiguration.java:21` sets none). Query execution itself has no `statement_timeout`. Other subscriptions and other users are unaffected. An event whose execution fails ends the subscription in both modes (`CompletionStageSubscriber.java:116-131`), unchanged. Finished results wait in graphql-java's in-flight queue, bounded by the downstream demand (the WebSocket handler's `publishOn` prefetch, 256).
- **Cost if wrong:** one class; remove it to go back.

**D2: Ordered delivery cannot deadlock or stall a subscription forever (checked, R1).**
- In ordered mode graphql-java calls the next subscriber inside its `ReentrantLock` G (`CompletionStageOrderedSubscriber.java:44, 67`). Downstream of G is Spring GraphQL's `handleResponse` mapping and `publishOn(state.getScheduler())` (`SG:…/webmvc/GraphQlWebSocketHandler.java:274-277`), whose `onNext` offers to a queue and schedules a drain on the session's single thread (`:540`); it takes no lock and does not wait. So nothing under G waits for another thread.
- The only other taker of G is the upstream `onNext` (the sink's drain), briefly, in `offerToInFlightQ` (`CompletionStageSubscriber.java:160-164`). With Task 2's monitor M on the sink, the order is always M → G, and nothing holding G ever publishes (takes M). No cycle.
- **Stall:** a head event that never completes would hold the rest. Every field's work is bounded (above), so the stall is bounded too. The same event would hold its own result in unordered mode; only its successors now wait for it.
- **Residual, rare (Open issues O-2):** in graphql-java 25.0 ordered mode, an event whose execution completes *exceptionally* calls `onError` outside G (`CompletionStageOrderedSubscriber.java:29-30`), which could overlap an `onNext` on another thread. An event does complete exceptionally when a null reaches the non-null subscription root: `notification: Notification!` with a row the `@BatchMapping` could not load (`NotificationSubscriptionController.java:74-80`; `GJ:…/ExecutionStrategy.java:1055-1058`). That ends the subscription with `onError` in both modes, today as well (Later 8). The overlap is harmless: `FluxPublishOn.onError` does not touch the send queue, and the subscription is ending. This is not the reported defect.

**D3: Concurrent publishes to one recipient (R3): prove it, then serialise per sink with `synchronized (sink)`.**
- **From source, it is real.** `Sinks.many().multicast().onBackpressureBuffer()` is wrapped in `SinkManySerialized` (`RC:…/Sinks.java:92-94`; `SinksSpecs.java:211-212, 243-244`). Its `tryEmitNext` returns `FAIL_NON_SERIALIZED` at once when another thread is inside an emit (`SinkManySerialized.java:91-97`; `SinksSpecs.java:48-62`), and that emit lasts as long as the sink's synchronous drain to subscribers, which in production includes graphql-java's synchronous part of executing the event. Notification publishes come from `@ApplicationModuleListener`s (async, one transaction each) through after-commit callbacks (`J:notification/service/impl/NotificationEventListener.java:31-42`; `J:notification/service/NotificationEventPublisher.java:14-21`), so two for one user can run on two threads at once. The publisher ignores the result (`J:notification/service/impl/NotificationEventPublisherImpl.java:23`).
- **Task 2 first establishes it** with a deterministic unit test (plan review I-2): publisher A's emit is held inside the subscriber until publisher B has either returned from `publish` or is `BLOCKED`, so the two publishes always overlap; about 10 rounds. Without the fix B is refused and returns, and one event of two is missing. **If that test does not fail RED**, the source reading is wrong: no `src/main` change is made, the test is not committed, the implementer stops and reports, and Later 6 records what was seen (R3).
- **The fix, if it reproduces:** `synchronized (sink) { sink.tryEmitNext(event); }` in each publisher. Why this one:
  - It changes only the race: the second publisher waits for the first emit to finish instead of being refused. Every other `EmitResult` (zero subscribers with a full buffer, overflow, cancelled, terminated) is handled exactly as today, by being ignored (R4: no behaviour change).
  - **Rejected: `emitNext(event, EmitFailureHandler.busyLooping(d))`.** `emitNext` changes the other outcomes: on `FAIL_OVERFLOW` it calls `emitError`, which terminates the user's sink while a subscriber is attached (`RC:…/InternalManySink.java:43-48`), and when the deadline passes it throws `EmissionException` (`:55-58`) from inside an after-commit callback, which propagates to the committing listener after its notification rows are committed (Spring's `TransactionSynchronization#afterCommit` contract). Both are behaviour changes; the second is a new failure path. A hand-written bounded retry of `tryEmitNext` would avoid both, but it spins and still drops at its deadline; the monitor never drops.
  - **No deadlock:** D2 (lock order M → G; nothing under G or downstream publishes). Re-entry on the same thread is allowed by `synchronized`. The one blocking wait under M is the per-event memo reset: the sink's drain runs graphql-java's synchronous start of the event, which calls `SubscriptionEventPrincipalInstrumentation`'s `pp.attributes().clear()` (`J:configuration/graphql/SubscriptionEventPrincipalInstrumentation.java:27`); `ConcurrentHashMap.clear()` waits for a bin held by an in-flight `getAttribute` loader of an earlier event on the same subscription (`J:common/security/PlaygroundPrincipal.java:52`), which is doing a DB or Cerbos call. It cannot cycle: loaders run on the executor's virtual threads, never take M or G and never publish (plan review I-1).
  - **The `EmitResult` stays ignored, deliberately.** The repo's `websocket-best-practice` skill recommends checking it and logging failures. This PR does not, because R4 keeps every other outcome as it is today and the Global Constraints add no log statement. A reviewer should not ask for a `log.warn` here.
  - **Virtual threads:** Java 25 (`build.gradle.kts:13-14`); since JDK 24 (JEP 491) a virtual thread blocked on or holding a monitor no longer pins its carrier. `LockKit`'s pinning comment in graphql-java predates that.
  - **Cost:** a second publish for the same recipient waits for the first's drain. That is usually microseconds (the subscription root fields only convert, and the `@BatchMapping`/`@SchemaMapping` work runs on the virtual-thread executor, F12). It can be as long as one attribute loader's DB or Cerbos call, when the memo reset above meets a loader in flight on that subscription. The first publisher has this wait today; with the monitor, later publishers for that recipient wait behind it instead of being refused, and each is an after-commit callback still holding its pooled connection. Bounded by Hikari's `connection-timeout`, `lock_timeout` and the Cerbos deadline. Publishes for different recipients never wait on each other. Making the memo reset non-blocking is Later 9.
- **The other publishers (R3).** All three `src/main` publishers built on a Reactor sink use the **identical** pattern: a `Sinks.many().multicast().onBackpressureBuffer()` per key, `tryEmitNext` with the result ignored, called from after-commit callbacks on whichever thread committed:
  - `J:notification/service/impl/NotificationEventPublisherImpl.java:23` (sink `:27`), per user.
  - `J:notification/service/impl/ChatEventPublisherImpl.java:38` (sink `:42`), per member, called after commit (`J:notification/service/ChatEventPublisher.java:19-26`) by every chat write (`ChatRoomServiceImpl.java:479-754`, `ChatMessageServiceImpl.java:265`): two members posting in one room at once publish to the same member sinks concurrently.
  - `J:core/service/impl/GameEventPublisherImpl.java:36` (sink `:62`), per game, emits only to an existing sink (`:34-35`) and is called after commit (`:46-54`): two writes to one game committing at once publish concurrently.
  - The only difference (the game publisher never creates a sink on publish) does not touch the emit. So Task 2 plans the same fix and the same test shape for each. `grep -rln "Sinks\.\|tryEmitNext\|emitNext" src/main` finds no others.

**D4: The R2 test: many sessions, each starting with two buffered notifications.**
- In `T:integration/LeagueNotificationIntegrationTest.java` (it already has every helper needed: `provisionedTester`, `createLeague`, `sendInvitation` `:814`, `acceptInvitation` `:837`, `awaitNoIncompletePublications` `:720-725`, `authenticatedWsTester`).
- `SESSIONS = 20`. One admin; for each `i`, a league of its own and a member `n-burst-member-<i>` who is invited and accepts: the member gets `InvitationReceivedNotification` and `LeagueMemberAddedNotification` (pinned at `:75-77`) and nobody else in that league is notified. Each member needs a league of its own: `sendInvitations` allows 10 per inviter and league per hour (`LeagueRateLimiter`, `BucketKind.SEND_INVITATIONS`), so 20 invitations into one league would be refused; do not consolidate them. Then `awaitNoIncompletePublications()`, so both are buffered in every member's sink before any subscription exists (the report's E2 showed this guarantees the replay burst).
- Then each member subscribes with `subscription { notificationEvents { notification { __typename } } }` (the fast selection the report used to make collisions likely), collecting into its own `CopyOnWriteArrayList`. No setup sleep is needed: the events are already buffered and are replayed on connect.
- One `Awaitility.await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(100)).untilAsserted(...)` asserts that the map `session index → typenames received` has no entry with fewer than two; then each session's typenames `containsExactlyInAnyOrder` the two. The failure message is that map (indexes and typenames only; no token, sub or id).
- **Expected RED failure probability.** The report lost a push in 11–15 of 20 replayed sessions per run (E3), so a session loses with p ≈ 0.55–0.75 and a whole RED run passes with probability (1−p)^20 ≤ 0.45^20 ≈ 10⁻⁷. Even at p = 0.25 it is 0.003. This harness opens its sessions back to back rather than as the report did, so p is re-measured: RED is run twice and the missing count recorded; if either RED run passes, or loses fewer than 3 of 20, the implementer stops and reports (no session-count change without the controller). Both counts are recorded.
- **Expected GREEN:** no loss by construction (one producer into the send queue); the report's E4 measured 0 of 20.
- **Running time** (estimate, recorded at RED and GREEN): setup about 120 HTTP calls plus 20 WebSocket connects, about 5–10 s; GREEN finishes as soon as all pushes land; RED adds the 10 s await.
- **Name:** `notificationEventsSubscribers_eachWithTwoBufferedNotifications_allReceiveBoth`.

**D5: Existing tests (R5).**
- `liveNotificationPush_afterAnotherOperationOnTheConnection_seesCurrentRoles` (`:200-250`) subscribes after accepting an invitation, so its subscription starts with two replayed events: today it is exposed to the "Queue is full" close. With D1 it is not, and it needs **no change**. It is not edited.
- `notificationEventsSubscriber_receivesLeagueArchived_withResolvedTypename` (`:330-370`) keeps its test-only workaround and its comment (`:336-338`) as they are.
- `@GraphQlTest` controller tests do not load `WebGraphQlInterceptor` beans (F10) and build their own handler (`T:common/graphql/TestGraphQlConfiguration.java:15-31`); they are unaffected.

## Verified facts (backend `6a258024`; libraries as in the header)

| # | Claim | Evidence |
|---|---|---|
| F1 | **Unordered delivery calls downstream `onNext` without a lock**, from the thread that completed each event | `GJ:graphql/execution/reactive/CompletionStageSubscriber.java:90-101` (`:95`); lock used only for the in-flight queue `:160-191` |
| F2 | **The flag picks the ordered subscriber**, which emits inside its lock, in source order. Default `false`. Read only in `keepOrdered` | `GJ:graphql/execution/SubscriptionExecutionStrategy.java:51, 80, 86, 97-99`; `GJ:…/reactive/SubscriptionPublisher.java:39-45`; `GJ:…/reactive/CompletionStageOrderedSubscriber.java:26-76` (`:44, :67`) |
| F3 | **The WebSocket send path is single-producer.** `handleRequest → flatMapMany → publishOn(single-thread session scheduler) → SendMessageSubscriber` (requests 1 at a time); `publishOn` turns a failed `SpscArrayQueue.offer` into "Queue is full"; the SPSC offer is correct only with one producer | `SG:…/server/webmvc/GraphQlWebSocketHandler.java:274-277, 540, 654-662`; `RC:…/publisher/FluxPublishOn.java:232-236`; `RC:…/util/concurrent/SpscArrayQueue.java:50-60` |
| F4 | **Context configurers accumulate** on one shared `GraphQLContext`: `transform` carries the context, `graphQLContext(...)` merges | `GJ:graphql/ExecutionInput.java:238-256 (:243), 390-407`; `SG:…/support/DefaultExecutionGraphQlRequest.java:100-122` |
| F5 | **Interceptors reach WebSocket requests.** Boot builds `WebGraphQlHandler` from all `WebGraphQlInterceptor` beans; the app's WebSocket handler uses that bean; the existing interceptor already configures the context this way | `SB:…/servlet/GraphQlWebMvcAutoConfiguration.java:108-114`; `J:configuration/graphql/GraphQlWebSocketConfiguration.java:21-30`; `J:configuration/graphql/SessionTrackingGraphQlWebSocketHandler.java:25-35` (overrides open/close only); `J:configuration/graphql/AuthenticationGraphQlInterceptor.java:54-98` |
| F6 | **Notification publisher:** one buffering multicast sink per user created on first `publish` or `events`; `tryEmitNext` result ignored; sink removed when its last subscriber leaves | `J:notification/service/impl/NotificationEventPublisherImpl.java:17-35` (`:23, :27, :30-35`) |
| F7 | **`Sinks.many()` sinks are serialised by refusal**, not by waiting: a second thread gets `FAIL_NON_SERIALIZED` | `RC:…/publisher/Sinks.java:92-94`; `SinksSpecs.java:48-62, 211-212, 243-244`; `SinkManySerialized.java:91-106 (:96)` |
| F8 | **Publishes come from async listeners after commit** (concurrent threads); chat and game the same way | `J:notification/service/impl/NotificationEventListener.java:31-42`; `J:notification/service/NotificationEventPublisher.java:14-21`; `J:notification/service/ChatEventPublisher.java:19-26`; `J:core/service/impl/GameEventPublisherImpl.java:40-54` |
| F9 | **No property or framework hook sets the flag** in Spring GraphQL 2.0.5 or Spring Boot 4.1.1 | `grep -rln "KEEP_SUBSCRIPTION\|keepOrdered\|EVENTS_ORDERED"` over the spring-graphql and spring-boot-graphql sources → none |
| F10 | **`@GraphQlTest` slices include `Instrumentation` and `GraphQlSourceBuilderCustomizer` beans but not `WebGraphQlInterceptor`** | `SB:spring-boot-graphql-test …/GraphQlTypeExcludeFilter.java:55-62` |
| F11 | **`emitNext` is not a drop-in:** `FAIL_OVERFLOW` → `emitError` (terminates the sink); `FAIL_NON_SERIALIZED` past the handler → throws. `busyLooping` retries only `FAIL_NON_SERIALIZED`, to a deadline | `RC:…/publisher/InternalManySink.java:25-63`; `Sinks.java:229-241, 278-280` |
| F12 | **Subscription resolvers run off the emitting thread.** Virtual threads are on; blocking controller methods (the `notification` `@BatchMapping` returns a `Map`) run on Boot's executor; the subscription roots only `map` with `conversionService` | `src/main/resources/application.yaml:23-24`; `J:notification/controller/NotificationSubscriptionController.java:44-55`; `J:notification/controller/ChatSubscriptionController.java:57-64`; `J:core/controller/GameSubscriptionController.java:63-77`; the report's `AnnotatedControllerDetectionSupport.shouldInvokeAsync` (not re-read) |
| F13 | **Only three `src/main` classes use a Reactor sink**, all with F6's emit pattern | `grep -rln "Sinks\.\|tryEmitNext\|emitNext" src/main` → `GameEventPublisherImpl`, `ChatEventPublisherImpl`, `NotificationEventPublisherImpl` |
| F14 | **The buffer without a subscriber**: `onBackpressureBuffer()` = `SinkManyEmitterProcessor(autoCancel = true, 256)`; with no subscriber a full buffer returns `FAIL_ZERO_SUBSCRIBER` (dropped silently) | `RC:…/publisher/SinksSpecs.java:243-244`; `SinkManyEmitterProcessor.java:248-278 (:276)` |
| F15 | **Sibling subscription tests** use `SUBSCRIPTION_SETUP_MILLIS = 500` and Awaitility `atMost(10 s)`; WebSocket testers are real connections on the random port and are stopped after each test | `T:integration/LeagueNotificationIntegrationTest.java:57-58, 708-718`; `T:integration/AbstractIntegrationTest.java:63, 118-125, 333-360` |
| F16 | **No unit test exists** for `NotificationEventPublisherImpl` or `ChatEventPublisherImpl`; `GameEventPublisherImplTest` exists | `grep -rln "NotificationEventPublisherImpl\|ChatEventPublisherImpl" src/test` → none; `T:core/service/impl/GameEventPublisherImplTest.java` |
| F17 | **Newer releases (R6).** graphql-java fixed F1 on `master` in commit `e0855d5` "serialize downstream signals in CompletionStageSubscriber" (authored 2026-11-14), after the latest releases v26.2 / v25.2 / v24.5 (2026-11-13); v26.2 still calls `onNext` outside the lock. The flag's default is still `false` on `master`. Spring GraphQL `main` (2.1.0-RC1 line, latest 2.0.6) has the same `publishOn` chain and no guard or property; no release note mentions it. **No released version fixes it; no bump is planned** | GitHub API: graphql-java commits for `CompletionStageSubscriber.java`, releases list; `raw.githubusercontent.com/graphql-java/graphql-java/v26.2/…/CompletionStageSubscriber.java`; spring-graphql `main` `webmvc/GraphQlWebSocketHandler.java`, releases list (read 2026-11-18) |
| F18 | **Report claims re-checked at `6a258024`:** `NotificationEventPublisherImpl.java:23,27`; `GraphQlWebSocketHandler.java:274-277`; `CompletionStageSubscriber.java:95`; `SinkManySerialized.java:95-96`; `FluxPublishOn.java:232-236`; `SpscArrayQueue.java:50-60`. All hold. Its E3/E4 numbers are its own runs and were not re-run (no Gradle in planning) | as cited |

## Review Focus

1. **D1's home for the flag.** A new interceptor versus one line in `AuthenticationGraphQlInterceptor`.
2. **D2's deadlock argument** (M → G, nothing under G publishes or waits) and the bounded-stall cost.
3. **D4's reliability.** The RED failure estimate, the "stop if fewer than 3 of 20" rule, and whether a league of its own per member keeps every member at exactly two notifications.
4. **D3's choice of `synchronized (sink)`** over `emitNext` with a busy loop, and whether chat and game count as the identical pattern.
5. **Task 2's unit test** (settled by plan review I-2): it forces the overlap deterministically instead of hoping two threads collide inside a 20 µs window.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **None found that makes the plan unsound as scoped.** The flag reaches WebSocket subscriptions (D1, F5; Task 1's test proves it), and ordered delivery cannot deadlock; its stall is bounded and per subscription (D2).
- **O-1: the ordering cost** (D1): a slow event holds back later ones on its own subscription. Accept. Whole-branch review M2: sinks are shared (a game's by all its viewers, a user's by all their tabs), so if about 200 events for the same game or user arrive behind one stalled event, that subscriber's demand runs out and the shared sink stops for the others too. Not a realistic rate here; a slow client couples subscribers the same way in both modes.
- **O-2: graphql-java 25.0's ordered error path** calls `onError` outside its lock (D2). It needs an exceptionally completed event execution (a notification row missing at fetch time, Later 8) at the same moment as another event's completion on that subscription. It is not harmless (whole-branch review M1): Spring GraphQL turns the error into a message for the send queue, so the two-producer overlap can occur there and, at worst, lose that message or close the socket. It is rare, existed before this PR, and is narrower than before (every delivery used to be unlocked). It is not the reported defect. Accept; upstream's `e0855d5` also touches the ordered subscriber (Later 5).
- **O-3: Task 2 is conditional.** If its deterministic test does not fail RED, the PR ships Task 1 and the ready gate only, and the counts in Task 3 use the "no Task 2" column.
- **O-6: Task 2's waiting cost** (D3, plan review I-1, whole-branch review M3): publishers for one recipient can queue behind a publish that is waiting for an attribute loader, each holding a pooled connection. Bounded; cannot cycle. Accept, state it in the PR, and see Later 9.
  - **Measured 2026-11-18** (a temporary test, 20 runs each of a read-write, a read-only and a real service transaction): the committing thread still holds its Hikari connection during `afterCommit` and `afterCompletion`, 20 of 20; it is returned only when the transaction is cleaned up. Reason: `HibernateJpaVendorAdapter.java:190-192` sets Hibernate to hold the connection until the EntityManager closes, and `AbstractPlatformTransactionManager` runs the callbacks before that cleanup. The pool is Hikari's default of 10.
  - **Where the wait lands:** chat and game publishes run on the thread that committed, which for a chat send or a game update is the request thread, so the mutation's response waits too.
  - **Worst case:** if every pooled connection is held by publishers queued for one recipient at the moment an attribute loader on that recipient's subscription asks for one, the pool is empty for everyone until Hikari's 30 s `connection-timeout` fails that loader. Before this PR the extra publishers were refused at once (their events dropped) and gave their connections back. It needs about ten separate transactions committing for one user or game within the same few milliseconds. The loaders are DB lookups only, not Cerbos calls.
- **O-4: D4's harness differs from the report's**, so RED is measured, with a stop rule (D4).
- **O-5: brief vs code.** The brief's "4,082 tests on `main`" was not recounted (no Gradle in planning); Task 3 records the real total. The brief's two R3 options were both weighed; neither "bounded busy loop" form is used (D3). Otherwise the brief matched the code; one addition: a fix for F1 exists upstream but is unreleased (F17).

## Open questions for the product owner (R4: not changed in this PR)

- **PO-1: Should a user who reconnects get the notifications they missed pushed to them again?** Today the server holds every notification sent to a user while they are not connected (up to 256) and pushes them all at once when they reconnect. Nothing in the design asked for this, and the notification list already shows them. **Recommendation:** stop the push-on-reconnect, provided the app refreshes its notification list when it reconnects (to be checked in the client first). **What it takes:** the publisher sends only to users who are connected and keeps nothing for others (a non-buffering sink, created only by a subscription), plus tests; about one small backend PR, and no client change if the refresh already happens.
- **PO-2: Memory held for people who are not connected is never given back.** Every user who receives a notification while offline keeps a small queue on the server until they next connect and disconnect; for someone who never connects, until the server restarts. Chat does the same for every member of a room with new messages. It grows with the number of users. **Recommendation:** fix it together with PO-1: once nothing is kept for absent users, nothing builds up. **What it takes:** the same change in the notification and chat publishers.

## File map

- **Create (main, 1):** `J:configuration/graphql/OrderedSubscriptionEventsGraphQlInterceptor.java` (T1).
- **Modify (main, 3; only if Task 2's test reproduces):** `J:notification/service/impl/NotificationEventPublisherImpl.java`, `J:notification/service/impl/ChatEventPublisherImpl.java`, `J:core/service/impl/GameEventPublisherImpl.java` (T2).
- **Create (test):** `T:configuration/graphql/OrderedSubscriptionEventsGraphQlInterceptorTest.java` (T1); `T:notification/service/impl/NotificationEventPublisherImplTest.java` and `T:notification/service/impl/ChatEventPublisherImplTest.java` (T2, if it reproduces).
- **Modify (test):** `T:integration/LeagueNotificationIntegrationTest.java` (T1, one test added); `T:core/service/impl/GameEventPublisherImplTest.java` (T2, if it reproduces).
- **Untouched:** everything under `src/main/resources`, `cerbos/`, `build.gradle.kts`; `AuthenticationGraphQlInterceptor`; the two existing tests named in D5.

---

### Task 1: Every subscription delivers its events one at a time (R1, R2; D1, D2, D4)

**Skills:** `websocket-best-practice`, `springboot-test-driven-development`.

**Files:** `J:configuration/graphql/OrderedSubscriptionEventsGraphQlInterceptor.java` (new, D1's shape and Javadoc); `T:configuration/graphql/OrderedSubscriptionEventsGraphQlInterceptorTest.java` (new); `T:integration/LeagueNotificationIntegrationTest.java` (one test and, if needed, one private helper).

- [ ] **Step 1: Failing tests.**
  ```java
  // OrderedSubscriptionEventsGraphQlInterceptorTest (plain unit test, no Spring)
  @Test void webSocketRequest_getsKeepSubscriptionEventsOrdered() {
    /* a WebSocketGraphQlRequest built as AuthenticationGraphQlInterceptorTest.webSocketRequest does (:209-…);
       chain = request -> { captured.set(request.toExecutionInput().getGraphQLContext()
                              .get(SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED));
                            return Mono.just(mock(WebGraphQlResponse.class)); };
       intercept(...).block(); assertThat(captured.get()).isEqualTo(Boolean.TRUE) */ }
  @Test void keepsWhatEarlierConfigurersPutInTheContext() {
    /* request.configureExecutionInput(... ctx.put("principal", p) ...) before intercept;
       the chain sees both "principal" (same instance) and the flag TRUE (F4) */ }

  // LeagueNotificationIntegrationTest — D4
  @Test void notificationEventsSubscribers_eachWithTwoBufferedNotifications_allReceiveBoth() {
    /* SESSIONS = 20; one admin; per i: own league, member "n-burst-member-" + i invited and accepted;
       awaitNoIncompletePublications(); per i: authenticatedWsTester(sub).document(
         "subscription { notificationEvents { notification { __typename } } }")
         .executeSubscription().toFlux() → map path "notificationEvents.notification.__typename" → its own list;
       await atMost 10 s, poll 100 ms, untilAsserted: map(index → typenames) has no list shorter than 2;
       then each list containsExactlyInAnyOrder("InvitationReceivedNotification", "LeagueMemberAddedNotification").
       No Thread.sleep. Failure messages carry indexes and typenames only. */ }
  ```
- [ ] **Step 2: RED.** Write the interceptor test against an empty class that only `return chain.next(request);` (so it compiles), and the integration test unchanged by any fix. Run twice:
  `./gradlew test --rerun --tests "*.OrderedSubscriptionEventsGraphQlInterceptorTest" --tests "*.LeagueNotificationIntegrationTest.notificationEventsSubscribers_eachWithTwoBufferedNotifications_allReceiveBoth" 2>&1 | tee .superpowers/sdd/plan-S1/t1-red-<n>.log`. Expected:
  - Both interceptor tests fail (the flag is null).
  - The integration test fails both times, after its 10 s await; record how many of 20 sessions missed a push, any "Queue is full" closes (`grep -c "Queue is full"` in the result XML), and the test's running time. **If either run passes or misses fewer than 3 of 20, stop and report** (D4).
- [ ] **Step 3: Implement** D1 (`@Component`, the Javadoc, the configurer).
- [ ] **Step 4: GREEN.**
  - The Step 2 command passes; then the integration test alone 5 times with `--rerun` (`t1-green-<n>.log`): 5 of 5 pass; record the running time.
  - Every subscription class: `./gradlew test --tests "*.LeagueNotificationIntegrationTest" --tests "*.WebSocketSubscriptionIntegrationTest" --tests "*.GameResultEventsSubscriptionIntegrationTest" --tests "*.GameViewerCanSubscriptionIntegrationTest" --tests "*.CoreCancelGameIntegrationTest" --tests "*.ConfirmFinalizesIntegrationTest" --tests "*.GameResultReadGateIntegrationTest" --tests "*.LeagueGameResultIntegrationTest" --tests "*.GameResultDisputeVoidIntegrationTest" --tests "*.ArchiveClosesTheBooksIntegrationTest" --tests "*.AuthenticationGraphQlInterceptorTest" --tests "*.SubscriptionEventPrincipalInstrumentationTest" 2>&1 | tee .superpowers/sdd/plan-S1/t1-focused.log` → pass. `liveNotificationPush_afterAnotherOperationOnTheConnection_seesCurrentRoles` passes unedited (D5).
  - Full suite: `./gradlew test 2>&1 | tee .superpowers/sdd/plan-S1/t1-all.log` → pass (a red run: see Global Constraints).
- [ ] **Step 5: Mutation checks** (revert each; record the failing test):
  - (a) Remove `@Component`: the integration test fails (the interceptor unit tests still pass, which shows they alone do not prove the wiring).
  - (b) Put `false`: both interceptor tests and the integration test fail.
  - `keepsWhatEarlierConfigurersPutInTheContext` has no mutation of its own: `ExecutionInput.Builder` offers no way to replace the context from a configurer (F4), so it guards against a future rewrite of the interceptor that builds a new `ExecutionInput`. Say so in the report.
- [ ] **Step 6: Commit** `fix(subscriptions): deliver each subscription's events one at a time, so two at once are never lost`.

### Task 2: A second publish to the same recipient waits instead of being dropped (R3; D3) — conditional

**Skills:** `websocket-best-practice`, `java-best-practice`, `springboot-test-driven-development`.

**Files (only if Step 2 reproduces):** the three publishers (D3); `T:notification/service/impl/NotificationEventPublisherImplTest.java` (new), `T:notification/service/impl/ChatEventPublisherImplTest.java` (new), `T:core/service/impl/GameEventPublisherImplTest.java` (a new `@Nested ConcurrentPublishes`).

- [ ] **Step 1: The establishing test** (notifications first).
  ```java
  // NotificationEventPublisherImplTest — @Nested ConcurrentPublishes
  @Test void twoThreadsPublishingToOneUserAtOnce_subscriberReceivesEveryEvent() {
    /* Deterministic overlap (plan review I-2), ROUNDS = 10, two platform threads A and B per round:
       publisher = new NotificationEventPublisherImpl(); principal = TestConstants.principal(USER_ID);
       List received (thread-safe); Disposable sub = publisher.events(principal).subscribe(e -> {
           received.add(e);
           if (e is A's event) { aInsideEmit.countDown();
             // hold A's emit open until B has met it: spin (Thread.onSpinWait, no sleep) until B has returned from
             // publish (bReturned flag) or bThread.getState() == BLOCKED, with a 5 s System.nanoTime deadline that
             // fails the test rather than hanging
           } });
       A: publisher.publish(eventA).   B: aInsideEmit.await(5 s); publisher.publish(eventB); bReturned = true.
       Join both (5 s each); executor shut down and sub disposed in finally.
       Without the fix: B is refused (FAIL_NON_SERIALIZED) and returns, A goes on → that round received only A's.
       With the fix: B blocks on the sink's monitor, A goes on, B then emits → both.
       assertThat(received).as("round %d", i).containsExactlyInAnyOrder(eventA, eventB) for every round */ }
  ```
- [ ] **Step 2: Does it fail RED?** `./gradlew test --rerun --tests "*.NotificationEventPublisherImplTest" 2>&1 | tee .superpowers/sdd/plan-S1/t2-establish-<n>.log`, twice. Expected (from source, D3): it fails both times in round 0, with B's event missing; record the message and the running time (expected well under 1 s).
  - **If it does not fail:** the source reading is wrong. Change no `src/main` file, do not commit the test, stop and report BLOCKED with what was seen (for Later 6). There is no Task 2 commit.
- [ ] **Step 3: RED for the other two** (only if Step 2 reproduced): the same test shape, named `twoThreadsPublishingToOneMemberAtOnce_subscriberReceivesEveryEvent` (chat: `ChatRoomRepository` mocked, `findById(ROOM_ID)` → a room whose one member is user `USER_ID`, built as `ChatRoomServiceImplTest` builds rooms; events `ChatMessageSentEvent` for `ROOM_ID`) and `twoThreadsPublishingToOneGameAtOnce_subscriberReceivesEveryEvent` (game: `subscribe(GAME_ID)` first, events `new GameStartedEvent(GAME_ID, Instant.now())`). Run `--tests "*.ChatEventPublisherImplTest" --tests "*.GameEventPublisherImplTest"` (`t2-red.log`): both new tests fail; every existing `GameEventPublisherImplTest` passes.
- [ ] **Step 4: Implement.** In each publisher, the emit becomes `synchronized (sink) { sink.tryEmitNext(event); }` (game: inside the existing `if (sink != null)`; chat: inside the `forEach`, through a local or a private `emit(sink, event)` if that reads better). One comment where it is first needed in each class: `A Sinks.many() sink refuses an emit from a second thread while one is in progress (FAIL_NON_SERIALIZED), losing the event; publishes arrive from separate after-commit threads, so they take turns.` No other change: the `EmitResult` is still ignored, no log is added.
- [ ] **Step 5: GREEN.** The three publisher test classes 3 times each with `--rerun` (`t2-green-<n>.log`): pass. Then `--tests "*.NotificationEventListenerTest" --tests "*.ChatRoomServiceImplTest" --tests "*.ChatMessageServiceImplTest" --tests "*.WebSocketSubscriptionIntegrationTest" --tests "*.LeagueNotificationIntegrationTest" --tests "*.CoreCancelGameIntegrationTest" --tests "*.GameResultEventsSubscriptionIntegrationTest"`, then the full suite (`t2-all.log`).
- [ ] **Step 6: Mutation checks** (revert each): (a) remove `synchronized` in each publisher in turn: its test fails; (b) synchronise on `event` instead of `sink`: its test fails (B is refused, not blocked). Both are deterministic.
- [ ] **Step 7: Commit** `fix(subscriptions): a publish that meets another for the same recipient waits instead of being dropped`.

### Task 3: S1 ready gate (tier: cheap)

- [ ] **Step 1:** `./gradlew clean assemble -x test 2>&1 | tee .superpowers/sdd/plan-S1/gate-assemble.log` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessCheck 2>&1 | tee .superpowers/sdd/plan-S1/gate-spotless.log` → pass (if not: `spotlessApply`, review the diff, and commit the formatting fix as its own commit).
- [ ] **Step 3:** `./gradlew test 2>&1 | tee .superpowers/sdd/plan-S1/gate-all.log` → all pass, including `ModularityTests`. Record the totals from `build/test-results/test/*.xml` (the brief's figure for `main` is 4,082, not recounted; expected now that total + 6 with Task 2, + 3 without: T1 adds 3 tests, T2 adds 3 more). No "Queue is full" in any result XML: `grep -l "Queue is full" build/test-results/test/*.xml` → none.
- [ ] **Step 4: Scope checks** (`…` = `git diff main -- src/main`):
  - **Untouched.** `git diff main --stat -- src/main/resources cerbos build.gradle.kts settings.gradle.kts src/main/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptor.java` → empty.
  - **Files.** `git diff main --name-status -- src/main`: `A` the interceptor only; `M` the three publishers with Task 2, none without. No `D` or `R`.
  - **Tests.** `git diff main --name-status -- src/test`: `A` `OrderedSubscriptionEventsGraphQlInterceptorTest` (+ `NotificationEventPublisherImplTest`, `ChatEventPublisherImplTest` with Task 2); `M` `LeagueNotificationIntegrationTest` (+ `GameEventPublisherImplTest` with Task 2). The two D5 tests are unchanged: `git diff main -- src/test/java/com/wilton/playground/integration/LeagueNotificationIntegrationTest.java | grep -nE "^[-+].*(afterAnotherOperationOnTheConnection|receivesLeagueArchived)"` → none, and the diff of that file only adds lines.
  - **No logging, no printing, no secrets.** `git diff main | grep -nE "^\+.*(log\.(trace|debug|info|warn|error)|System\.(out|err)|printStackTrace)"` → none. `git diff main | grep -niE "^\+.*(test-token|Bearer |Authorization)"` → none.
  - **No sleeps or retries added.** `git diff main -- src/test | grep -nE "^\+.*(Thread\.sleep|@RepeatedTest|RetryingTest|retry)"` → none.
  - **One flag, one place.** `grep -rn "KEEP_SUBSCRIPTION_EVENTS_ORDERED" src/main` → the interceptor only.
  - **Emit sites** (with Task 2). `grep -rn "tryEmitNext" src/main` → three lines, each inside `synchronized (sink)`; `grep -rn "emitNext(" src/main | grep -v tryEmitNext` → none.
- [ ] **Step 5: `springboot-verification` greps:** no new `System\.out\.print`, `password\s*=\s*"`, `sk-`, `api_key`.
- [ ] **Step 6: Diff review.** The interceptor does nothing but add the flag; no publisher handles an `EmitResult` differently than before; nothing changes replay-at-connect or sink lifetime (R4).
- [ ] **Step 7: PR description.** What users see (the Goal's bullets); the verification report (RED counts and running times from T1 and T2, GREEN totals); D1–D3 in one line each; whether Task 2 shipped; PO-1 and PO-2 as open questions; accepted residuals O-1, O-2; "Flagged, not fixed": Later. No `.claudedoc` links. "No schema, DB, Cerbos or dependency change; no client change."

---

## Later

Each with its reason for not being here:
1. **Replay of missed notifications on reconnect** (PO-1). *Reason:* behaviour change, a product call (R4).
2. **Sinks for users who are not connected are never released; chat the same** (PO-2). *Reason:* changes sink lifetime (R4); best done with item 1.
3. **Client changes.** *Reason:* none are needed: no schema change, and the client already receives the same events.
4. **The `endGame` timing flake** and **the Cerbos `DEADLINE_EXCEEDED` intermittent.** *Reason:* unrelated to subscription delivery (R7); each needs its own diagnosis.
5. **Adopt graphql-java's upstream fix when released** (F17, commit `e0855d5`, unreleased as of 2026-11-18). *Reason:* no dependency change in this PR (R6). When a release carries it, keep this PR's flag anyway: it also gives in-order delivery, and the upstream fix serialises without ordering. Re-check O-2 then.
6. **If Task 2's test did not fail RED:** concurrent publishes to one recipient, what was seen. *Reason:* R3: no publisher change without a reproduction.
7. **Noticed, not verified: the sink removal race.** The notification and chat publishers remove a user's sink unconditionally when a subscription ends (`NotificationEventPublisherImpl.java:30-35`, `ChatEventPublisherImpl.java:45-50`), while the game publisher removes only the same instance (`GameEventPublisherImpl.java:65-70`). The sink also terminates itself when its last subscriber leaves (`autoCancel = true`, F14). A quick reconnect, or a publish landing during the removal, may meet a terminated or removed sink. Task 2's review confirmed one case from the code: a publish that takes a sink just before its last subscriber leaves emits into the removed sink, and that one event is lost. The monitor is unaffected (Reactor refuses a second emit only on the same sink instance). *Reason:* sink lifetime (R4); needs its own test first.
8. **A notification row missing at fetch time ends the user's whole subscription** (plan review M-1). `notification: Notification!` is non-null and its `@BatchMapping` leaves out ids it cannot load (`NotificationSubscriptionController.java:74-80`), so the event completes exceptionally and the subscription ends with an error, in both delivery modes. *Reason:* existing behaviour, not the lost-push defect; needs its own test and a decision (skip the event, or make the field nullable).
9. **Make the per-event memo reset non-blocking** (plan review I-1): `SubscriptionEventPrincipalInstrumentation`'s `attributes().clear()` waits for an in-flight loader, on the publishing thread. Swapping in a fresh map would not wait, but needs the principal's map to be replaceable. *Reason:* a change to the principal, outside this PR; it shortens the wait D3 accepts.

## Self-review notes

- **Brief coverage.**
  - R1 → D1 (place, WebSocket reach, effect on queries and mutations, cost), D2 (deadlock and stall), Task 1.
  - R2 → D4 (sessions, RED probability, running time, no sleeps, no retries, no tokens), Task 1 Steps 1–5.
  - R3 → D3 (establish first; `synchronized (sink)`, with `emitNext` + busy loop rejected and why; the three publishers with `file:line`, all the identical pattern), Task 2 with its no-reproduction branch, Later 6.
  - R4 → no change to replay or lifetime (Task 3 Step 6); PO-1 and PO-2 in user terms with a recommendation and what it takes; Later 1, 2, 7.
  - R5 → D5; Task 3's diff check that the two named tests are untouched.
  - R6 → F9, F17; no bump; Later 5.
  - R7 → Later 1–4.
- **Unsoundness check (the brief's last constraint).** Looked for: the flag not reaching WebSocket (it does, F5, and T1's test is end to end); ordered delivery deadlocking (D2: no lock is taken downstream of graphql-java's lock, and M → G is the only order); ordered delivery stalling forever (bounded by field timeouts). None found.
- **Counts.** Main: 1 created, 0 or 3 modified. Tests: 3 new tests in T1 (2 unit, 1 integration); 3 more in T2 if it ships. 0 log statements, 0 sleeps.
- **Order.** T1 → T2 → T3. T2 does not depend on T1's code, but D3's deadlock argument assumes T1's ordered mode, so T2 runs after it.
- **Commit greenness.** Each task runs the full suite before its commit; T2 makes no commit if it does not reproduce.
- **Facts.** Every `path:line` above was read at backend `6a258024` or in the cited library sources. Not re-read: the report's `AnnotatedControllerDetectionSupport` lines (F12, used only for the cost estimate) and its E3/E4 measurements (used for D4's estimate, re-measured at RED). F17 was read from GitHub on 2026-11-18 by the planner only; the plan review did not verify it, and nothing but Later 5 depends on it.
- **Plan review (2026-11-18): sound with changes.** I-1 (D3's cost and the wait under the monitor), I-2 (Task 2's test made deterministic) and M-1 to M-9 are folded in above.
