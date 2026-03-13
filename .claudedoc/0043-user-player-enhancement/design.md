# 0043 — User/Player Domain Separation

## Problem

`Player` duplicates identity fields (`firstName`, `lastName`) that already exist on `User`, and owns `biography` — a social concept that belongs on `User`. This creates:

- **Data inconsistency risk**: Two sources of truth for name.
- **Wrong domain boundary**: Non-players (spectators, organizers, league admins) cannot have a biography.
- **Redundant blocked-user redaction**: Both `Player.firstName`/`lastName` and `Player.user` must be independently nulled for blocked viewers.

## Design

### Summary

1. Remove `firstName`, `lastName`, `biography` from `Player`.
2. Add `biography` to `User` / `CurrentUser`.
3. Add `updateUser` mutation for the current user to update their own profile fields (`biography`, `displayName`).
4. Simplify blocked-user redaction — fewer fields to redact on `Player`, identity hidden via `Player.user` returning `null`.

### GraphQL Schema Changes

**player.graphqls** — Remove `firstName`, `lastName`, `biography` from `Player` type and all input types:

```graphql
type Player implements Node {
    id: ID!
    age: Int
    height: Float
    weight: Float
    """Null when the viewer has a blocking relationship with this player's user."""
    user: User
}

"""
All fields are optional — the player's identity comes from the linked User.
"""
input CreatePlayerInput {
    age: Int
    height: Float
    weight: Float
}

input UpdatePlayerInput {
    id: ID!
    age: Int
    height: Float
    weight: Float
}
```

**user.graphqls** — Add `biography` to `User` and `CurrentUser`, add `updateUser` mutation:

```graphql
type User implements Node {
    id: ID!
    username: String!
    firstName: String!
    lastName: String!
    displayName: String!
    biography: String
    player: Player
    friendship: Friendship
    profilePicture: Resource
}

type CurrentUser implements Node {
    id: ID!
    username: String!
    firstName: String!
    lastName: String!
    displayName: String!
    biography: String
    email: String!
    player: Player
    profilePicture: Resource
}
```

**schema.graphqls** — Add `updateUser` mutation and query:

```graphql
# In Query type (no change, me already returns CurrentUser)

# In Mutation type, add:
"""
Update the current user's profile.
"""
updateUser(input: UpdateUserInput!): UpdateUserResult!
```

**user.graphqls** — Add input/response types:

```graphql
"""
Update the current user's profile fields.
Fields not specified will not be updated.
"""
input UpdateUserInput {
    """
    Omit to leave unchanged. Setting to null will clear the biography.
    """
    biography: String
    """
    Omit to leave unchanged. Cannot be set to null.
    """
    displayName: String
}

type UpdateUserResponse {
    user: CurrentUser!
}

union UpdateUserResult = UpdateUserResponse
```

The union has a single member for now, but follows the project's established error-union pattern and allows adding error types later without breaking the schema.

### Database Changes (V1 migration)

**Remove from `player` table:**
- `first_name` column
- `last_name` column
- `biography` column

**Add to `playground_user` table:**
- `biography TEXT` column

### JPA Entity Changes

**Player.java** — Remove:
- `firstName` field + getter/setter + `@NotBlank` annotation
- `lastName` field + getter/setter + `@NotBlank` annotation
- `biography` field + getter/setter

**PlaygroundUser.java** — Add:
- `biography` field + getter/setter (`@Column(name = "biography")`)

### GraphQL DTO Changes

**PlayerGraphQLDto.java** — Remove `firstName`, `lastName`, `biography` fields + getters/setters. Simplify `withFieldsRedacted()` (already only copies `id`).

**UserGraphQLDto.java** — Add `biography` field + getter/setter.

**CurrentUserGraphQLDto.java** — Inherits `biography` from `UserGraphQLDto`, no changes needed.

**CreatePlayerInputGraphQLDto** — Remove `firstName`, `lastName`, `biography` parameters.

**UpdatePlayerInputGraphQLDto** — Remove `firstName`, `lastName`, `biography` parameters.

**New: UpdateUserInputGraphQLDto** — Record with `ArgumentValue<String> biography` and `ArgumentValue<String> displayName`.

### Service DTO Changes

**CreatePlayerRequest.java** — Remove `firstName`, `lastName`, `biography` fields + getters/setters.

**UpdatePlayerRequest.java** — Remove `firstName`, `lastName`, `biography` fields + getters/setters.

**New: UpdateUserRequest.java** — Add fields for `biography` (ArgumentValue) and `displayName` (ArgumentValue).

### Converter Changes

**PlayerToPlayerGraphQLDto.java** — Remove lines setting `firstName`, `lastName`, `biography`.

**CreatePlayerInputGraphQLDtoToCreatePlayerRequest.java** — Remove lines mapping `firstName`, `lastName`, `biography`.

**UpdatePlayerInputGraphQLDtoToUpdatePlayerRequest.java** — Remove lines mapping `firstName`, `lastName`, `biography`.

**PlaygroundUserToUserGraphQLDto.java** — Add line: `destination.setBiography(source.getBiography())`.

**New: UpdateUserInputGraphQLDtoToUpdateUserRequest.java** — Maps the GraphQL input to the service request.

### Service Changes

**PlayerServiceImpl.java** — Remove lines in `createPlayer()` and `updatePlayer()` that set `firstName`, `lastName`, `biography`.

**PlaygroundUserServiceImpl.java** — Add `updateUser(UpdateUserRequest, PlaygroundPrincipal)` method that updates `biography` and `displayName` using `callIfNotOmitted` / `callIfNotOmittedRejectNull`.

### Controller Changes

**UserController.java**:
- **`me` query**: Currently builds `CurrentUserGraphQLDto` directly from `PlaygroundPrincipal` (JWT claims). Must change to fetch `PlaygroundUser` from the database so `biography` is populated. Use `conversionService.convert(user, CurrentUserGraphQLDto.class)` (requires adding a `PlaygroundUserToCurrentUserGraphQLDto` converter, or reusing the existing `PlaygroundUserToUserGraphQLDto` converter with the email set separately).
- **New `@MutationMapping updateUser(...)`**: Accepts `UpdateUserInputGraphQLDto`, converts to `UpdateUserRequest`, calls service, builds response from the saved `PlaygroundUser` entity (not from `PlaygroundPrincipal`, which would have stale data).

### Authorization

No Cerbos policy changes needed. The `updateUser` mutation operates on the current user's own record — same pattern as other self-service mutations. Permission can be enforced by matching `principal.id == resource.userId`.

### Blocked-User Redaction

Currently `PlayerGraphQLDto.withFieldsRedacted()` nulls out `firstName`, `lastName`, `age`, `height`, `weight`, `biography`, and `userId`. After this change, the method still exists but only redacts `age`, `height`, `weight`, and `userId` (fewer fields). The user's identity is hidden via `Player.user` resolving to `null` (already works via the `userId` being nulled on the DTO).

### Test Impact

~11 test files reference `Player.firstName`, `Player.lastName`, or `Player.biography` in assertions or test data setup. All need updating:

- **PlayerControllerGraphQlTest** — Remove name/bio assertions from player queries, update create/update test inputs
- **PlayerControllerTest** — Update redaction assertions
- **PlayerRepositoryTest** — Update SQL INSERT statements and assertions
- **UserControllerGraphQlTest** — Add biography assertions to user queries
- **AbstractStatisticControllerTest** — Update player test data setup
- **GameParticipantServiceImplTest** — Update player test data setup
- **FriendshipRepositoryTest** — Update player test data setup
- **BasketballBoxScoreServiceImplTest** — Update player test data setup
- **BasketballBoxScoreRepositoryTest** — Update player test data setup
- **KeysetPaginationIntegrationTest** — Update player test data setup
- **TeamInstanceRepositoryTest** — Update player test data setup

### Out of Scope

- Updating `firstName`/`lastName`/`email`/`username` via `updateUser` — these are synced from Keycloak JWT claims.
- User search changes — search already queries `playground_user` fields, unaffected.
