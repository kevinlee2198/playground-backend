# Logging Recommendations: Debugging & Troubleshooting

Goal: when a user reports "something is broken," be able to trace the full request lifecycle — who called what, what happened, and where it failed.

## Current State

- ~26 files have logging out of ~900+ source files
- No request-level correlation — log lines from the same request can't be linked
- Exception handlers (all 3 advice classes) have **zero logging** — errors are swallowed silently
- Authentication interceptor has no logging — auth failures are invisible
- Core services (GameService, PlayerService, ChatRoomService, etc.) have no logging

## Priority 1: MDC Request Correlation

**What**: Add a `requestId` to SLF4J's MDC in the GraphQL interceptor so every log line from a single request shares an identifier.

**Where**: `AuthenticationGraphQlInterceptor` — it already intercepts every GraphQL request.

**How**:
- Generate a UUID at the start of `intercept()`, put it in MDC as `requestId`
- Also put `userId` in MDC when authentication succeeds (so every log line shows who)
- Clear MDC after the chain completes (use `doFinally` on the Mono)
- For WebSocket requests, set MDC in `intercept()` using the principal from session attributes

**Log pattern** (configure in `application.yaml`):
```yaml
logging:
  pattern:
    console: "%d{ISO8601} [%thread] %-5level [rid:%X{requestId}] [uid:%X{userId}] %logger{36} - %msg%n"
```

**Why this is #1**: Without correlation, every other log line you add is noise — you can't connect "auth succeeded" to "Cerbos denied" to "returned FORBIDDEN" for the same request.

**MDC propagation to GraphQL resolvers**: MDC uses `ThreadLocal`, which does NOT propagate to virtual threads automatically. Spring GraphQL runs `@SchemaMapping` and `@BatchMapping` resolvers on different threads. However, Spring GraphQL for WebMvc has built-in context propagation via Micrometer's `ThreadLocalAccessor` / `ContextRegistry` mechanism — this is **not** the `@Async` `TaskDecorator` chain (`ContextPropagatingTaskDecorator` does not apply here).

To enable full MDC propagation across all resolver threads, register `Slf4jThreadLocalAccessor` at startup:

```java
// In a @Configuration class or ApplicationRunner
ContextRegistry.getInstance().registerThreadLocalAccessor(new Slf4jThreadLocalAccessor());
```

Once registered, Spring GraphQL automatically snapshots MDC at the start of request execution and restores it on every thread that a data fetcher runs on — including virtual threads. The interceptor puts values into MDC; Spring GraphQL handles the rest.

The `io.micrometer:context-propagation` artifact (which provides `Slf4jThreadLocalAccessor`) is already a transitive dependency of `spring-boot-starter-actuator` — no new dependency needed.

**MDC cleanup**: `MDC.clear()` must happen in `doFinally` on the returned `Mono` from `intercept()`, not after `chain.next(request)` (which is non-blocking and returns immediately).

## Priority 2: Exception Handlers

**What**: Log every exception that reaches the exception handlers. This is the single highest-value change — right now errors vanish silently.

**Where** (3 files):

### `GraphQLExceptionAdvice.java`
| Handler | Level | What to log |
|---------|-------|-------------|
| `handleResourceNotFoundException` | `DEBUG` | Expected in normal use (bad ID from client). Log resource name + field value |
| `handleAccessDeniedException` | `WARN` | Could indicate a bug or unauthorized access attempt. Log the GraphQL path |
| `handleInsufficientAuthenticationException` | `WARN` | Unauthenticated access to protected resource. Log the GraphQL path |
| `handleAuthenticationException` | `WARN` | Auth failure inside a resolver. Log exception message |
| `handleDataIntegrityViolationException` | `ERROR` | DB constraint violation — likely a bug. Log the full exception |
| `handleIllegalArgumentException` | `DEBUG` | Client-side validation failure. Log message |
| `handleConstraintViolationException` | `DEBUG` | Client-side validation failure. Log violations |

### `DefaultExceptionHandlerAdvice.java`
| Handler | Level | What to log |
|---------|-------|-------------|
| `handleBaseException` | `ERROR` | **Catch-all — this is where unknown bugs surface.** Log the full exception with stack trace |
| `handleResourceNotFoundException` | `DEBUG` | Same as GraphQL handler |

### `SpringSecurityExceptionHandlerAdvice.java`
| Handler | Level | What to log |
|---------|-------|-------------|
| All security exceptions | `WARN` | REST security failures (non-GraphQL). Log exception type + message |

**Why**: Exception handlers are the funnel through which all failures pass. Without logging here, you'll see a client get an error response but have no server-side record of what happened.

## Priority 3: Authentication Interceptor

**What**: Log authentication outcomes in `AuthenticationGraphQlInterceptor`.

**Where**: `AuthenticationGraphQlInterceptor.java`

| Event | Level | What to log |
|-------|-------|-------------|
| HTTP request — principal resolved | `DEBUG` | `userId` (it's already in MDC, but an explicit log confirms auth succeeded) |
| HTTP request — no principal (anonymous) | `DEBUG` | "Anonymous GraphQL request" |
| WebSocket `connection_init` — JWT valid | `INFO` | `userId`, session ID (WebSocket connections are long-lived, worth tracking) |
| WebSocket `connection_init` — no/invalid token | `WARN` | Session ID, reason for failure |
| WebSocket `connectionClosed` | `DEBUG` | Session ID |

**Why**: Auth is the first thing that can go wrong. "Is the user even authenticated?" is almost always the first debugging question.

## Priority 4: WebSocket Lifecycle

**What**: Log WebSocket session lifecycle events. WebSocket issues are notoriously hard to debug without logs.

**Where**: 
- `WebSocketExpiryScheduler.java` — already logs JWT expiry (good), but add session ID context
- `WebSocketSessionRegistry.java` — already warns on close failures, add `INFO` for session association

These files already have some logging. Ensure they include the session ID and user ID consistently.

## Priority 5: Key Service Operations That Can Fail Silently

These are service methods where the operation is important enough that you'd want to know it happened (or failed) when debugging:

### `ChatMessageService` / `ChatRoomService`
| Event | Level | Reason |
|-------|-------|--------|
| Message sent | `DEBUG` | Trace message flow through the system |
| Room created (DM or group) | `DEBUG` | Track room lifecycle |
| Member added/removed | `DEBUG` | Membership changes affect who sees what |

### `GameLifecycleServiceImpl`
| Event | Level | Reason |
|-------|-------|--------|
| Game state transitions (created → started → ended) | `INFO` | Core domain events, relatively infrequent |
| Game finalized/unfinalized | `INFO` | Irreversible-ish operations |

### `GameInvitationServiceImpl`
| Event | Level | Reason |
|-------|-------|--------|
| Invitation sent/accepted/declined | `DEBUG` | Cross-user operations — "did the invitation actually go out?" |

### `ResourceServiceImpl` (file uploads)
| Event | Level | Reason |
|-------|-------|--------|
| Presigned URL generated | `DEBUG` | Track upload lifecycle |
| Upload confirmed | `DEBUG` | Confirm file was received |
| Resource deleted | `DEBUG` | Track resource cleanup |

### `EmailServiceImpl`
Already logs `INFO` for sent emails — good. Add `WARN` for email send failures (if not already handled by `EmailEventListener`).

## Priority 6: Cerbos Authorization Decisions

**What**: Log when Cerbos denies an action. Currently, Cerbos denials result in `AccessDeniedException` which reaches the exception handler — but by that point, you've lost the context of *what resource* and *what action* was denied.

**Where**: Wherever Cerbos `isAllowed()` / `planResources()` is called.

- `isAllowed()` denials: Log at `WARN` with user ID, resource type, action, resource ID
- `planResources()` calls: Log the resulting filter expression at `DEBUG` — silent plan-resource calls are a debugging dead-end when query results are unexpectedly empty

This is more invasive (many call sites), so consider wrapping the Cerbos client in a thin decorator that logs denials and plan-resource filters.

## What NOT to Add

- **Don't log every query/mutation entry**: GraphQL request logging can be enabled via `logging.level.org.springframework.graphql=DEBUG`, which logs request documents, execution IDs, and resolved/unresolved exceptions. No need to add manual logging in every controller.
- **Don't log request/response bodies**: Too verbose for debugging, and risks logging sensitive data (passwords, tokens).
- **Don't add logging to repositories**: Spring Data's SQL logging (`logging.level.org.hibernate.SQL=DEBUG`) already covers this when needed.
- **Don't log in converters/DTOs**: These are pure mappings with no business logic.
- **Don't add `@Aspect` logging on every method**: Too noisy, hard to filter, and obscures the logs that matter.

## Logging Level Configuration

```yaml
# application-dev.yaml
logging:
  level:
    root: INFO
    com.wilton.playground: DEBUG
    # Enable when needed:
    # org.hibernate.SQL: DEBUG
    # org.hibernate.type.descriptor.sql.BasicBinder: TRACE
    # org.springframework.graphql: DEBUG
```

```yaml
# application-prod.yaml (keep as-is, but add)
logging:
  level:
    root: INFO
    com.wilton.playground: INFO
    # Security events stay visible in prod
    com.wilton.playground.configuration.api.exception: WARN
    com.wilton.playground.configuration.graphql: INFO
```

## Summary: Implementation Order

| Priority | Location | Effort | Value |
|----------|----------|--------|-------|
| 1 | MDC correlation in interceptor + log pattern | Medium | Highest — makes all other logging useful |
| 2 | Exception handlers (3 files) | Small | Highest — surfaces all errors |
| 3 | Auth interceptor | Small | High — answers "is the user authenticated?" |
| 4 | WebSocket lifecycle | Small | Medium — WebSocket debugging is painful without it |
| 5 | Key service operations | Medium | Medium — traces business logic flow |
| 6 | Cerbos denial logging | Medium | Medium — answers "why was I denied?" |
