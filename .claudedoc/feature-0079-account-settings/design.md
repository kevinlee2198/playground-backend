# Account Settings — Design Spec

**Goal:** Add user account settings/preferences to the sports app, covering display preferences, notification controls, privacy settings, and sport preferences.

**Scope:** C's data model (core + notifications + privacy fields) with B's enforcement level (core + notifications enforced, top-level profile visibility enforced, granular privacy fields stored but not yet enforced in resolvers).

---

## Data Model

### New Entity: `UserPreferences`

One-to-one relationship with `PlaygroundUser`. Row created eagerly on user registration with all defaults populated — no null preference columns. Extends `AbstractAuditingEntity<Long>` (BIGINT primary key, not String — consistent with all non-User entities).

### New Enums

| Enum | Values |
|------|--------|
| `MeasurementUnit` | `METRIC`, `IMPERIAL` |
| `EmailDigestFrequency` | `DAILY`, `WEEKLY`, `NEVER` |
| `ProfileVisibility` | `PUBLIC`, `FRIENDS_ONLY`, `PRIVATE` |

### Database Table: `user_preferences`

```sql
CREATE SEQUENCE user_preferences_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE user_preferences (
    id                     BIGINT PRIMARY KEY DEFAULT nextval('user_preferences_seq'),
    user_id                TEXT         NOT NULL,
    measurement_unit       VARCHAR(20)  NOT NULL DEFAULT 'METRIC',
    notifications_enabled  BOOLEAN      NOT NULL DEFAULT TRUE,
    email_digest_frequency VARCHAR(20)  NOT NULL DEFAULT 'WEEKLY',
    profile_visibility     VARCHAR(20)  NOT NULL DEFAULT 'PUBLIC',
    show_online_status     BOOLEAN      NOT NULL DEFAULT TRUE,
    show_game_history      BOOLEAN      NOT NULL DEFAULT TRUE,
    show_statistics        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by             TEXT,
    last_modified_by       TEXT,
    created_date           TIMESTAMPTZ,
    last_modified_date     TIMESTAMPTZ,

    CONSTRAINT user_preferences_user_uq UNIQUE (user_id),
    CONSTRAINT fk_user_preferences_user FOREIGN KEY (user_id) REFERENCES playground_user(id) ON DELETE CASCADE
);

CREATE TABLE user_preferred_sport (
    user_preferences_id BIGINT NOT NULL,
    sport_type          TEXT   NOT NULL,

    PRIMARY KEY (user_preferences_id, sport_type),
    CONSTRAINT fk_user_preferred_sport_prefs FOREIGN KEY (user_preferences_id) REFERENCES user_preferences(id) ON DELETE CASCADE
);
```

Added to the V1 Flyway migration (nothing consumes this DB yet).

**Notes:**
- Uses `nextval('user_preferences_seq')` pattern consistent with all other tables (player, game, etc.)
- Includes `created_by` / `last_modified_by` audit columns from `AbstractAuditingEntity`
- `user_id` is `TEXT` (not `VARCHAR(255)`) matching the `playground_user.id` column type
- Preferred sports use a join table with `@ElementCollection` rather than JSONB — consistent with how enums are stored as `@Enumerated(EnumType.STRING)` throughout the project, avoids a custom `AttributeConverter`

### Defaults

| Setting | Default | Rationale |
|---------|---------|-----------|
| Measurement unit | METRIC | International default |
| Notifications enabled | TRUE | Social app convention |
| Email digest | WEEKLY | Not too noisy |
| Profile visibility | PUBLIC | Social app, opt-out model |
| Show online status | TRUE | Social expectation |
| Show game history | TRUE | Core app feature |
| Show statistics | TRUE | Core app feature |
| Preferred sports | empty | No filtering = see everything |

### Lifecycle

- Created eagerly when a user registers (via Spring Event listener on user-created event)
- All fields have non-null defaults — no null-checking needed anywhere
- Updated via partial update mutation (only changed fields sent)

---

## GraphQL Schema

### New Enums

```graphql
enum MeasurementUnit { METRIC, IMPERIAL }
enum EmailDigestFrequency { DAILY, WEEKLY, NEVER }
enum ProfileVisibility { PUBLIC, FRIENDS_ONLY, PRIVATE }
```

### New Type

```graphql
type UserPreferences implements Node {
  id: ID!
  measurementUnit: MeasurementUnit!
  notificationsEnabled: Boolean!
  emailDigestFrequency: EmailDigestFrequency!
  profileVisibility: ProfileVisibility!
  showOnlineStatus: Boolean!
  showGameHistory: Boolean!
  showStatistics: Boolean!
  preferredSports: [SportType!]!
}
```

The `id` field is the BIGINT primary key (consistent with all non-User entities). `Node` is implemented for the `id: ID!` contract per project convention.

### Query (nested on CurrentUser)

```graphql
extend type CurrentUser {
  preferences: UserPreferences!
}
```

Only the authenticated user can access their own preferences. Not exposed on the public `User` type.

### Mutation

```graphql
input UpdateUserPreferencesInput {
  measurementUnit: MeasurementUnit
  notificationsEnabled: Boolean
  emailDigestFrequency: EmailDigestFrequency
  profileVisibility: ProfileVisibility
  showOnlineStatus: Boolean
  showGameHistory: Boolean
  showStatistics: Boolean
  preferredSports: [SportType!]
}

type UpdateUserPreferencesResponse {
  preferences: UserPreferences!
}

union UpdateUserPreferencesResult = UpdateUserPreferencesResponse

extend type Mutation {
  updateUserPreferences(input: UpdateUserPreferencesInput!): UpdateUserPreferencesResult!
}
```

All input fields nullable — client sends only changed fields (partial update pattern). Mutation returns a result union type consistent with all other mutations in the project (e.g., `UpdateUserResult`, `CreateGameResult`).

---

## Backend Architecture

### New Files (user module)

```
user/
├── domain/
│   ├── UserPreferences.java              (JPA entity, extends AbstractAuditingEntity)
│   ├── MeasurementUnit.java              (enum)
│   ├── EmailDigestFrequency.java         (enum)
│   └── ProfileVisibility.java            (enum)
├── repository/
│   └── UserPreferencesRepository.java    (Spring Data JPA)
├── service/
│   ├── UserPreferencesService.java       (CRUD, event listener for creation)
│   └── dto/
│       └── UpdateUserPreferencesRequest.java  (service-layer request record)
├── controller/
│   ├── UserPreferencesController.java    (GraphQL controller)
│   ├── dto/
│   │   ├── UserPreferencesGraphQLDto.java
│   │   ├── UpdateUserPreferencesInputGraphQLDto.java
│   │   └── UpdateUserPreferencesResponseGraphQLDto.java
│   └── converter/
│       ├── UserPreferencesToUserPreferencesGraphQLDtoConverter.java
│       └── UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequestConverter.java
```

**Note:** Converters live under `controller/converter/` and service request DTOs live under `service/dto/`, matching existing project structure (e.g., `UpdateUserRequest` at `user/service/dto/`, converters at `user/controller/converter/`).

### New Authorization File

```
cerbos/policies/user_preferences.yaml
```

Simple self-owned resource policy: only the authenticated user can read or update their own preferences. Follows the pattern of existing Cerbos policies.

### Modified Files

| File | Change |
|------|--------|
| `PlaygroundUser.java` | Add `@OneToOne(mappedBy)` to `UserPreferences` |
| `user.graphqls` or new `user-preferences.graphqls` | Add enums, types, mutation |
| `CurrentUserGraphQLDto.java` | Add `preferences` field |
| `V1__initial_schema.sql` | Add sequence, `user_preferences` table, `user_preferred_sport` join table |

### Key Behaviors

- **Creation:** `UserPreferencesService` listens for existing user-created Spring Event, creates row with all defaults
- **Updates:** Partial update — only non-null input fields overwrite existing values
- **Query:** `@SchemaMapping` on `CurrentUser` resolves `preferences` via `UserPreferencesRepository.findByUserId()`
- **Preferred sports:** Stored in `user_preferred_sport` join table, mapped with `@ElementCollection` + `@Enumerated(EnumType.STRING)` — no custom converter needed

### Profile Visibility Enforcement (top-level only)

When resolving a public `User` type for a viewer, the resolver loads the target user's `UserPreferences` via `UserPreferencesRepository.findByUserId(targetUserId)`:
- `PUBLIC` → return all fields
- `FRIENDS_ONLY` → check if viewer follows the target user (via existing `FollowRepository`); if not, restrict fields
- `PRIVATE` → restrict fields for non-self viewers

**Affected resolvers:** The `@SchemaMapping` methods in the existing user controller that resolve `User` fields for non-self viewers. Specifically, any field resolver on the `User` type that returns profile data (display name, biography, player stats) will check visibility before returning data. The `UserPreferences` for the target user is fetched once and passed through the resolver chain via method parameters (not `@RequestScope`).

Granular enforcement (game history, stats, online status) is deferred to a follow-up — the boolean fields are stored but not checked in resolvers yet.

### Measurement Unit Handling

- Backend always stores height/weight in metric (cm, kg)
- Frontend reads `measurementUnit` preference and handles conversion for display and input
- No backend conversion logic needed

---

## Frontend Architecture

### Settings Pages

```
/[locale]/settings/
├── layout.tsx          (settings shell with sidebar navigation)
├── display/
│   └── page.tsx        (theme, language)
├── games/
│   └── page.tsx        (measurement units, preferred sports)
├── notifications/
│   └── page.tsx        (notifications toggle, email digest frequency)
├── privacy/
│   └── page.tsx        (profile visibility, show online/history/stats toggles)
└── blocked-users/
    └── page.tsx        (existing, moved into new nav structure)
```

### Component Mapping

| Setting | Component | Notes |
|---------|-----------|-------|
| Theme | `FormSelectField` (Light/Dark/System) | Client-side via `next-themes`, no backend |
| Language | `FormSelectField` (English/Deutsch) | Updates locale on `PlaygroundUser` |
| Measurement units | `FormSelectField` (Metric/Imperial) | |
| Preferred sports | `FormComboboxField` (multi-select) | From SportType enum |
| Notifications toggle | `FormSwitchField` | |
| Email digest | `FormSelectField` (Daily/Weekly/Never) | |
| Profile visibility | `FormSelectField` (Public/Friends Only/Private) | |
| Show online/history/stats | `FormSwitchField` each | |

### Form Pattern

1. Fetch `currentUser.preferences` via GraphQL query
2. Render form with TanStack React Form + existing field components
3. On submit → server action calls `updateUserPreferences` mutation with only changed fields
4. Toast feedback via Sonner

### Unit Conversion

Frontend handles metric <-> imperial conversion for display and input. Backend always stores metric.

---

## Testing Strategy

### Unit Tests (JUnit 5 + Mockito)

- `UserPreferencesServiceTest` — getByUserId, create on event, partial update
- Use `MockitoAnnotations.openMocks(this)` + manual constructor injection per project conventions

### GraphQL Controller Tests (@GraphQlTest)

- `UserPreferencesControllerTest` extending `AbstractGraphQlTest`
- Test `currentUser.preferences` nested resolver
- Test `updateUserPreferences` mutation (partial updates)
- Test unauthorized access

### Repository Tests (@DataJpaTest)

- `UserPreferencesRepositoryTest` extending `AbstractDataJpaTest`
- CRUD operations, FK constraint, `@ElementCollection` preferred sports

### Integration Tests (@SpringBootTest)

- End-to-end: create user → preferences auto-created → query → update → verify
- Profile visibility enforcement: private user not visible to non-followers

---

## What Is NOT In Scope

- Granular privacy enforcement in resolvers (game history, stats, online status filtering)
- Timezone field (can be added later to the same entity)
- Notification event publishing (email subscription management)
- Feed filtering by preferred sports
- Settings audit log
- Data export / account deletion
- Connected accounts

These are natural follow-ups that the `UserPreferences` entity design supports without architectural changes.
