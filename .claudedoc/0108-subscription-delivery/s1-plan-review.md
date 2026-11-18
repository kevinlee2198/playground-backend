# Plan review: 0108 S1 (`plan-S1.md`)

Reviewer role: principal engineer (`.claude/agents/design.md`), reviewing, not designing. Skills read: `websocket-best-practice` (SKILL, `references/patterns.md`, `references/transport.md`), `java-best-practice`.
Code: worktree at `main` `6a258024` (clean apart from the untracked `.claudedoc/0108-subscription-delivery/`).
Libraries: read from the `-sources.jar` files in `~/.gradle/caches` (graphql-java 25.0, spring-graphql 2.0.5, spring-boot-graphql(-test) 4.1.1, reactor-core 3.8.7, spring-modulith-events-core 2.0.3).
Path prefixes are the plan's (`J:`, `T:`, `GJ:`, `SG:`, `SB:`, `RC:`).

**Verdict: sound with changes.** I found no deadlock, no unsound decision and no Critical issue. Two Important findings change what the plan says about cost and how reliable Task 2's go/no-go test is. The rest are Minor corrections to claims or wording.

---

## Findings

### Important

**I-1. D3/D2 leave out a blocking call that runs while the publisher holds `synchronized (sink)`. So "microseconds" is wrong: a publish can be held for the length of another event's DB/Cerbos work.**
- *Evidence.*
  - The sink's synchronous drain runs graphql-java's `mapper.apply` on the emitting thread (`RC:…/SinkManyEmitterProcessor.java:275-278, 388-470` → `GJ:…/reactive/CompletionStageSubscriber.java:63-66`).
  - `executeSubscriptionEvent` calls `instrumentation.beginSubscribedFieldEvent` synchronously (`GJ:graphql/execution/SubscriptionExecutionStrategy.java:174-176`).
  - The app's instrumentation then calls `pp.attributes().clear()` on the subscription's shared operation principal (`J:configuration/graphql/SubscriptionEventPrincipalInstrumentation.java:27`).
  - That map is a `ConcurrentHashMap`, and resolvers fill it with `attributes.computeIfAbsent(key, k -> loader.get())` (`J:common/security/PlaygroundPrincipal.java:52`). The loaders do I/O: `J:core/security/GamePermissionPrincipals.java:60-61`, `J:league/competition/controller/GameResultSchemaContributor.java:188-193`.
  - `ConcurrentHashMap.clear()` takes each bin's monitor. `computeIfAbsent` holds that bin's monitor (or a `ReservationNode` monitor) for as long as its mapping function runs. So `clear()` blocks until a concurrent loader for an *earlier, still in-flight event of the same subscription* finishes its DB query or Cerbos call.
  - The blocked thread is an after-commit callback. It still holds its transaction's pooled connection, because `afterCommit` runs before transaction cleanup releases the connection.
- *Why it matters.*
  - It answers the review question directly: a publish thread **can** be held for one role-load (DB plus Cerbos, bounded by Hikari's connection timeout, `lock_timeout` and the Cerbos SDK's deadline). Today only the first publisher stalls. With Task 2, every other publisher for the same user also waits on M, and each of them holds a pooled connection. Under load this adds pool pressure: in the worst case, loaders wait out Hikari's connection timeout.
  - It is **not** a deadlock. Loaders run on the executor's virtual threads, not under M or G. They never publish, and they never need M, G or the sink's drain WIP. The cycle check M → (CHM bin) → loader → {DB, Cerbos} closes nowhere. I found no path where a loader thread waits on anything the M holder owns, other than the shared connection pool, which is bounded by its timeout.
- *Smallest change to the plan.*
  - In D3 "Cost", replace "microseconds" with: "usually microseconds, but the drain includes `SubscriptionEventPrincipalInstrumentation`'s `attributes().clear()`, which waits for any in-flight `getAttribute` loader on the same subscription (a DB/Cerbos call). A second publisher for that user then waits too, holding its after-commit connection. Bounded by Hikari connection-timeout, `lock_timeout` and Cerbos deadlines."
  - In D2/D3's no-deadlock argument, list this as the only blocking wait under M and say why it cannot cycle (loaders never take M or G).
  - Add a Later item: make the per-event memo reset non-blocking, for example by swapping in a fresh map instead of `clear()`, which needs the principal's map to be replaceable. Changing this is out of scope for S1.
  - *Optional experiment:* a unit test in which an attribute loader blocks on a latch while a second event is published to the same sink. It shows the publisher is held until the latch is released, and that the publisher completes afterwards with no deadlock.

**I-2. Task 2's go/no-go test can give a false negative on a slow or virtualised host, and a false negative skips a fix the source already proves is needed.**
- *Evidence.*
  - The race needs the second publisher to reach `tryAcquire` while the first is still inside `tryEmitNext` (`RC:…/SinkManySerialized.java:91-97`, `RC:…/SinksSpecs.java:48-64`).
  - The test's window is the 20 µs spin plus about 1 µs of emit. With `CyclicBarrier(2)`, the last thread to arrive trips the barrier and goes straight on. The other thread must be unparked, rescheduled and must re-acquire the barrier's lock first.
  - On WSL2 (this machine) or a loaded two-core runner, wake-up latency often exceeds 20 µs. The collision rate per round could then be near zero. In that case the plan's Step 2 rule ("none of three runs fails → no `src/main` change") skips a fix for a refusal that is certain from source (`FAIL_NON_SERIALIZED` is returned whenever another thread is inside an emit, with or without a subscriber).
  - The GREEN direction is deterministic and sound. With the monitor, every emit completes its synchronous drain before the next starts, so `received == 2 * ROUNDS` is exact once both futures return, with no await needed.
  - The model is fair in kind: the spin stands in for real synchronous work in the drain, and the refusal also exists with no subscriber at all. But 20 µs is at the low end of graphql-java's per-event synchronous work (context transform, instrumentation, field completion, DataLoader dispatch and executor submit, plus I-1's `clear()`).
- *Why it matters.* R3's decision rests entirely on this test, and its sensitivity is untested on the machine that will run it.
- *Smallest change to the plan (either one):*
  - **(a) Deterministic hand-off.**
    - In the subscriber's `onNext`, publisher A waits (spinning, no sleep) until publisher B has either returned from `publish` (B sets a flag after the call) or shows `Thread.State.BLOCKED`.
    - RED: B is refused and returns, A goes on, the count is 1 of 2. GREEN: B blocks on M, A goes on, B then emits, the count is 2 of 2.
    - Mutation (b), locking on `event`: B is refused, so the test fails. Run about 10 rounds, so a stray BLOCKED state elsewhere (class initialisation, a CHM bin) cannot mask the race.
    - No timeouts are involved, and the test runs in milliseconds.
  - **(b) Keep the probabilistic test, but:**
    - Widen the spin to about 200 µs. With 4,000 events that is about 0.8 s.
    - Have the RED report record the number of refused emits. In a temporary RED-only variant, count `EmitResult.FAIL_NON_SERIALIZED` in a test subclass or by wrapping the sink.
    - Treat "0 collisions observed" as *inconclusive*, not as "does not reproduce", and stop and report instead of deleting the test.

### Minor

**M-1. O-2 understates how reachable the exceptional-completion path is.**
- Plan D2/O-2: "Field errors do not complete exceptionally."
- A null in a non-null field that bubbles up to the non-null subscription root does complete the event exceptionally. `ExecutionStrategy.assertNonNullFieldPrecondition` calls `completeExceptionally` when the parent is non-null (`GJ:…/ExecutionStrategy.java:1055-1058`), and `SubscriptionExecutionStrategy.executeSubscriptionEvent` has no `handleNonNullException` (`:162-198`).
- The schema has `notification: Notification!` (`src/main/resources/graphql/user.graphqls:270-272`) under `notificationEvents: NotificationEvent!` (`schema.graphqls:750`). The `@BatchMapping` leaves out ids it cannot load (`J:notification/controller/NotificationSubscriptionController.java:74-80`). So one notification that was deleted or filtered between publish and fetch ends the whole subscription with `onError`, in both modes.
- The O-2 race is still harmless: `FluxPublishOn.onError` does not touch the SPSC queue (`RC:…/FluxPublishOn.java:243-251`), and the subscription is ending anyway.
- *Change:* reword O-2 accordingly and add a Later item: "a missing `notification` row ends the user's subscription", which is pre-existing and needs its own test.

**M-2. D1's stall bound is loosely worded.** "A DB wait is bounded by `lock_timeout` 10 s" covers lock waits only. Pool acquisition is bounded by Hikari's `connection-timeout` (30 s by default; it is not set in `application.yaml`). Query execution has no `statement_timeout`. Cerbos deadlines come from the SDK default; `J:configuration/CerbosConfiguration.java:21` sets none. *Change:* state those three bounds. The conclusion, a bounded stall on one subscription, stands, given that every event's CompletableFuture eventually completes (the DataLoader dispatch is exercised by the existing subscription ITs).

**M-3. D4's stop threshold contradicts the plan's own estimate.** The plan calls p = 0.25 acceptable (pass probability 0.003), yet "fewer than 5 of 20" fires about half the time at p = 0.25, because 5 is that p's median. *Change:* stop if either RED run passes or misses fewer than 3 of 20 (p ≲ 0.15, pass probability ≥ 0.04), and record both counts.

**M-4. Record why each member needs its own league.** With one shared league, the admin's 20 invitations would exceed `sendInvitations`' bucket: 10 per (inviter, owner) per hour (`J:league/shared/security/LeagueRateLimiter.java`, `BucketKind.SEND_INVITATIONS`; key at `J:league/shared/service/impl/InvitationServiceImpl.java:195-196`). The plan already uses one league per member. Add a sentence so a simplifier does not consolidate them. (Review Focus 3 says "one shared league per member" while D4 says "a league of its own"; align the wording.)

**M-5. D1's parenthetical about `Map.of` is wrong but harmless.** `builder.graphQLContext(Map.of(KEY, true))` compiles: inference against the target `Map<?, Object>` gives `V = Object`, and the report's E4 interceptor used that form. Keep the `Consumer` form for consistency with `AuthenticationGraphQlInterceptor.java:93-97`, and drop the claim.

**M-6. D1's case against `Instrumentation` is weaker than stated.** `SubscriptionEventPrincipalInstrumentation` already loads into `@GraphQlTest` slices, and a flag that leaked into them would make slice subscriptions behave like production. The interceptor is still the simpler home: no dependencies, one assertion, and it is per request. Present this as a preference, not a blocker.

**M-7. Task 3 Step 2 wording.** "Amend the owning commit's files in a new commit" contradicts itself. Say "commit the formatting fix as its own commit" (or "fold into the owning task's commit before pushing"). Never use `git stash`.

**M-8. The deliberate departure from the repo skill is unstated.** `websocket-best-practice/references/patterns.md` ("Backpressure Handling") recommends checking `EmitResult` and logging failures. The plan deliberately ignores it under R4, and its Global Constraints forbid adding logs. Say so in D3, so a reviewer who loads the skill does not ask for a `log.warn`.

**M-9. F17 was not verified by me.** It is a GitHub-only claim (upstream commit `e0855d5`, release contents) and only feeds Later 5. Nothing in the plan depends on it.

---

## Checked and sound

- **D1/F5, reach.**
  - Boot builds `WebGraphQlHandler` from `interceptors.orderedStream()` (`SB:…/servlet/GraphQlWebMvcAutoConfiguration.java:109-113`). The app's `SessionTrackingGraphQlWebSocketHandler` is built on that bean (`J:configuration/graphql/GraphQlWebSocketConfiguration.java:21-30`) and only overrides open/close.
  - Every SUBSCRIBE message creates a `WebSocketGraphQlRequest` that goes through `graphQlHandler.handleRequest` (`SG:…/webmvc/GraphQlWebSocketHandler.java:269-277`). The interceptor chain is built by `reduce(andThen)`, and each interceptor adds its configurer before `chain.next` (`SG:…/server/DefaultWebGraphQlHandlerBuilder.java:84-89`). `DefaultExecutionGraphQlService.execute` then calls `toExecutionInput()` once, which applies every configurer (`SG:…/support/DefaultExecutionGraphQlRequest.java:104-122`).
  - Configurers merge into one shared context: `transform` carries it over (`GJ:graphql/ExecutionInput.java:238-256`), and `graphQLContext(Consumer)` calls `putAll` (`:390-395`). Interceptor order does not matter.
  - **Every event of a long-lived subscription:** `keepOrdered` is read once, in `SubscriptionExecutionStrategy.execute` (`:80, :97-99`), and fixed into the subscription's `SubscriptionPublisher` (`GJ:…/reactive/SubscriptionPublisher.java:39-45`). Every later event of that subscription goes through the ordered subscriber.
  - The only reader of the key in all four libraries is `SubscriptionExecutionStrategy`. `ContextPropagationHelper`'s `updateContext` in `DefaultExecutionGraphQlService` writes only the context-registry keys.
  - The new class must implement only `WebGraphQlInterceptor`: the handler allows a single `WebSocketGraphQlInterceptor` (`DefaultWebGraphQlHandlerBuilder.java:65-67`), and the plan's shape complies.
  - A new class is the right home.
- **D2, no deadlock and no wedge.**
  - Under G only these run: `cf.join()` on a completed future, `downstreamSubscriber.onNext`, which is graphql-java's `AtTheEndPublisher` pass-through (`GJ:…/reactive/ReactiveSupport.java:170-195`), then Spring's `toSpecification`, `encode` (Jackson), `concatWith`, `onErrorResume`, `FlatMapManyInner`, and finally `FluxPublishOn.onNext`. That last step is an SPSC offer plus `trySchedule` onto `Schedulers.newSingle` (`SG:…/execution/ReactorSchedulers.java:34-36`, `RC:…/FluxPublishOn.java:216-239`).
  - Nothing there waits for another event's completion, for M, or for the session thread.
  - The session thread can re-enter the sink's drain through `request(limit)` and can take G. It never waits on a VT, and VTs never wait on it.
  - No wakeups are lost in the ordered queue: `whenComplete` is registered after the in-flight offer, and `isDone` is set before dependents run.
- **Cancel or disconnect with events in flight** (`SG:…/GraphQlWebSocketHandler.java:415-427, 572-584`):
  - `subscription.cancel()` goes through graphql-java's `DelegatingSubscription` (no G), the sink's inner cancel, `remove` (CAS) and `drain` (WIP; it returns if busy), then `doFinally(cleanupIfEmpty)`.
  - Events still in flight finish, take G and emit into a cancelled `publishOn`, which discards them (`FluxPublishOn.java:226-229`), or into a disposed worker, which rejects them. Nothing blocks. This is the same as in unordered mode.
  - The error path (`cancelInFlightFutures` under G) completes futures whose callbacks return early on `isTerminal`.
- **D3, mechanism and choice.**
  - `Sinks.many()` → `DEFAULT_SINKS` → `wrapMany(SinkManyEmitterProcessor(true, 256))` → `SinkManySerialized` (`RC:…/Sinks.java:92-94`, `SinksSpecs.java:211-212, 243-244`). `tryEmitNext` refuses a second thread with `FAIL_NON_SERIALIZED` (`SinkManySerialized.java:91-97`) and re-enters on the same thread (`SinksSpecs.java:48-64`).
  - Reactor never uses the sink object as a monitor itself (no `synchronized` in `SinkManySerialized`, `SinksSpecs`, `SinkManyEmitterProcessor` or `FluxPublish`).
  - The subscribe-time replay drain uses the processor's WIP, not the emit guard, so it never causes a refusal.
  - Rejecting `emitNext` plus `busyLooping` is justified by `InternalManySink.java:25-63`: `FAIL_OVERFLOW` calls `emitError`, and `FAIL_NON_SERIALIZED` throws once the deadline passes. `Sinks.java:238-240` confirms that `busyLooping` retries only `FAIL_NON_SERIALIZED`.
  - Lock order is M → {G, CHM bin (I-1)} only. Each publisher takes one M at a time and never nests: chat iterates members sequentially, and notification after-commit callbacks run one after another. `sink(...)`/`computeIfAbsent` runs before `synchronized`.
  - JEP 491 applies (toolchain 25, `build.gradle.kts:14`), and G is a `j.u.c` `ReentrantLock` (`GJ:graphql/util/LockKit.java:19-51`).
- **The three publishers are the same pattern at the emit.**
  - `J:notification/service/impl/NotificationEventPublisherImpl.java:23,27`, `J:notification/service/impl/ChatEventPublisherImpl.java:38,42` (its `@Transactional(readOnly)` load comes before the emit) and `J:core/service/impl/GameEventPublisherImpl.java:34-36,62`.
  - All call sites are after-commit: chat at `ChatRoomServiceImpl.java:479-754` and `ChatMessageServiceImpl.java:265,301,344`; notifications at `NotificationEventListener.java:40`; game via 26 `publishAfterCommit`, 3 `publishResultChanged` and 1 `pushAfterCommit` calls.
  - No other `Sinks`, `Flux.create`, `FluxSink` or `Processor` exists in `src/main`.
- **D4 harness.**
  - Each member ends with exactly the two notifications: pinned by `T:integration/LeagueNotificationIntegrationTest.java:75-77`, and the admin's `InvitationAccepted` goes to the admin's sink.
  - Stale sinks from earlier tests cannot leak in, because sequences are not restarted (`T:integration/AbstractIntegrationTest.java:168-171`), so user ids never repeat inside the shared context.
  - `awaitNoIncompletePublications` really does leave both events buffered first. Modulith's `CompletionRegisteringMethodInterceptor` runs at `HIGHEST_PRECEDENCE + 10`, outside the listener's transaction, and marks completion after `proceed()`, which includes commit and the after-commit publish (`spring-modulith-events-core 2.0.3 CompletionRegisteringAdvisor.java:164-207`).
  - There are no org or league creation caps. `authenticatedWsTester` blocks on `start()` (10 s) per session (`AbstractIntegrationTest.java:395-411`), so sessions open one after another, each with its own single-thread scheduler and Netty client. 20 is far below any container limit, and `@AfterEach` stops each one.
  - GREEN is deterministic: all `onNext` calls go under G, the sinks never complete, and the `onError` path is M-1's.
- **D5:** the existing tests are rightly left unedited. Slice tests build their own handler (`T:common/graphql/TestGraphQlConfiguration.java:15-31`), and `GraphQlTypeExcludeFilter` does not include `WebGraphQlInterceptor` (`SB:spring-boot-graphql-test …/GraphQlTypeExcludeFilter.java:55-62`).
- **Verified facts:** the line references for F1–F16 and F18 match the sources, including `FluxPublishOn.java:232-236` and `SpscArrayQueue.java:50-60`. `shouldInvokeAsync` is `SG:…/AnnotatedControllerDetectionSupport.java:344-358`, and Boot sets the application task executor on the controller configurer (`SB:…/GraphQlAutoConfiguration.java:156-161`). F13 and F16 greps were re-run with the same results. Every test class in Task 1 Step 4 and Task 2 Step 5 exists.
- **Implementability:** `TestConstants.principal(Long)`, `GameStartedEvent(Long, Instant)`, `ChatMessageSentEvent` and `AuthenticationGraphQlInterceptorTest.webSocketRequest` (`:210-219`) all exist as the plan describes. Mutation checks T1(a), T1(b), T2(a) and T2(b) fail as claimed, probabilistically for T1(a) and T2(a); see I-2 for making T2 deterministic.
- **Scope:** it matches the brief (R1–R7). Nothing extra is planned. The PO questions are in user terms, and Later covers R7.
