# Java 25 Upgrade Changes

## 1. Required Changes

### 1.1 Dockerfile: Update Base Images from Java 21 to 25

**File:** `Dockerfile`

The builder and runtime stages both reference Java 21 but the Gradle toolchain now targets Java 25.

**Line 5 (builder stage):**
```dockerfile
# Before
FROM gradle:8.5-jdk21-alpine AS builder

# After
FROM eclipse-temurin:25-jdk-alpine AS builder
```

> Since there may not be an official `gradle:*-jdk25-*` image yet, use the Temurin JDK 25 base image
> and rely on the `./gradlew` wrapper (already used in the build steps) to run Gradle.

**Line 33 (runtime stage):**
```dockerfile
# Before
FROM eclipse-temurin:21-jre-alpine

# After
FROM eclipse-temurin:25-jre-alpine
```

### 1.2 Dockerfile: Remove Deprecated JVM Flag

**File:** `Dockerfile`, line 55

`-XX:+UseContainerSupport` has been the default since JDK 10 and the flag itself was removed in later JDK versions. On Java 25 it will cause an unrecognized-flag warning or error at startup.

```dockerfile
# Before
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0"

# After
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
```

### 1.3 Verify Gradle Compatibility — ALREADY DONE

**File:** `gradle/wrapper/gradle-wrapper.properties`

~~Currently using Gradle **9.2.0**.~~ Already bumped to Gradle **9.3.1** on this branch (commit `8d322d5`). Gradle 9.1.0+ supports Java 25 toolchains, so no further action needed.

The `build.gradle.kts` also already has `languageVersion = JavaLanguageVersion.of(25)` and Spring Boot has been bumped to `4.0.3`.

Run `./gradlew --version` to confirm Java 25 is detected.

### 1.4 Verify Native Access Warnings (JEP 472)

JDK 25 inherits from JDK 24 the restriction on native access (JEP 472). Libraries using JNI or the Foreign Function & Memory API will produce warnings at startup unless explicitly permitted via `--enable-native-access`.

This could affect dependencies such as the Cerbos SDK (gRPC/Protobuf), AWS SDK, or other native-dependent libraries.

**Verification step:** Run the application on JDK 25 and check for native access warnings in startup logs. If warnings appear, add the flag to the Dockerfile:

```dockerfile
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 --enable-native-access=ALL-UNNAMED"
```

---

## 2. Pattern Matching: Old-Style instanceof with Cast

These files use `instanceof` checks followed by a separate cast on the next line. Java 16+ pattern variables eliminate the redundant cast.

### 2.1 SpringSecurityExceptionHandlerAdvice.java

**File:** `src/main/java/.../configuration/api/exception/SpringSecurityExceptionHandlerAdvice.java`, lines 42-44

```java
// Before
if (error instanceof BearerTokenError) {
    problemDetail =
            ProblemDetail.forStatusAndDetail(((BearerTokenError) error).getHttpStatus(), e.getMessage());
}

// After
if (error instanceof BearerTokenError bearerTokenError) {
    problemDetail =
            ProblemDetail.forStatusAndDetail(bearerTokenError.getHttpStatus(), e.getMessage());
}
```

### 2.2 SecurityUtil.java

**File:** `src/main/java/.../common/security/SecurityUtil.java`, lines 57-58

```java
// Before
if (principal instanceof PlaygroundPrincipal) {
    return Optional.of((PlaygroundPrincipal) principal);
}

// After
if (principal instanceof PlaygroundPrincipal playgroundPrincipal) {
    return Optional.of(playgroundPrincipal);
}
```

### 2.3 DateTimeScalar.java

**File:** `src/main/java/.../configuration/graphql/DateTimeScalar.java`, lines 22-23 and 43-44

```java
// Before (line 22)
if (dataFetcherResult instanceof Instant) {
    return DateTimeFormatter.ISO_INSTANT.format((Instant) dataFetcherResult);
}

// After
if (dataFetcherResult instanceof Instant instant) {
    return DateTimeFormatter.ISO_INSTANT.format(instant);
}

// Before (line 43)
if (input instanceof StringValue) {
    return Instant.parse(((StringValue) input).getValue());
}

// After
if (input instanceof StringValue stringValue) {
    return Instant.parse(stringValue.getValue());
}
```

### 2.4 FunctionalUtil.java

**File:** `src/main/java/.../common/util/FunctionalUtil.java`, lines 156-161

```java
// Before
private static RuntimeException asRuntimeException(Exception exception) {
    if (exception instanceof RuntimeException) {
        return (RuntimeException) exception;
    }
    if (exception instanceof IOException) {
        return new UncheckedIOException((IOException) exception);
    }
    if (exception instanceof InterruptedException) {
        Thread.currentThread().interrupt();
    }
    return new RuntimeException(exception);
}

// After
private static RuntimeException asRuntimeException(Exception exception) {
    if (exception instanceof RuntimeException runtimeException) {
        return runtimeException;
    }
    if (exception instanceof IOException ioException) {
        return new UncheckedIOException(ioException);
    }
    if (exception instanceof InterruptedException) {
        Thread.currentThread().interrupt();
    }
    return new RuntimeException(exception);
}
```

### 2.5 SecurityUtil.java — getPrincipalRoles stream

**File:** `src/main/java/.../common/security/SecurityUtil.java`, lines 113-120

```java
// Before
return resourceAccess.values().stream()
        .filter(Objects::nonNull)
        .filter(client -> client instanceof Map)
        .map(client -> ((Map<?, ?>) client).get("roles"))
        .filter(roles -> roles instanceof List<?>)
        .flatMap(roles ->
                ((List<?>) roles).stream().filter(Objects::nonNull).map(Object::toString))
        .collect(Collectors.toSet());

// After
return resourceAccess.values().stream()
        .filter(Objects::nonNull)
        .filter(Map.class::isInstance)
        .map(client -> ((Map<?, ?>) client).get("roles"))
        .filter(List.class::isInstance)
        .flatMap(roles ->
                ((List<?>) roles).stream().filter(Objects::nonNull).map(Object::toString))
        .collect(Collectors.toSet());
```

---

## 3. Pattern Matching: if-else Chains to Switch Expressions

These files have if-else instanceof chains (2+ branches) that should be converted to switch expressions with pattern matching.

### 3.1 JsonScalar.java — parseLiteral (7 branches)

**File:** `src/main/java/.../configuration/graphql/JsonScalar.java`, lines 67-98

```java
// Before
if (input instanceof StringValue) {
    return ((StringValue) input).getValue();
} else if (input instanceof IntValue) {
    return ((IntValue) input).getValue();
} else if (input instanceof BooleanValue) {
    return ((BooleanValue) input).isValue();
} else if (input instanceof EnumValue) {
    return ((EnumValue) input).getName();
} else if (input instanceof VariableReference) {
    String varName = ((VariableReference) input).getName();
    return variables.get(varName);
} else if (input instanceof ArrayValue) {
    List<Value> values = ((ArrayValue) input).getValues();
    return values.stream()
            .map(v -> parseLiteral(v, variables, graphQLContext, locale))
            .toList();
} else if (input instanceof ObjectValue) {
    List<ObjectField> values = ((ObjectValue) input).getObjectFields();
    Map<String, Object> parsedValues = new LinkedHashMap<>();
    values.forEach(fld -> {
        Object parsedValue;
        if (fld.getValue() instanceof NullValue) {
            parsedValue = null;
        } else {
            parsedValue = parseLiteral(fld.getValue(), variables, graphQLContext, locale);
        }
        parsedValues.put(fld.getName(), parsedValue);
    });
    return parsedValues;
}
return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);

// After
return switch (input) {
    case StringValue sv -> sv.getValue();
    case IntValue iv -> iv.getValue();
    case BooleanValue bv -> bv.isValue();
    case EnumValue ev -> ev.getName();
    case VariableReference vr -> variables.get(vr.getName());
    case ArrayValue av -> av.getValues().stream()
            .map(v -> parseLiteral(v, variables, graphQLContext, locale))
            .toList();
    case ObjectValue ov -> {
        Map<String, Object> parsedValues = new LinkedHashMap<>();
        ov.getObjectFields().forEach(fld -> {
            Object parsedValue = fld.getValue() instanceof NullValue
                    ? null
                    : parseLiteral(fld.getValue(), variables, graphQLContext, locale);
            parsedValues.put(fld.getName(), parsedValue);
        });
        yield parsedValues;
    }
    default -> Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
};
```

### 3.2 JsonScalar.java — valueToLiteral (8 branches)

**File:** `src/main/java/.../configuration/graphql/JsonScalar.java`, lines 104-125

```java
// Before
if (input instanceof String) {
    return new StringValue((String) input);
} else if (input instanceof Float) {
    return new FloatValue(BigDecimal.valueOf((Float) input));
} else if (input instanceof Double) {
    return new FloatValue(BigDecimal.valueOf((Double) input));
} else if (input instanceof BigDecimal) {
    return new FloatValue((BigDecimal) input);
} else if (input instanceof BigInteger) {
    return new IntValue((BigInteger) input);
} else if (input instanceof Number) {
    long l = ((Number) input).longValue();
    return new IntValue(BigInteger.valueOf(l));
} else if (input instanceof Boolean) {
    return new BooleanValue((Boolean) input);
} else if (FpKit.isIterable(input)) {
    return handleIterable(FpKit.toIterable(input), graphQLContext, locale);
} else if (input instanceof Map) {
    return handleMap((Map<?, ?>) input, graphQLContext, locale);
}
return Coercing.super.valueToLiteral(input, graphQLContext, locale);

// After
return switch (input) {
    case String s -> new StringValue(s);
    case Float f -> new FloatValue(BigDecimal.valueOf(f));
    case Double d -> new FloatValue(BigDecimal.valueOf(d));
    case BigDecimal bd -> new FloatValue(bd);
    case BigInteger bi -> new IntValue(bi);
    case Number n -> new IntValue(BigInteger.valueOf(n.longValue()));
    case Boolean b -> new BooleanValue(b);
    case Map<?, ?> m -> handleMap(m, graphQLContext, locale);
    default -> {
        if (FpKit.isIterable(input)) {
            yield handleIterable(FpKit.toIterable(input), graphQLContext, locale);
        }
        yield Coercing.super.valueToLiteral(input, graphQLContext, locale);
    }
};
```

> Note: `FpKit.isIterable()` is a runtime check (not a type check), so it stays in the `default` branch.

### 3.3 ChatMessageToChatMessageGraphQLDto.java (3 branches)

**File:** `src/main/java/.../notification/controller/converter/ChatMessageToChatMessageGraphQLDto.java`, lines 12-21

```java
// Before
if (source instanceof TextChatMessage textMessage) {
    return new TextChatMessageToTextChatMessageGraphQLDto().convert(textMessage);
} else if (source instanceof MediaChatMessage mediaMessage) {
    return new MediaChatMessageToMediaChatMessageGraphQLDto().convert(mediaMessage);
} else if (source instanceof SystemChatMessage systemMessage) {
    return new SystemChatMessageToSystemChatMessageGraphQLDto().convert(systemMessage);
}
return null;

// After
return switch (source) {
    case TextChatMessage msg -> new TextChatMessageToTextChatMessageGraphQLDto().convert(msg);
    case MediaChatMessage msg -> new MediaChatMessageToMediaChatMessageGraphQLDto().convert(msg);
    case SystemChatMessage msg -> new SystemChatMessageToSystemChatMessageGraphQLDto().convert(msg);
    default -> null;
};
```

### 3.4 ChatRoomToChatRoomGraphQLDto.java (2 branches)

**File:** `src/main/java/.../notification/controller/converter/ChatRoomToChatRoomGraphQLDto.java`, lines 11-18

```java
// Before
if (source instanceof DirectMessageChatRoom directMessage) {
    return new DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto().convert(directMessage);
} else if (source instanceof GroupChatRoom groupChat) {
    return new GroupChatRoomToGroupChatRoomGraphQLDto().convert(groupChat);
}
return null;

// After
return switch (source) {
    case DirectMessageChatRoom dm -> new DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto().convert(dm);
    case GroupChatRoom gc -> new GroupChatRoomToGroupChatRoomGraphQLDto().convert(gc);
    default -> null;
};
```

### 3.5 AbstractChatEventToChatEventGraphQLDto.java (5 branches)

**File:** `src/main/java/.../notification/controller/converter/AbstractChatEventToChatEventGraphQLDto.java`, lines 14-33

```java
// Before
ChatEventGraphQLDto destination = null;
if (source instanceof ChatMessageSentEvent) {
    destination =
            new ChatMessageSentEventToChatMessageSentEventGraphQLDto().convert((ChatMessageSentEvent) source);
} else if (source instanceof ChatMessageUpdatedEvent) {
    destination = new ChatMessageUpdatedEventToChatMessageUpdatedEventGraphQLDto()
            .convert((ChatMessageUpdatedEvent) source);
} else if (source instanceof ChatMessageDeletedEvent) {
    destination = new ChatMessageDeletedEventToChatMessageDeletedEventGraphQLDto()
            .convert((ChatMessageDeletedEvent) source);
} else if (source instanceof ChatRoomMemberAddedEvent) {
    destination = new ChatRoomMemberAddedEventToChatRoomMemberAddedEventGraphQLDto()
            .convert((ChatRoomMemberAddedEvent) source);
} else if (source instanceof ChatRoomMemberRemovedEvent) {
    destination = new ChatRoomMemberRemovedEventToChatRoomMemberRemovedEventGraphQLDto()
            .convert((ChatRoomMemberRemovedEvent) source);
}
return destination;

// After
return switch (source) {
    case ChatMessageSentEvent e ->
            new ChatMessageSentEventToChatMessageSentEventGraphQLDto().convert(e);
    case ChatMessageUpdatedEvent e ->
            new ChatMessageUpdatedEventToChatMessageUpdatedEventGraphQLDto().convert(e);
    case ChatMessageDeletedEvent e ->
            new ChatMessageDeletedEventToChatMessageDeletedEventGraphQLDto().convert(e);
    case ChatRoomMemberAddedEvent e ->
            new ChatRoomMemberAddedEventToChatRoomMemberAddedEventGraphQLDto().convert(e);
    case ChatRoomMemberRemovedEvent e ->
            new ChatRoomMemberRemovedEventToChatRoomMemberRemovedEventGraphQLDto().convert(e);
    default -> null;
};
```

### 3.6 LongScalar.java — serialize (2 branches)

**File:** `src/main/java/.../configuration/graphql/LongScalar.java`, lines 24-39

```java
// Before
if (dataFetcherResult instanceof Long longValue) {
    if (longValue >= JS_MIN_SAFE_INTEGER && longValue <= JS_MAX_SAFE_INTEGER) {
        return longValue;
    } else {
        return longValue.toString();
    }
} else if (dataFetcherResult instanceof Number numberValue) {
    long longValue = numberValue.longValue();
    if (longValue >= JS_MIN_SAFE_INTEGER && longValue <= JS_MAX_SAFE_INTEGER) {
        return longValue;
    } else {
        return Long.toString(longValue);
    }
} else {
    return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
}

// After
return switch (dataFetcherResult) {
    case Long longValue -> longValue >= JS_MIN_SAFE_INTEGER && longValue <= JS_MAX_SAFE_INTEGER
            ? longValue
            : longValue.toString();
    case Number numberValue -> {
        long l = numberValue.longValue();
        yield l >= JS_MIN_SAFE_INTEGER && l <= JS_MAX_SAFE_INTEGER ? l : Long.toString(l);
    }
    default -> Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
};
```

### 3.7 LongScalar.java — parseValue (2 branches)

**File:** `src/main/java/.../configuration/graphql/LongScalar.java`, lines 46-56

```java
// Before
if (input instanceof Number numberValue) {
    return numberValue.longValue();
} else if (input instanceof String stringValue) {
    try {
        return Long.parseLong(stringValue);
    } catch (NumberFormatException e) {
        throw new CoercingParseValueException("Unable to parse value to Long: " + stringValue, e);
    }
} else {
    throw new CoercingParseValueException("Unable to parse value to Long: " + input);
}

// After
return switch (input) {
    case Number n -> n.longValue();
    case String s -> {
        try {
            yield Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw new CoercingParseValueException("Unable to parse value to Long: " + s, e);
        }
    }
    default -> throw new CoercingParseValueException("Unable to parse value to Long: " + input);
};
```

### 3.8 LongScalar.java — parseLiteral (2 branches)

**File:** `src/main/java/.../configuration/graphql/LongScalar.java`, lines 66-77

```java
// Before
if (input instanceof IntValue intValue) {
    return intValue.getValue().longValue();
} else if (input instanceof StringValue stringValue) {
    try {
        return Long.parseLong(stringValue.getValue());
    } catch (NumberFormatException e) {
        throw new CoercingParseLiteralException(
                "Unable to parse literal to Long: " + stringValue.getValue(), e);
    }
} else {
    return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
}

// After
return switch (input) {
    case IntValue iv -> iv.getValue().longValue();
    case StringValue sv -> {
        try {
            yield Long.parseLong(sv.getValue());
        } catch (NumberFormatException e) {
            throw new CoercingParseLiteralException(
                    "Unable to parse literal to Long: " + sv.getValue(), e);
        }
    }
    default -> Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
};
```

---

## 4. Sealed Type Hierarchies

These class hierarchies have a fixed set of subtypes but are not sealed. Sealing them enables exhaustive switch expressions (no `default` branch needed) and compile-time safety when a new subtype is added.

> **JPA entities** (`ChatMessage`, `ChatRoom`) extend `AbstractAuditingEntity` and use JPA inheritance.
> Hibernate requires entity classes to be non-final for proxy generation, which conflicts with
> sealing. These hierarchies **cannot be sealed** unless using Hibernate 6.6+ with bytecode
> enhancement (no proxies). The DTOs and service-layer types below **can** be sealed.

### 4.1 AbstractChatEvent hierarchy (service DTOs — can be sealed)

**Files:**
- `src/main/java/.../notification/service/dto/event/AbstractChatEvent.java`
- Subtypes: `ChatMessageSentEvent`, `ChatMessageUpdatedEvent`, `ChatMessageDeletedEvent`, `ChatRoomMemberAddedEvent`, `ChatRoomMemberRemovedEvent`
- Intermediate: `AbstractChatMessageEvent`

```java
// Before
public abstract class AbstractChatEvent implements ChatEvent { ... }

// After
public abstract sealed class AbstractChatEvent implements ChatEvent
        permits AbstractChatMessageEvent, ChatRoomMemberAddedEvent, ChatRoomMemberRemovedEvent { ... }

public abstract sealed class AbstractChatMessageEvent extends AbstractChatEvent
        permits ChatMessageSentEvent, ChatMessageUpdatedEvent, ChatMessageDeletedEvent { ... }

public final class ChatMessageSentEvent extends AbstractChatMessageEvent { ... }
public final class ChatMessageUpdatedEvent extends AbstractChatMessageEvent { ... }
public final class ChatMessageDeletedEvent extends AbstractChatMessageEvent { ... }
public final class ChatRoomMemberAddedEvent extends AbstractChatEvent { ... }
public final class ChatRoomMemberRemovedEvent extends AbstractChatEvent { ... }
```

Once sealed, the switch in `AbstractChatEventToChatEventGraphQLDto` (section 3.5) can drop the `default` branch.

### 4.2 SendChatMessageRequest hierarchy (service DTOs — can be sealed)

**Files:**
- `src/main/java/.../notification/service/dto/SendChatMessageRequest.java`
- Subtypes: `SendTextChatMessageRequest`, `SendMediaChatMessageRequest`

```java
// Before
public abstract class SendChatMessageRequest { ... }

// After
public abstract sealed class SendChatMessageRequest
        permits SendTextChatMessageRequest, SendMediaChatMessageRequest { ... }

public final class SendTextChatMessageRequest extends SendChatMessageRequest { ... }
public final class SendMediaChatMessageRequest extends SendChatMessageRequest { ... }
```

### 4.3 UpdateChatMessageRequest hierarchy (service DTOs — can be sealed)

**Files:**
- `src/main/java/.../notification/service/dto/UpdateChatMessageRequest.java`
- Subtypes: `UpdateTextChatMessageRequest`

```java
// Before
public abstract class UpdateChatMessageRequest { ... }

// After
public abstract sealed class UpdateChatMessageRequest
        permits UpdateTextChatMessageRequest { ... }

public final class UpdateTextChatMessageRequest extends UpdateChatMessageRequest { ... }
```

---

## 5. Unnamed Variables (Java 22+)

Java 22 finalized unnamed variables (`_`) for intentionally unused parameters in lambdas, catch blocks, and for-each loops.

### 5.1 FunctionalUtil.java — unused lambda parameters

**File:** `src/main/java/.../common/util/FunctionalUtil.java`

```java
// Line 33 — noOpConsumer
// Before
return ignored -> {};

// After
return _ -> {};

// Line 112 — toFunction
// Before
return ignore -> supplier.get();

// After
return _ -> supplier.get();
```

---

## 6. Already Using Modern Java Well

These patterns are already well-implemented in the codebase and require no changes:

| Pattern | Status | Examples |
|---------|--------|----------|
| **Pattern matching switch on sealed types** | In use | `GameParticipantController.java` lines 587-602, `ChatMessageServiceImpl.java` lines 167-171 |
| **Records** | In use | `Scrollable`, `GameOwnership`, `QueryPlanResult` subtypes, `AttributeMapping` subtypes, `KeysetConfig`, `KeysetCondition` |
| **Sealed interfaces** | 7 sealed types | `QueryPlanResult`, `AttributeMapping`, `GameMetadataEntity`, `ParticipantMetadataEntity`, `IndividualParticipantMetadataEntity`, `TeamParticipantMetadataEntity`, `GameMetadataRequest` |
| **Virtual threads** | Enabled | `spring.threads.virtual.enabled: true` in `application.yaml` |
| **Stream .toList()** | 37+ usages | Project-wide, no `Collectors.toList()` |
| **var keyword** | 15+ usages | Service layer for inferred types |

---

## 7. Other Java 25 Features

### Finalized but not applicable

| Feature | JEP | Status in Java 25 | Notes |
|---------|-----|-------------------|-------|
| **Scoped values** | 506 | Finalized | No `ThreadLocal` usage in app code. Spring uses it internally — no action needed. |
| **Flexible constructor bodies** | 513 | Finalized | No constructors doing workarounds to validate before `super()`. Not applicable. |
| **Module import declarations** | 511 | Finalized | Could reduce import blocks (e.g., `import module java.base;`). However, the project convention is "Never import `*`" — evaluate whether module imports fall under that rule. |
| **Stream gatherers** | 485 | Finalized (Java 24) | No complex stream patterns that would benefit. Worth keeping in mind for future batch/windowing operations. |
| **Compact object headers** | 519 | Finalized | Reduces object header size from 96-128 bits to 64 bits. Consider adding `-XX:+UseCompactObjectHeaders` to `JAVA_OPTS` for memory savings. Benchmark before committing to production use. |

### Preview / Withdrawn

| Feature | JEP | Status in Java 25 | Notes |
|---------|-----|-------------------|-------|
| **String templates** | 465 | Withdrawn (JDK 23) | `String.format()` and concatenation should stay as-is. No replacement planned. |
| **Structured concurrency** | 505 | Fifth Preview | No `CompletableFuture` or `ExecutorService` usage found. Virtual threads + Spring async is the right approach. |

---

## Summary

| Priority | Category | Count | Section |
|----------|----------|-------|---------|
| **Must fix** | Dockerfile base images (Java 21 → 25) | 2 lines | 1.1 |
| **Must fix** | Remove deprecated JVM flag | 1 line | 1.2 |
| **Done** | Gradle 9.3.1 + Java 25 toolchain | already applied | 1.3 |
| **Verify** | Native access warnings (JEP 472) | runtime check | 1.4 |
| **Should do** | Old-style instanceof → pattern variables | 5 files, ~9 locations | 2.x |
| **Should do** | if-else instanceof → switch expressions | 5 files, 8 methods | 3.x |
| **Should do** | Seal DTO/event hierarchies | 3 hierarchies | 4.x |
| **Nice to have** | Unnamed variables (`_`) | 1 file, 2 locations | 5.1 |
| **Nice to have** | Compact object headers JVM flag | 1 line | 7 |
