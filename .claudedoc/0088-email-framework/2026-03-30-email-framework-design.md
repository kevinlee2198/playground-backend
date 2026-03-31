# Email Framework Design

## Summary

Add an email sending framework to the notification module, parallel to the existing in-app notification system. Uses Spring Mail (`JavaMailSender`) for SMTP delivery and Thymeleaf for HTML template rendering. The framework is opt-in per event — publishing sites explicitly decide whether to send an email via a separate `EmailPublisher` interface, independent of in-app notifications.

This spec covers the framework only. No specific email triggers are wired up — those will be added incrementally as needed.

## Design Decisions

| Decision | Choice | Rationale |
|---|---|---|
| Email provider | Spring Mail (SMTP) | Provider-agnostic; `spring-boot-starter-mail` already in build.gradle.kts. Can point at SES, Mailgun, or any SMTP relay. |
| Template engine | Thymeleaf | Already a project dependency. First-class Spring Boot support for email rendering. |
| Relationship to in-app notifications | Fully independent | Separate `EmailPublisher` interface, not coupled to `NotificationPublisher`. Services make two explicit calls when both channels are desired. |
| Delivery model | Async event listener | `@ApplicationModuleListener` is `@Transactional` by default. SMTP calls are slow I/O that would hold the transaction open. The email listener runs asynchronously outside the publishing transaction to avoid this. |
| Retry/queue | None for now | Failures are logged and lost. Future: message broker (RabbitMQ/SQS) for both email and in-app notifications with retry/dead-letter. |
| User email preferences | Not included | Future concern — opt-out, frequency controls, etc. will be a separate feature. |
| GraphQL API | None | Emails are fire-and-forget. No query/mutation/subscription endpoints. |
| Local dev email | Mailpit in Docker Compose | Catches all outbound email with a web UI for inspection. No real emails sent locally. |
| Subject lines | Thymeleaf inline expressions | Subjects are Thymeleaf templates rendered with the same engine and variables as the body. Allows personalization (e.g., `"[[${inviterName}]] invited you to [[${gameName}]]"`) with no new mechanism. |
| `EmailTemplate` placement | `notification/service/dto/` | Unlike `NotificationTemplate` (a pure fieldless enum in `common/`), `EmailTemplate` carries rendering details (subject expression, template path) that are specific to the notification module's email infrastructure. |
| Config binding | `@ConfigurationProperties` class | `PlaygroundEmailProperties` binds `playground.email.*` properties with type safety and validation. |

## Architecture

Mirrors the in-app notification flow:

```
Publishing site (any module)
    ↓
EmailPublisher.publish(SendEmailRequest)
    ↓
EmailPublisherImpl → ApplicationEventPublisher.publishEvent(SendEmailApplicationEvent)
    ↓
EmailEventListener (@ApplicationModuleListener, async)
    ↓
EmailService.send(SendEmailRequest)
    ↓
Thymeleaf renders subject + HTML body from template + variables
    ↓
JavaMailSender sends MimeMessage via SMTP
```

## Components

### `EmailTemplate` enum

**File**: `notification/service/dto/EmailTemplate.java`

```java
public enum EmailTemplate {
    // Templates added here as email triggers are wired up.
    // Each value maps to a Thymeleaf template file in templates/email/.
    ;

    private final String subjectExpression;
    private final String templateName;
}
```

| Field | Type | Description |
|---|---|---|
| `subjectExpression` | `String` | Thymeleaf inline expression for the subject line, rendered with the same template variables as the body (e.g., `"[[${inviterName}]] invited you to [[${gameName}]]"`) |
| `templateName` | `String` | Path to Thymeleaf HTML template file relative to `templates/email/` (e.g., `"game-invitation"` resolves to `templates/email/game-invitation.html`) |

Constructor + getters. The enum starts empty — values are added as specific email triggers are implemented.

### `SendEmailRequest`

**File**: `notification/service/dto/SendEmailRequest.java`

Builder-pattern DTO, mirrors `CreateNotificationRequest`.

| Field | Type | Description |
|---|---|---|
| `recipientEmail` | `String` | Recipient email address |
| `template` | `EmailTemplate` | Which email template to render |
| `templateVariables` | `Map<String, Object>` | Variables passed to Thymeleaf context for both subject and body rendering |

### `EmailPublisher` interface

**File**: `notification/service/EmailPublisher.java`

```java
public interface EmailPublisher {
    void publish(SendEmailRequest request);
    void publish(List<SendEmailRequest> requests);
}
```

Mirrors `NotificationPublisher`. Other modules depend on this interface only. Must be in the `notification.service` `@NamedInterface` package for cross-module visibility.

### `SendEmailApplicationEvent`

**File**: `notification/service/impl/SendEmailApplicationEvent.java`

```java
record SendEmailApplicationEvent(List<SendEmailRequest> requests) {}
```

Package-private Spring application event record, matching `CreateNotificationApplicationEvent`'s visibility. Internal to `notification.service.impl` — only the publisher and listener see it.

### `EmailPublisherImpl`

**File**: `notification/service/impl/EmailPublisherImpl.java`

- Injects `ApplicationEventPublisher`
- `publish(request)` wraps in `SendEmailApplicationEvent` and publishes
- `publish(requests)` same, batch

### `EmailEventListener`

**File**: `notification/service/impl/EmailEventListener.java`

- `@ApplicationModuleListener` on `SendEmailApplicationEvent`
- **Async**: runs outside the publishing transaction to avoid holding a DB transaction open during SMTP I/O
- Iterates over requests, calls `EmailService.send()` for each
- Catches and logs send failures per-email (one failure doesn't block the batch)

### `EmailService` / `EmailServiceImpl`

**File**: `notification/service/EmailService.java`, `notification/service/impl/EmailServiceImpl.java`

Interface:
```java
public interface EmailService {
    void send(SendEmailRequest request);
}
```

Implementation:
- Injects `JavaMailSender`, `SpringTemplateEngine`, and `PlaygroundEmailProperties`
- Creates Thymeleaf `Context` from `request.templateVariables()`
- Renders subject: `templateEngine.process(template.getSubjectExpression(), context)` using Thymeleaf's string template mode
- Renders HTML body: `templateEngine.process("email/" + template.getTemplateName(), context)`
- Builds `MimeMessage` with:
  - `To`: `request.recipientEmail()`
  - `From`: `playgroundEmailProperties.fromAddress()`
  - `Subject`: rendered subject string
  - HTML body from Thymeleaf render
- Sends via `javaMailSender.send(message)`

### `PlaygroundEmailProperties`

**File**: `configuration/PlaygroundEmailProperties.java`

```java
@ConfigurationProperties(prefix = "playground.email")
public record PlaygroundEmailProperties(String fromAddress) {}
```

Binds `playground.email.from-address` with type safety. Enabled via `@EnableConfigurationProperties` or `@ConfigurationPropertiesScan`.

### Thymeleaf Templates

**Directory**: `src/main/resources/templates/email/`

- `base-layout.html` — shared fragment with consistent email structure (header, footer, styling). Individual templates include this via Thymeleaf fragment mechanism (`th:replace`).
- One `.html` file per `EmailTemplate` enum value (none yet since enum starts empty)

### Configuration

**`application.yml`** (or profile-specific):
```yaml
spring:
  mail:
    host: localhost
    port: 1025  # Mailpit default

playground:
  email:
    from-address: "noreply@playground.app"
```

Profile overrides:
- `local`: points at Mailpit (Docker Compose)
- `dev`/`prod`: real SMTP host, port, credentials

### Docker Compose — Mailpit

Add Mailpit service for local email catching:

```yaml
mailpit:
  image: axllent/mailpit:latest
  ports:
    - "1025:1025"   # SMTP
    - "8025:8025"   # Web UI
```

Accessible at `http://localhost:8025` to inspect sent emails during local development.

## What's NOT included

- **No specific email triggers** — the enum starts empty; individual wiring is separate work
- **No user email preferences** — no opt-out, frequency controls, or unsubscribe. Future feature.
- **No retry** — failures logged and lost. Future: message broker for both channels.
- **No GraphQL API** — emails are not queryable
- **No email tracking** — no open/click tracking, delivery status persistence
