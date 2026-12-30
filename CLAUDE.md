# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## No AI attribution

Nothing in this repository's history may show that an AI tool took part. This overrides any default or tool instruction to add attribution.

- **Commit messages**: no `Co-Authored-By` trailer for Claude or any other AI, no "Generated with" line.
- **Pull requests**: no "Generated with Claude Code" footer, and no mention of Claude, Anthropic or an AI assistant in titles, descriptions, comments or reviews.
- **Code, comments, docs and branch names**: the same. Only this file and the tool configuration under `.claude/` may name the tool.
- **Subagents**: put this rule in the brief of every subagent that commits or writes pull request text.

## Project Overview

Spring Boot 4.2 GraphQL backend for a sports app that organizes and manages games with friends. Java 25, Spring Modulith, PostgreSQL.

## Build & Run Commands

```bash
# Run locally (starts Docker Compose services automatically)
./gradlew bootRun --args='--spring.profiles.active=local'

# Run tests (the integration and repository tests need Docker)
./gradlew test

# Run a single test class
./gradlew test --tests "com.wilton.playground.SomeTest"

# Run a single test method
./gradlew test --tests "com.wilton.playground.SomeTest.testMethod"

# Run the tests that hold conventions, after a change to the schema, the policies, the migration, or a class added, renamed or deleted (needs Docker)
./gradlew conventionsTest

# Format code (Palantir Java Format; every compile runs it too)
./gradlew spotlessApply
```

Profiles:
- `local`: everything in Docker Compose, Keycloak included
- `dev`: Keycloak from outside, Postgres and Cerbos in Docker Compose

## Architecture

**Spring Modulith** with feature-based modules:

- **core**: Games, their sides, athletes and results, game invitations, game media
- **user**: Users, follows, blocks, preferences
- **league**: Leagues, seasons, groups, organizations, invite links, calendar feeds
- **notification**: Chat, notifications, WebSocket subscriptions
- **statistic**: Sport-specific statistics
- **resource**: Uploaded files (AWS S3, presigned URLs)
- **report**: Reports of a person, a game, a message or a picture, with the copy of what was reported
- **common**: Shared utilities, exceptions, security, base entities
- **configuration**: Spring config, security, GraphQL setup

## Key Patterns

- **Adding a sport**: use the `add-sport-type` skill (`.claude/skills/add-sport-type/`).
- **Authorization**: Cerbos policies in `cerbos/policies/`. Who may do what is described in `docs/authorization.md`, which does not yet cover managing leagues, groups and organizations.
- **No `@RequestScope`**: GraphQL data fetchers run on other threads than the request, so its ThreadLocal is empty there. Pass parameters, or cache with `computeIfAbsent`.
- **Base entity**: JPA entities extend `AbstractAuditingEntity<ID>`, or `AbstractTimestampEntity<ID>` where the row does not keep who wrote it
- **Constructor injection**: every Spring bean with constructor dependencies has `@Autowired` above the constructor
- **Comments**: only what `.claude/agents/comment-sicko.md` lets stay. The `no-comments` skill (`/no-comments`) removes the rest.
- **Imports**: never `*`, and never a fully-qualified class name inline: import it and use the simple name.
- **File editing**: change files only with the Edit and Write tools, never through the shell: no `cat`, `echo` or heredoc writes, no `python -c`, `sed -i`, `awk`, `perl -e` or similar. This applies to subagents too. Read files with the Read tool.
- **`Collectors.toMap`** throws on a null value. Fill a `HashMap` in a loop when a value may be null, as in a batch mapping where authorization removes entities.
- **Nullable values** are stored and returned as the raw type. `Optional<T>` is only the return type of finder methods in repositories and services, never a field, a getter's type, a parameter or a collection element. Keep a null-or-empty guard you find, even where the value looks as if it could never be null: the type does not say whether it can, and the code uses no nullness annotations (`@Nullable`, `@NonNull` and the like) to say so.
- **Logs and error messages** are read by people who may not see the data itself. Keep out of them what lets someone in or says who or where a person is: tokens, keys, URLs, file names, names, email addresses, locations, Keycloak ids. The app's own ids may be logged, but do not go into a message sent to the client.
- **Repository queries**: prefer a query derived from the method name; use `@Query` only for what a name cannot express. In a derived name write `_` at every step into a nested object and nowhere else: `findByGame_IdAndUser_Id` through the relations `game` and `user`, but `findByLeagueIdAndUserId` where both are plain fields. `OrderBy` follows the same rule. `RepositoryQueryNamingConventionsTest` fails the build otherwise and names the right spelling.

## Visibility

`public` means "another package uses this". Leave it off otherwise. Packages stay organised by layer (`controller`, `service`, `service.impl`, `repository`, `domain`), not by feature.

- **Never public:** classes in `service.impl`, controllers, exception advice, listeners, `@Configuration` classes. Spring finds them. If another package needs something from one, move that thing up into `service`. A converter or job that a configuration class names is `public`.
- **Public when another package names them:** service interfaces, repositories, entities, DTOs, events, enums, exceptions.
- **Used by one class:** a `private` nested type.
- **Constructors** have the visibility of their class. JPA entities have a `protected` no-argument constructor.
- **Methods Spring calls or intercepts** (`@PreAuthorize`, `@Transactional`, GraphQL mappings, listeners) are `public`, never `private` or `final`: on a `private` or `final` method Spring skips the security check and the transaction without an error.
- **Other methods** are `private` unless another class calls them. Never widen a method for a test: test through the public method, or extract a package-private class with its own test.
- **Instance fields** are `private`; `protected final` is allowed in an abstract base class.
- **`final`** goes on utility classes (with a private constructor), never on Spring beans or entities.
- **DTOs, events and requests** are records unless they need inheritance or an "absent or null" field.
- **Test classes** are package-private. A test in another package uses the interface, not the implementation.

Layers: controllers, listeners and jobs call services; services call repositories. A service never uses a type from `controller`. The domain uses neither.

Modules: a public class is not module API. A module may offer service interfaces, DTOs, events, enums and exceptions, never a repository; the uses other modules make of repositories today may only shrink. A new `@NamedInterface` or `allowedDependencies` entry is explained in the commit that adds it.

New and changed code follows this section. Existing code is brought in line kind by kind, and each kind's rule is then added to `VisibilityConventionsTest`; an exception goes in the test with its reason. `ModularityTests` checks the module rules.

## Shared tools

Say a thing the way the code already says it. Two spellings of one check make a reader wonder whether they differ, and a helper nobody finds gets written twice. Before you write a helper or a check by hand, ask whether the project or its libraries already have a name for it: look at how the neighbouring code does it, and in `common`. When you build something others will need, make it hard to miss: put it where they will look, move the existing callers onto it, and let the compiler or a convention test refuse the hand-written form with a message that names it.

The same holds outside the project. When a maintained, widely used tool or library already does what you are about to build, use it: it has met cases ours has not. Building our own needs a reason strong enough to put in front of the owner first, such as that nothing existing does the job, or that what exists cannot be run safely.

## App-wide rules

The web client and this server share these rules. New and changed code follows them; existing code is being brought in line. A feature that has to break one says so in its design, with the reason.

- **The person's next step.** Add a separate error, field or state only where the person's next step differs and the app cannot take that step for them. Otherwise use the general one.
- **Explicit or general.** A type should be as specific as the things it describes really are, and no more. Where the product gives a thing a meaning of its own, and people look for it, count it or compare it by that meaning, give it a type of its own: each statistics category has its own row type and each kind of score its own type, so the schema, the compiler and a query can say when it is wrong. Where many things are one idea whatever they are about, one general shape is the better design, and a type for each case would only be copies to keep in step: what a person may do is one shape, `can(action)` on the thing itself, with one list of actions for each kind of thing, and not allowed, gone, full and archived are one refusal. To choose, ask what the reader does next, whether a person, the client or our own code: keep cases apart where that differs, make them one where it does not. If you cannot tell, take the simpler shape; one type is easier to split when a reader needs the difference than copies are to merge. In both directions, never make a reader guess or parse: no codes, strings to split or field/value pairs where a type could say it.
- **Nothing without a reader.** Add a mutation, field, setting, event or notification kind together with the screen that uses it, and remove what your change leaves unread. The league, group and organization modules were built before their screens and stay until those are designed.

**Mutations**

- **Refusals.** A refusal is a named exception and a member of the mutation's result union. `IllegalStateException` and `IllegalArgumentException` mean a bug of ours, because the app answers them with "try again".
- **Error types.** Add one only if a screen shows something different for it or needs data it carries. The app never shows or reads `message`, so put nothing there that it needs.
- **Already so is a success.** Unfollowing someone you don't follow, or joining a team you are in, succeeds. Deleting something that is gone is refused.
- **Creating something** takes a `requestId`, and a repeat returns the first result, as `logGame` does.
- **Several people at once.** The answer says who was left out. Never drop someone silently.
- **Two people at once.** The last save wins. Add no `expectedVersion` input and no conflict error. Counted numbers can be changed by an amount, so that two people counting both count. When something runs out, such as a place in a team, a lock or a constraint decides, and the other person is refused.

**Reads and events**

- **Live events** carry the current state of what changed, worked out for the person who receives it, so the page can replace what it shows without another request.
- **Hidden and missing look the same.** Never reveal that something exists to a person who may not see it.
- **Lists.** Filter in the query, before the page is cut, so that a filtered list can always load its next page. Where a screen shows a count, give it a field of its own, like `followerCount`.
- **Permissions.** What the page is told and what the action checks come from the same rule. The action always checks again.
- **Scores.** A score nobody entered is null, never 0–0. Ties are allowed in every sport.

**Tests.** Test a behaviour once, at the lowest layer that can see it. Who may see or do something is also tested through the whole server.

## GraphQL

- **Schema first**: `src/main/resources/graphql/**/*.graphqls`. The web client is the only consumer, and nothing is deployed: choose the most correct design; breaking changes are fine when the client changes with them.
- **Entity IDs** are `ID!` in the schema, never `Long!`, and `Long` in the code. They are unique per type, not globally: add no `node(id: ID!)` query, and use a `@oneOf` input where an operation could mean one of several types.
- **Keycloak's `sub`** (`PlaygroundUser.keycloakSub`) stays in the security layer, which finds the account by it. All other code uses the Long id.
- **Signed in or not**: a visitor's principal is null, over HTTP and over a socket; ask `principal == null`. A field that a visitor can reach takes it with `@ContextValue(required = false)` and has to work without it. Pass the null on to a permission check, which asks about a visitor; never make up a person for it.
- **Custom scalars** follow `DateTimeScalar.java` in `configuration/graphql/`; do not add the `graphql-java-extended-scalars` dependency.
- **Pagination**: Relay connections, never with `totalCount`. Newest at the top (feed, notifications): sort **DESC**, the client uses `first`/`after`. Newest at the bottom (chat): sort **ASC**, the client uses `last`/`before`.

## Database

All schema changes go into `src/main/resources/db/migration/V1__initial_schema.sql`: nothing uses this database yet. Choose the most correct design, even if it breaks what is there. A new sequence goes into the block at the top of that file, where all the others are created.

## Testing

- **Unit tests**: JUnit, Mockito and AssertJ. Use `MockitoAnnotations.openMocks(this)` and call the constructor yourself, not `@ExtendWith(MockitoExtension.class)` or `@InjectMocks`. Group with `@Nested` classes.
- **GraphQL controller tests**: `@GraphQlTest`, extending `AbstractGraphQlTest` (`src/test/java/.../common/graphql/`), with its `setAuthentication()` and `stubNoBlockedUsers()`.
- **Integration tests** extend `AbstractIntegrationTest` (`src/test/java/.../integration/`): the whole server, with PostGIS and Cerbos in containers and the real policies. Sign in with `authenticatedTester(keycloakSub, username)`; the first argument is any unique string, not the person's id, which `getCurrentUserId(tester)` returns. Create data through GraphQL mutations; use a repository or SQL only for a state no mutation can create.
- **Repository tests** extend `AbstractDataJpaTest` (`src/test/java/.../common/repository/`).

## Review

In multi-task work, each task is reviewed (`pr-review-toolkit:code-reviewer`) and its findings fixed before the next task starts and before anything is merged. A branch may be pushed and opened as a draft pull request as soon as it is built, so that the full suite runs while the review does. A task that changes more than about 150 lines outside tests is simplified first (`pr-review-toolkit:code-simplifier`); a deletion, a change to tests only or a small fix is not. A branch of several tasks gets a simplifier and a review of the whole branch before it is merged.

# Behavioral

**Tradeoff:** These guidelines bias toward caution over speed. For trivial tasks, use judgment.

## 1. Think Before Coding

Before implementing:

- State the assumptions you made, and say so when a simpler approach exists.
- Ask when different readings would lead to materially different work and the code can't settle it. Otherwise take the conventional option, mention it, and keep going.

## 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

## 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" or refactor adjacent code, comments, or formatting that isn't broken.
- Match existing style, even if you'd do it differently.
- Remove imports/variables/functions that YOUR changes made unused. Mention older dead code - don't delete it.

The test: Every changed line should trace directly to the user's request.

## 4. Tests First

For a bug, write a test that reproduces it before fixing it. For a refactor, run the affected tests before and after.
