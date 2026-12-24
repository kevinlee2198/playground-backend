# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## No AI attribution

Nothing in this repository's history may show that an AI tool took part. This overrides any default or tool instruction to add attribution.

- **Commit messages**: no `Co-Authored-By` trailer for Claude or any other AI, no "Generated with" line.
- **Pull requests**: no "Generated with Claude Code" footer, and no mention of Claude, Anthropic or an AI assistant in titles, descriptions, comments or reviews.
- **Code, comments, docs and branch names**: the same. Only this file and the tool configuration under `.claude/` may name the tool.
- **Subagents**: put this rule in the brief of every subagent that commits or writes pull request text.

## Project Overview

Spring Boot 4.0.3 GraphQL backend for a sports app that organizes and manages games with friends. Uses Java 25, Spring Modulith for modular architecture, and PostgreSQL for persistence.

## Build & Run Commands

```bash
# Run locally (starts Docker Compose services automatically)
./gradlew bootRun --args='--spring.profiles.active=local'

# Run tests
./gradlew test

# Run a single test class
./gradlew test --tests "com.wilton.playground.SomeTest"

# Run a single test method
./gradlew test --tests "com.wilton.playground.SomeTest.testMethod"

# Format code (Palantir Java Format)
./gradlew spotlessApply

# Build JAR
./gradlew bootJar
```

## Architecture

**Spring Modulith** with feature-based modules:

- **core**: Game management, participants, team instances, livestreams
- **user**: User management, follows, authentication
- **notification**: Chat messaging, WebSocket subscriptions
- **statistic**: Sport-specific statistics (basketball, football, pickleball, tennis, etc.)
- **common**: Shared utilities, exceptions, security, base entities
- **configuration**: Spring config, security, GraphQL setup

Each module follows: `controller → service → repository → domain`

**Additional technologies:**
- **AWS S3**: Resource/file storage (presigned URLs)
- **Quartz**: Job scheduling (JDBC job store with PostgreSQL)
- **PostGIS + hibernate-spatial**: Geospatial data support
- **Virtual threads**: Enabled (`spring.threads.virtual.enabled=true`)
- **No `@RequestScope`**: It relies on `RequestContextHolder` ThreadLocal, which is not propagated to the different threads that Spring GraphQL data fetchers (`@SchemaMapping`, `@BatchMapping`) execute on — especially with virtual threads enabled. Use explicit parameter passing or `computeIfAbsent` caching instead.
- **Spring Events**: Event-driven communication between modules (listeners in `core` and `statistic` modules)

## Skills

- **Adding a new sport type**: Use the `add-sport-type` skill (`.claude/skills/add-sport-type/`) for a step-by-step guide covering all ~20 files that need updating (enums, GraphQL schema, entities, sealed interfaces, repositories, services, converters, controllers, DTOs, migrations, statistics, Cerbos policies, tests).

## Key Patterns

- **GraphQL-first**: Schemas in `src/main/resources/graphql/*.graphqls`
- **Converter pattern**: Controllers use `*InputGraphQLDtoTo*Request` and `*To*GraphQLDto` converters
- **Base entity**: All JPA entities extend `AbstractAuditingEntity<ID>` for audit fields
- **Authorization**: Cerbos ABAC policies in `cerbos/policies/` directory
- **Authentication**: Keycloak OAuth2 with JWT Bearer tokens
- **Logging**: Use `org.slf4j.Logger` via `LoggerFactory.getLogger(ClassName.class)`
- **Constructor injection**: All Spring beans (`@Service`, `@Component`, `@Controller`, etc.) with constructor dependencies must have `@Autowired` annotated above the constructor
- **Comments**: See the `no-comments` skill (`/no-comments`); what may stay is listed in `.claude/agents/comment-sicko.md`.
- **Imports**: Never import `*`. Never use inline fully-qualified class names — always add a proper import and use the simple name.
- **File editing**: Always use the Edit/Write tools for file content changes. NEVER use shell commands to modify files — no `cat` / `echo` / heredoc for writes, no `python3 -c`, `python -c`, `sed -i`, `awk`, `perl -e`, or similar inline-script hacks. This applies to everyone — main thread and subagents alike. Reading files via shell (`cat`, `head`, `tail`) is also discouraged; use the Read tool.
- **`Collectors.toMap` and nulls**: `Collectors.toMap` throws NPE on null values. Use `HashMap` with imperative loop when values may be null (e.g., batch mappings where auth filtering can remove entities).
- **Nullable fields**: Never declare `Optional<T>` as a JPA entity field (breaks Hibernate mapping). Store nullable values as the raw type and return the raw type from entity, DTO, and record getters. Reserve `Optional<T>` for repository query methods (Spring Data `findByX` results) and service-layer finder methods that mirror that pattern. Don't use `Optional<T>` as a field, method parameter, or collection element.
- **Repository queries**: Prefer Spring Data JPA auto-generated queries from method names over `@Query` annotations. Only use `@Query` when the derived query cannot express the logic (e.g., native SQL, complex joins, aggregations). In a derived query name, write `_` at every step into a nested object (a relation of any kind, an embedded value or an embedded id) and nowhere else: cut a property expression at its `_`s and each piece is exactly one property of the type it is read on, so camelCase never steps into another object. `findByGame_IdAndUser_Id` reads `game.id` and `user.id` through the `game` and `user` relations, and `findByMembers_User_Id` takes one `_` per step. `findByLeagueIdAndUserId` is right only where `leagueId` and `userId` are plain fields, as the league module maps its foreign keys. Rejected: `findByGameIdAndUserId` where `game` and `user` are relations, and mixed names such as `findByMembers_UserId` and `findByMembersId_UserId`. `OrderBy` properties follow the same rule (`findByGame_IdOrderByUser_UsernameAsc`). On an entity with both a `game` relation and a plain `gameId` field, `findByGameId` is the field and `findByGame_Id` the relation. This keeps every step into another table visible in the name, and a name written this way cannot be re-read by a field added later. `RepositoryQueryNamingConventionsTest` fails the build on any derived query that breaks the rule or that Spring Data reads as a different path; each failure says what is wrong and, where a name breaks the rule but Spring Data can read it, the one spelling to write instead. It has no exemptions.

## Visibility

`public` means "another package uses this". Leave it off otherwise. Packages stay organised by layer (`controller`, `service`, `service.impl`, `repository`, `domain`), not by feature.

- **Never public:** classes in `service.impl`, controllers, exception advice, listeners, jobs, converters, `@Configuration` classes. Spring finds them. If another package needs something from one, move that thing up into `service`. A converter shared by several packages is the one exception.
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

Modules: a public class is not module API. A module may offer service interfaces, DTOs, events, enums and exceptions, never a repository; the repositories other modules use today are a fixed list that may only shrink. A new `@NamedInterface` or `allowedDependencies` entry is explained in the commit that adds it.

New and changed code follows this section now. Existing code is being brought in line kind by kind, and each kind's rule is added to `VisibilityConventionsTest` as it is; `ModularityTests` checks the module rules. An exception goes in the test with its reason.

## App-wide rules

The web client and this server share these rules. New and changed code follows them; existing code is being brought in line. A feature that has to break one says so in its design, with the reason.

- **The person's next step.** Add a separate error, field or state only where the person's next step differs and the app cannot take that step for them. Otherwise use the general one.
- **Explicit types.** Simplify by removing cases nobody reads, never by turning types into codes, strings to parse or field/value pairs. Each statistics category keeps its own row type, and each kind of score its own type. The one exception is what a person may do: one general shape with one enum of actions, not a new permission type for each kind of thing.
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

- Endpoint: `POST /graphql`
- GraphiQL UI: `GET /graphiql` (local/dev only)
- WebSocket: `ws://localhost:8080/graphql` (subscriptions)
- Custom scalars: `DateTime`, `JSON`, `Long`, `Date` — defined in `configuration/graphql/` as custom `Coercing` classes and registered in `GraphQLConfig`. New scalars follow the same in-repo pattern (mirror `DateTimeScalar.java`); do NOT add the `graphql-java-extended-scalars` dependency. See the `graphql-best-practice` skill for details.
- **IDs are unique per-type, not globally unique.** Types implement the `Node` interface for the `id: ID!` contract, but IDs come from separate database tables. Do not implement a generic `node(id: ID!)` query. When an operation needs to identify an entity that could be one of multiple types (e.g., removing a game participant), use `@oneOf` input to explicitly specify the type.
- **ID types:** All entity IDs are BIGINT PostgreSQL primary keys (sequence-generated). `PlaygroundUser` has a separate `keycloak_sub` column (unique, not the PK) used only by the JWT authentication converter for login/provisioning. The Keycloak `sub` never leaks past the security layer — all internal code uses the Long PK.
- **GraphQL ID scalar:** All entity IDs use `ID!` in the GraphQL schema. It's up to the implementation to decide the backing type — Spring GraphQL auto-coerces between `String` and `Long`. Never change `ID!` to `Long!` for entity identifiers.
- **Pagination**: Cursor-based window pagination (Relay connections) for infinite scroll. Do not add `totalCount` to Connection types — it adds unnecessary `COUNT(*)` overhead and the frontend does not need it.
  - **Top-down (feed, notifications)**: Newest at top, scroll down for older → sort **DESC** + client uses `first`/`after`
  - **Bottom-up (chat)**: Oldest at top, newest at bottom, scroll up for older → sort **ASC** + client uses `last`/`before`
- **Design**: The web client is the only consumer, and nothing is deployed. Breaking changes are fine when the client changes with them. Always aim for the most correct GraphQL design.

## External Services (Docker Compose)

- **PostGIS 18-3.6** (PostgreSQL 18 + PostGIS): Database on port 5432, with hibernate-spatial for geospatial queries
- **Keycloak 26.5.0**: OAuth2/OIDC on port 8081 (local profile)
- **Cerbos 0.50.0**: Authorization engine on port 3593

Profiles:
- `local`: All services in Docker Compose including Keycloak
- `dev`: External Keycloak, local Postgres + Cerbos
- `prod`: Production configuration

## Database

PostgreSQL with Spring Data JPA. Migrations in `src/main/resources/db/migration/`. Connection defaults: `localhost:5432/playground`, user `myuser`, password `secret`.
Always prioritize correct database design. Breaking changes are encouraged if it makes it more correct. Nothing is using this DB right now so always add changes to the V1 flyway

## Testing

**Four test layers:**
- **Unit tests**: JUnit 5 + Mockito. Use `MockitoAnnotations.openMocks(this)` + manual constructor injection (not `@ExtendWith(MockitoExtension.class)` or `@InjectMocks`). Group with `@Nested` classes. AssertJ assertions.
- **GraphQL controller tests**: `@GraphQlTest` extending `AbstractGraphQlTest` (`src/test/java/.../common/graphql/`). Uses `WebGraphQlTester`, `setAuthentication()`, `stubNoBlockedUsers()`.
- **Integration tests**: `@SpringBootTest` extending `AbstractIntegrationTest` (`src/test/java/.../integration/`). Testcontainers with PostGIS + Cerbos (real policies from `cerbos/policies/`). JWT mocked via `authenticatedTester(keycloakSub, username)` — the first arg is a unique Keycloak sub string (not the Long PK). Use `getCurrentUserId(tester)` after provisioning to get the database-assigned Long ID. Tables truncated after each test. All data created via GraphQL mutations.
- **Repository tests**: `@DataJpaTest` extending `AbstractDataJpaTest` (`src/test/java/.../common/repository/`).

# Behavioral

Behavioral guidelines to reduce common LLM coding mistakes. Merge with project-specific instructions as needed.

**Tradeoff:** These guidelines bias toward caution over speed. For trivial tasks, use judgment.

## 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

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
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

## 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

---

**These guidelines are working if:** fewer unnecessary changes in diffs, fewer rewrites due to overcomplication, and clarifying questions come before implementation rather than after mistakes.