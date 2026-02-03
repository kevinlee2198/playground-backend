# Game-Specific Metadata: Implementation Plan

## Schema Changes (Already Done in `game.graphqls`)

1. Removed unified `SportSubtype` enum
2. Removed `sportSubtype` field from `Game` type
3. Moved `subtype` into each sport-specific metadata output type
4. Made `Game.metadata` non-nullable (`GameMetadata!`)
5. Added `GameMetadataInput @oneOf` for update mutations
6. Created `Create*GameMetadataInput` types (subtype required) separate from update inputs (subtype optional)
7. Removed `attributes: JSON` from `TeamInstance` type

## Design Decisions

1. **`Game` entity stays lean.** No metadata accessors on `Game`. A `GameMetadataService` dispatches based on `sportType` to load/save/delete the correct metadata entity.
2. **Participant metadata is created when a participant joins a game and deleted when they leave.** The GraphQL schema has `metadata: ParticipantMetadata` (nullable on `GameParticipant`) but in practice it will always be present for active participants.
3. **Table-per-sport for both game and participant metadata.** Each sport gets its own tables. `tennis_set_score` is handled by the service layer dispatching to the correct metadata type -- no polymorphic FK needed (see [Tennis Set Score](#tennis-set-score-design) section).

---

## JPA Domain Model

### Game Metadata Entities

Each sport-specific game metadata entity has a 1:1 relationship with `Game`, using `game_id` as both PK and FK via `@MapsId`.

```java
// Sealed interface for type-safe dispatch in GameMetadataService
public sealed interface GameMetadataEntity
    permits BasketballGameMetadata, TennisGameMetadata, FootballGameMetadata {

    SportType.SportSubtype getSubtype();
}
```

#### `BasketballGameMetadata`

```java
@Entity
@Table(name = "basketball_game_metadata")
public final class BasketballGameMetadata extends AbstractAuditingEntity<Long>
    implements GameMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "subtype", updatable = false)
    private SportType.SportSubtype subtype;

    @Column(name = "periods")
    private Integer periods;

    // getters, setters
}
```

#### `TennisGameMetadata`

```java
@Entity
@Table(name = "tennis_game_metadata")
public final class TennisGameMetadata extends AbstractAuditingEntity<Long>
    implements GameMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "subtype", updatable = false)
    private SportType.SportSubtype subtype;

    @Column(name = "best_of")
    private Integer bestOf;

    @Column(name = "tiebreak_final_set")
    private Boolean tiebreakFinalSet;

    // getters, setters
}
```

#### `FootballGameMetadata`

Same structure as `BasketballGameMetadata` with `subtype` and `periods`.

### Game Entity Changes

```java
// Game.java -- REMOVE these:
// - sportSubtype field
// - getSportSubtype() / setSportSubtype()
//
// KEEP:
// - sportType (used as discriminator by GameMetadataService)
//
// DO NOT add @OneToOne relationships to metadata entities.
// Metadata is loaded through GameMetadataService, not through Game.
```

`Game` has no knowledge of metadata entities. The `GameMetadataService` uses `game.getSportType()` to determine which repository to query.

### Participant Metadata Entities

Each sport gets separate entities for team and individual participant metadata. Both extend `AbstractAuditingEntity` and use a synthetic PK with a `@OneToOne` to the participant.

#### Sealed interfaces

```java
// Common interface for all participant metadata
public sealed interface ParticipantMetadataEntity
    permits TeamParticipantMetadataEntity, IndividualParticipantMetadataEntity {
}

// Team-specific
public sealed interface TeamParticipantMetadataEntity extends ParticipantMetadataEntity
    permits BasketballTeamMetadata, TennisTeamMetadata, FootballTeamMetadata {

    TeamInstance getTeamInstance();
}

// Individual-specific
public sealed interface IndividualParticipantMetadataEntity extends ParticipantMetadataEntity
    permits BasketballIndividualMetadata, TennisIndividualMetadata, FootballIndividualMetadata {

    IndividualParticipant getIndividualParticipant();
}
```

#### `BasketballTeamMetadata`

```java
@Entity
@Table(name = "basketball_team_metadata")
public final class BasketballTeamMetadata extends AbstractAuditingEntity<Long>
    implements TeamParticipantMetadataEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "basketball_team_metadata_seq_gen")
    @SequenceGenerator(name = "basketball_team_metadata_seq_gen",
                       sequenceName = "basketball_team_metadata_seq", allocationSize = 50)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_instance_id", unique = true, nullable = false)
    private TeamInstance teamInstance;

    @Column(name = "score", nullable = false)
    private int score = 0;

    // getters, setters
}
```

#### `BasketballIndividualMetadata`

```java
@Entity
@Table(name = "basketball_individual_metadata")
public final class BasketballIndividualMetadata extends AbstractAuditingEntity<Long>
    implements IndividualParticipantMetadataEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "basketball_individual_metadata_seq_gen")
    @SequenceGenerator(name = "basketball_individual_metadata_seq_gen",
                       sequenceName = "basketball_individual_metadata_seq", allocationSize = 50)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "individual_participant_id", unique = true, nullable = false)
    private IndividualParticipant individualParticipant;

    @Column(name = "score", nullable = false)
    private int score = 0;

    // getters, setters
}
```

Tennis and football follow the same pattern, with sport-specific fields.

### Tennis Set Score Design

`TennisSetScore` belongs to exactly one tennis metadata entity. Since team and individual tennis metadata are separate tables, `TennisSetScore` uses two nullable FKs with a DB-level CHECK constraint. In JPA, the relationship is managed from the parent side:

```java
@Entity
@Table(name = "tennis_set_score")
public class TennisSetScore extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tennis_set_score_seq_gen")
    @SequenceGenerator(name = "tennis_set_score_seq_gen",
                       sequenceName = "tennis_set_score_seq", allocationSize = 50)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tennis_team_metadata_id")
    private TennisTeamMetadata tennisTeamMetadata;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tennis_individual_metadata_id")
    private TennisIndividualMetadata tennisIndividualMetadata;

    @Column(name = "set_number", nullable = false)
    private int setNumber;

    @Column(name = "games_won", nullable = false)
    private int gamesWon;

    @Column(name = "tiebreak_points")
    private Integer tiebreakPoints;
}
```

Both `TennisTeamMetadata` and `TennisIndividualMetadata` have:
```java
@OneToMany(mappedBy = "tennisTeamMetadata", cascade = CascadeType.ALL, orphanRemoval = true)
@OrderBy("setNumber ASC")
private List<TennisSetScore> sets = new ArrayList<>();
```

The service layer is responsible for setting the correct FK when creating set scores -- this is straightforward since the service always knows which participant type it's working with.

### TeamInstance / IndividualParticipant Changes

**`TeamInstance.java`:**
- Remove `attributes` field, getter, setter, `EntityAttributeConverter` import
- Do NOT add `@OneToOne` relationships to participant metadata entities (same rationale as `Game` -- metadata loaded through service)

**`IndividualParticipant.java`:**
- No changes needed (same rationale -- metadata loaded through service)

---

## Service Layer

### `GameMetadataService` (New)

Central service that dispatches metadata operations based on `SportType`. This is the only place that knows which repository to use for a given sport.

```java
@Service
public class GameMetadataService {

    private final BasketballGameMetadataRepository basketballRepo;
    private final TennisGameMetadataRepository tennisRepo;
    private final FootballGameMetadataRepository footballRepo;

    /**
     * Load the game metadata entity for a game.
     * The game's sportType determines which table to query.
     */
    public GameMetadataEntity getGameMetadata(Game game) {
        return switch (game.getSportType()) {
            case BASKETBALL -> basketballRepo.findById(game.getId()).orElseThrow(...);
            case TENNIS -> tennisRepo.findById(game.getId()).orElseThrow(...);
            case FOOTBALL -> footballRepo.findById(game.getId()).orElseThrow(...);
            default -> throw new UnsupportedOperationException(
                "Metadata not supported for " + game.getSportType());
        };
    }

    /**
     * Resolve the SportSubtype for a game by loading its metadata.
     * Used by GameParticipantServiceImpl for participation type and team size checks.
     */
    public SportType.SportSubtype getSubtype(Game game) {
        return getGameMetadata(game).getSubtype();
    }

    /**
     * Create game metadata from a request. Called during game creation.
     */
    public GameMetadataEntity createGameMetadata(Game game, GameMetadataRequest request) {
        return switch (request) {
            case BasketballGameMetadataRequest r -> {
                var metadata = new BasketballGameMetadata();
                metadata.setGame(game);
                metadata.setSubtype(r.subtype());
                metadata.setPeriods(r.periods());
                yield basketballRepo.save(metadata);
            }
            case TennisGameMetadataRequest r -> { ... }
            case FootballGameMetadataRequest r -> { ... }
        };
    }

    /**
     * Update game metadata. Called during game update.
     */
    public GameMetadataEntity updateGameMetadata(Game game, GameMetadataRequest request) { ... }
}
```

### `ParticipantMetadataService` (New)

Dispatches participant metadata operations based on the game's `SportType`.

```java
@Service
public class ParticipantMetadataService {

    // All sport-specific participant metadata repositories injected

    /**
     * Create participant metadata when a participant joins a game.
     * Called from GameParticipantServiceImpl after creating the participant.
     */
    public TeamParticipantMetadataEntity createTeamMetadata(TeamInstance teamInstance) {
        SportType sportType = teamInstance.getGame().getSportType();
        return switch (sportType) {
            case BASKETBALL -> {
                var metadata = new BasketballTeamMetadata();
                metadata.setTeamInstance(teamInstance);
                yield basketballTeamRepo.save(metadata);
            }
            case TENNIS -> { ... }
            case FOOTBALL -> { ... }
            default -> throw new UnsupportedOperationException(...);
        };
    }

    /**
     * Create participant metadata when an individual joins a game.
     */
    public IndividualParticipantMetadataEntity createIndividualMetadata(
            IndividualParticipant participant) {
        SportType sportType = participant.getGame().getSportType();
        return switch (sportType) { ... };
    }

    /**
     * Load team participant metadata for GraphQL resolution.
     */
    public TeamParticipantMetadataEntity getTeamMetadata(Long teamInstanceId, SportType sportType) {
        return switch (sportType) {
            case BASKETBALL -> basketballTeamRepo.findByTeamInstanceId(teamInstanceId).orElse(null);
            case TENNIS -> tennisTeamRepo.findByTeamInstanceId(teamInstanceId).orElse(null);
            case FOOTBALL -> footballTeamRepo.findByTeamInstanceId(teamInstanceId).orElse(null);
            default -> null;
        };
    }

    /**
     * Load individual participant metadata for GraphQL resolution.
     */
    public IndividualParticipantMetadataEntity getIndividualMetadata(
            Long individualParticipantId, SportType sportType) { ... }

    // Deletion is handled by ON DELETE CASCADE at the DB level when participant is removed
}
```

### Modified Services

#### `GameServiceImpl.java`

```java
// Inject GameMetadataService

@Override
@Transactional
public Game createGame(CreateGameRequest request, PlaygroundPrincipal principal) {
    // ... permission check ...

    Game gameToSave = new Game();
    gameToSave.setStartDate(request.getStartDate());
    gameToSave.setSportType(request.getSportType());
    // NO setSportSubtype() -- subtype lives in metadata now

    // Validate subtype against sport type
    validateSportSubtype(request.getSportType(), request.getMetadata().getSubtype());

    if (request.getLocation() != null) {
        gameToSave.setLocation(locationService.saveLocation(request.getLocation()));
    }

    Game savedGame = gameRepository.save(gameToSave);

    // Create sport-specific metadata
    gameMetadataService.createGameMetadata(savedGame, request.getMetadata());

    return savedGame;
}

@Override
@Transactional
public Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal) {
    // ... existing logic for startDate, endDate, location ...

    // Handle metadata update
    callIfNotOmitted(request.getMetadata(), metadataRequest -> {
        gameMetadataService.updateGameMetadata(game, metadataRequest);
    });

    return gameRepository.save(game);
}
```

#### `GameParticipantServiceImpl.java`

Replace all `game.getSportSubtype()` calls with `gameMetadataService.getSubtype(game)`:

```java
// Inject GameMetadataService

// Before:
if (game.getSportSubtype() == null
        || ParticipationType.TEAM == game.getSportSubtype().getParticipationType()) {

// After:
SportType.SportSubtype subtype = gameMetadataService.getSubtype(game);
if (ParticipationType.TEAM == subtype.getParticipationType()) {
```

Also inject `ParticipantMetadataService` and call it after creating/saving participants:

```java
// In createTeamInstance():
TeamInstance saved = teamInstanceRepository.save(teamInstance);
participantMetadataService.createTeamMetadata(saved);
return saved;

// In createIndividualParticipant():
IndividualParticipant saved = individualParticipantRepository.save(participant);
participantMetadataService.createIndividualMetadata(saved);
return saved;

// Deletion: handled by ON DELETE CASCADE when participant is removed from DB
```

### Service DTOs

#### `CreateGameRequest.java`
- Remove `sportSubtype` field
- Add `GameMetadataRequest metadata` field

#### `GameMetadataRequest` (New sealed interface)

```java
public sealed interface GameMetadataRequest
    permits BasketballGameMetadataRequest, TennisGameMetadataRequest, FootballGameMetadataRequest {

    SportType.SportSubtype getSubtype();
}

public record BasketballGameMetadataRequest(
    SportType.SportSubtype subtype,
    Integer periods
) implements GameMetadataRequest {}

public record TennisGameMetadataRequest(
    SportType.SportSubtype subtype,
    Integer bestOf,
    Boolean tiebreakFinalSet
) implements GameMetadataRequest {}

public record FootballGameMetadataRequest(
    SportType.SportSubtype subtype,
    Integer periods
) implements GameMetadataRequest {}
```

#### `UpdateGameRequest.java`
- Add `ArgumentValue<GameMetadataRequest> metadata` field

#### `CreateTeamInstanceRequest.java`
- Remove `attributes` field, getter, setter

#### `UpdateTeamInstanceRequest.java`
- Remove `attributes` field, getter, setter

---

## GraphQL DTO Layer

### Modified DTOs

| File | Change |
|------|--------|
| `GameGraphQLDto` | Remove `sportSubtype` field from public API. Keep `sportType` + `sportSubtype` internally for `participants` resolver dispatch. The `sportSubtype` is populated via `GameMetadataService` in the converter. |
| `CreateBasketballGameInputGraphQLDto` | Replace `(startDate, subtype, location)` with `(startDate, location, metadata)` |
| `CreateTennisGameInputGraphQLDto` | Same restructure |
| `CreateFootballGameInputGraphQLDto` | Same restructure |
| `UpdateGameInputGraphQLDto` | Add `ArgumentValue<GameMetadataInputGraphQLDto> metadata` |
| `TeamInstanceGraphQLDto` | Remove `attributes` field, getter, setter |
| `AddTeamInstanceInputGraphQLDto` | Remove `attributes` parameter |
| `AddTeamInstanceDataGraphQLDto` | Remove `attributes` parameter |
| `UpdateTeamInstanceInputGraphQLDto` | Remove `attributes` parameter |

### New DTOs

**Game metadata create inputs (subtype required):**
- `CreateBasketballGameMetadataInputGraphQLDto(SportSubtype subtype, Integer periods)`
- `CreateTennisGameMetadataInputGraphQLDto(SportSubtype subtype, Integer bestOf, Boolean tiebreakFinalSet)`
- `CreateFootballGameMetadataInputGraphQLDto(SportSubtype subtype, Integer periods)`

**Game metadata update inputs (subtype optional):**
- `BasketballGameMetadataInputGraphQLDto(SportSubtype subtype, Integer periods)`
- `TennisGameMetadataInputGraphQLDto(SportSubtype subtype, Integer bestOf, Boolean tiebreakFinalSet)`
- `FootballGameMetadataInputGraphQLDto(SportSubtype subtype, Integer periods)`
- `GameMetadataInputGraphQLDto(basketball, tennis, football)` -- `@oneOf` wrapper

**Game metadata outputs (for `GameMetadata` union resolution):**
- `BasketballGameMetadataGraphQLDto` -- `subtype`, `periods`
- `TennisGameMetadataGraphQLDto` -- `subtype`, `bestOf`, `tiebreakFinalSet`
- `FootballGameMetadataGraphQLDto` -- `subtype`, `periods`

**Participant metadata outputs (for `ParticipantMetadata` union resolution):**
- `BasketballParticipantMetadataGraphQLDto` -- `score`
- `TennisParticipantMetadataGraphQLDto` -- `setsWon`, `sets`
- `TennisSetScoreGraphQLDto` -- `gamesWon`, `tiebreakPoints`
- `FootballParticipantMetadataGraphQLDto` -- `score`

---

## Converter Layer

### Modified Converters

| File | Change |
|------|--------|
| `CreateGameInputGraphQLDtoToCreateGameRequest` | Extract subtype from `metadata().subtype()`. Build sport-specific `GameMetadataRequest` from metadata DTO. |
| `GameToGameGraphQLDto` | Remove `setSportSubtype()` from public fields. Internally set `sportSubtype` for resolver use (loaded via `GameMetadataService`). |
| `UpdateGameInputGraphQLDtoToUpdateGameRequest` | Add metadata conversion -- map `GameMetadataInputGraphQLDto` to `GameMetadataRequest` |
| `TeamInstanceToTeamGraphQLDto` | Remove `setAttributes()` |
| `AddTeamInstanceInputGraphQLDtoToCreateTeamInstanceRequest` | Remove `setAttributes()` |
| `AddTeamInstanceDataGraphQLDtoToCreateTeamInstanceRequest` | Remove `setAttributes()` |
| `UpdateTeamInstanceInputGraphQLDtoToUpdateTeamInstanceSaveRequest` | Remove `setAttributes()` |

### New Converters

- `BasketballGameMetadata -> BasketballGameMetadataGraphQLDto`
- `TennisGameMetadata -> TennisGameMetadataGraphQLDto`
- `FootballGameMetadata -> FootballGameMetadataGraphQLDto`
- `BasketballTeamMetadata / BasketballIndividualMetadata -> BasketballParticipantMetadataGraphQLDto`
- `TennisTeamMetadata / TennisIndividualMetadata -> TennisParticipantMetadataGraphQLDto`
- `TennisSetScore -> TennisSetScoreGraphQLDto`
- `FootballTeamMetadata / FootballIndividualMetadata -> FootballParticipantMetadataGraphQLDto`

Note: `GameToGameGraphQLDto` currently doesn't have access to `GameMetadataService` (converters are plain `Converter<>` beans). Options:
- Inject `GameMetadataService` into the converter (makes it a Spring-managed converter)
- Move sportSubtype population to the controller layer after conversion
- Make the converter stateless and have the controller set `sportSubtype` separately

---

## Controller Layer

### `GameController.java`

**`participants()` resolver (line 152):**
- Currently uses `game.getSportSubtype().getParticipationType()` where `game` is a `GameGraphQLDto`
- After changes: `GameGraphQLDto` still carries `sportSubtype` internally (not exposed in GraphQL schema). The converter or controller populates it from `GameMetadataService`.
- No change to dispatch logic itself, just how `sportSubtype` gets onto the DTO.

**New `@SchemaMapping` resolvers needed:**

```java
@SchemaMapping(typeName = "Game", field = "metadata")
public Object gameMetadata(GameGraphQLDto game) {
    Game entity = gameService.getGameStrict(game.getId());
    GameMetadataEntity metadata = gameMetadataService.getGameMetadata(entity);
    return switch (metadata) {
        case BasketballGameMetadata m -> conversionService.convert(m, BasketballGameMetadataGraphQLDto.class);
        case TennisGameMetadata m -> conversionService.convert(m, TennisGameMetadataGraphQLDto.class);
        case FootballGameMetadata m -> conversionService.convert(m, FootballGameMetadataGraphQLDto.class);
    };
}

@SchemaMapping(typeName = "TeamInstance", field = "metadata")
public Object teamInstanceMetadata(TeamInstanceGraphQLDto teamInstance) {
    TeamInstance entity = gameParticipantService.getTeamInstanceStrict(teamInstance.getId());
    SportType sportType = entity.getGame().getSportType();
    return participantMetadataService.getTeamMetadataDto(teamInstance.getId(), sportType, conversionService);
}

@SchemaMapping(typeName = "IndividualParticipant", field = "metadata")
public Object individualParticipantMetadata(IndividualParticipantGraphQLDto individual) {
    IndividualParticipant entity = gameParticipantService.getIndividualParticipantStrict(individual.getId());
    SportType sportType = entity.getGame().getSportType();
    return participantMetadataService.getIndividualMetadataDto(individual.getId(), sportType, conversionService);
}
```

**N+1 concern:** The `metadata` resolvers will be called once per game/participant in a list. Consider batch loading via `@BatchMapping` or DataLoader if this becomes a performance issue. For now, individual resolution is correct and simple.

**`TeamInstanceGraphQLDto` / `IndividualParticipantGraphQLDto` need `sportType`:** The participant metadata resolvers need the game's `sportType` to dispatch. Look up the entity and navigate to `game.sportType` via the existing JPA relationship (single join, not expensive). No internal fields needed on the DTOs.

---

## File Change Summary

| Layer | Files to modify | New files |
|-------|----------------|-----------|
| Domain entities | 3 (Game, TeamInstance, IndividualParticipant) | ~11 (metadata entities + sealed interfaces) |
| Repositories | 0 | ~10 (metadata repositories) |
| Service DTOs | 4 (CreateGameRequest, UpdateGameRequest, CreateTeamInstanceRequest, UpdateTeamInstanceRequest) | ~4 (GameMetadataRequest sealed hierarchy) |
| Service impls | 2 (GameServiceImpl, GameParticipantServiceImpl) | 2 (GameMetadataService, ParticipantMetadataService) |
| GraphQL DTOs | 8 | ~14 (metadata input + output DTOs) |
| Converters | 7 | ~7 (metadata converters) |
| Controllers | 1 (GameController) | 0 |
| DB migrations | 0 | 1 (V2 migration) |
| **Total** | **~25** | **~49** |
