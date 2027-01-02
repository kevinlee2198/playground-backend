package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.util.Counts;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParentMembers;
import com.wilton.playground.core.service.GameRecordingService;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.dto.LogGameAthleteRequest;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.LogGameSideRequest;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest.Forfeit;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest.Score;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.impl.GameStartResolver.ResolvedStart;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PersonService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameRecordingServiceImpl implements GameRecordingService {

    private static final Logger log = LoggerFactory.getLogger(GameRecordingServiceImpl.class);

    private static final int MAX_LOGGED_PER_HOUR = 20;
    private static final int MAX_SIDE_NAME_LENGTH = 50;

    private final PermissionService permissionService;
    private final GameRepository gameRepository;
    private final GameService gameService;
    private final GameMemberRepository gameMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PlaceTimeZones placeTimeZones;
    private final GameMetadataService gameMetadataService;
    private final GameScoreService gameScoreService;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteAdder gameAthleteAdder;
    private final PersonService personService;
    private final FollowService followService;
    private final RecordedGameAthletes recordedGameAthletes;
    private final GroupGames groupGames;
    private final GameParentMembers gameParentMembers;
    private final GameResults gameResults;
    private final EntityManager entityManager;
    private final Clock clock;

    @Autowired
    GameRecordingServiceImpl(
            PermissionService permissionService,
            GameRepository gameRepository,
            GameService gameService,
            GameMemberRepository gameMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PlaceTimeZones placeTimeZones,
            GameMetadataService gameMetadataService,
            GameScoreService gameScoreService,
            GameSideRepository gameSideRepository,
            GameAthleteAdder gameAthleteAdder,
            PersonService personService,
            FollowService followService,
            RecordedGameAthletes recordedGameAthletes,
            GroupGames groupGames,
            GameParentMembers gameParentMembers,
            GameResults gameResults,
            EntityManager entityManager) {
        this(
                permissionService,
                gameRepository,
                gameService,
                gameMemberRepository,
                playgroundUserRepository,
                placeTimeZones,
                gameMetadataService,
                gameScoreService,
                gameSideRepository,
                gameAthleteAdder,
                personService,
                followService,
                recordedGameAthletes,
                groupGames,
                gameParentMembers,
                gameResults,
                entityManager,
                Clock.systemUTC());
    }

    GameRecordingServiceImpl(
            PermissionService permissionService,
            GameRepository gameRepository,
            GameService gameService,
            GameMemberRepository gameMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PlaceTimeZones placeTimeZones,
            GameMetadataService gameMetadataService,
            GameScoreService gameScoreService,
            GameSideRepository gameSideRepository,
            GameAthleteAdder gameAthleteAdder,
            PersonService personService,
            FollowService followService,
            RecordedGameAthletes recordedGameAthletes,
            GroupGames groupGames,
            GameParentMembers gameParentMembers,
            GameResults gameResults,
            EntityManager entityManager,
            Clock clock) {
        this.permissionService = permissionService;
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.gameMemberRepository = gameMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.placeTimeZones = placeTimeZones;
        this.gameMetadataService = gameMetadataService;
        this.gameScoreService = gameScoreService;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteAdder = gameAthleteAdder;
        this.personService = personService;
        this.followService = followService;
        this.recordedGameAthletes = recordedGameAthletes;
        this.groupGames = groupGames;
        this.gameParentMembers = gameParentMembers;
        this.gameResults = gameResults;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Game logGame(LogGameRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE, Map::of);
        Optional<Game> replayed = findLoggedGame(principal.id(), request.requestId(), principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }
        groupGames.requireMayAddTo(request.groupId(), principal);

        String timeZone = placeTimeZones.zoneOf(request.place(), request.start().timeZone());
        ResolvedStart start = GameStartResolver.resolve(request.start(), timeZone, clock);
        Game newGame = newLoggedGame(request, start, timeZone, principal.id());
        GameVisibilityChoices.requireAllowed(newGame, request.visibility());
        if (request.description() != null && request.description().length() > LoggedGameRules.MAX_DESCRIPTION_LENGTH) {
            throw new SizeException();
        }
        List<LogGameSideRequest> sides = stripNames(request.sides());
        ParticipationRule rule = ParticipationRule.of(request.metadata());
        for (LogGameSideRequest side : sides) {
            requireFormat(rule, side);
        }
        boolean scored = scoredOnBothSidesOrNeither(sides);
        requireUnderTheHourlyLimit(principal.id());
        Map<Long, Person> guests = requireOwnGuests(sides, principal.id());
        Map<Long, Person> members = requireMembers(sides, request.groupId(), principal);
        Set<Long> others = accountsAmong(
                sides,
                Stream.concat(guests.values().stream(), members.values().stream())
                        .toList());
        others.remove(principal.id());
        requireAddable(others, principal.id());

        Game game = gameRepository.saveAndFlush(newGame);
        saveOwner(game, principal.id());
        requireStoredRule(rule, gameMetadataService.createGameMetadata(game, request.metadata()));
        List<SideScoreEntry> scores = new ArrayList<>();
        for (LogGameSideRequest side : sides) {
            Long sideId = saveSide(game, side, guests, members, principal.id());
            scores.add(new SideScoreEntry(sideId, side.score()));
        }
        if (scored) {
            gameScoreService.saveLogged(game.getSportType(), scores);
        }
        if (!others.isEmpty()) {
            recordedGameAthletes.added(game.getId(), others, principal.id());
        }

        gameRepository.flush();
        entityManager.refresh(game);
        groupGames.requireMayOpenToOthers(game, principal);
        log.info("Game {} logged", game.getId());
        return game;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Game logLeagueGame(
            LogLeagueGameRequest request,
            GameMetadataRequest format,
            String leagueTimeZone,
            PlaygroundPrincipal principal) {
        String timeZone = placeTimeZones.zoneOf(request.place(), leagueTimeZone);
        ResolvedStart start = GameStartResolver.resolve(
                new GameStart(request.date(), request.localStart(), timeZone), timeZone, clock);
        Game newGame = newPlayedGame(format, start, timeZone, principal.id(), request.requestId());
        newGame.setPlace(request.place());
        newGame.setSeasonId(request.seasonId());
        newGame.setKind(Objects.requireNonNullElse(request.kind(), GameKind.REGULAR));
        newGame.setStatEntryMode(null);

        Game game = gameRepository.saveAndFlush(newGame);
        saveOwner(game, principal.id());
        gameMetadataService.createGameMetadata(game, format);
        Map<Long, Long> sideIdByTeamId = new HashMap<>();
        for (Long teamId : List.of(request.homeTeamId(), request.awayTeamId())) {
            sideIdByTeamId.put(teamId, saveSideOfTeam(game, teamId));
        }
        gameRepository.flush();
        entityManager.refresh(game);
        log.info("Game {} added to season {}", game.getId(), request.seasonId());

        return switch (request.result()) {
            case Score(int home, int away) ->
                gameResults.report(
                        game.getId(),
                        Map.of(
                                sideIdByTeamId.get(request.homeTeamId()),
                                home,
                                sideIdByTeamId.get(request.awayTeamId()),
                                away),
                        principal);
            case Forfeit(Long winnerTeamId) -> {
                if (winnerTeamId != null && !sideIdByTeamId.containsKey(winnerTeamId)) {
                    throw new WrongStateException();
                }
                yield gameResults.forfeit(game.getId(), sideIdByTeamId.get(winnerTeamId), principal);
            }
        };
    }

    private Long saveSideOfTeam(Game game, Long leagueTeamId) {
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(gameSideRepository.nextSideNumber(game.getId()));
        side.setLeagueTeamId(leagueTeamId);
        return gameSideRepository.save(side).getId();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> findLoggedGame(Long recorderId, UUID requestId, PlaygroundPrincipal principal) {
        Optional<Game> game = gameRepository.findByResultRecordedByIdAndRecordRequestId(recorderId, requestId);
        if (game.isPresent() && !gameService.isReadable(game.get(), principal)) {
            throw new AccessDeniedException(
                    "User cannot " + PlaygroundResourceAction.READ + " on " + GAME_RESOURCE_NAME);
        }
        return game;
    }

    @Override
    public void requireUnderTheHourlyLimit(Long recorderId) {
        long loggedInTheLastHour = gameRepository.countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(
                recorderId, GameOrigin.LOGGED, clock.instant().minus(Duration.ofHours(1)));
        if (loggedInTheLastHour >= MAX_LOGGED_PER_HOUR) {
            throw new RateLimitedException("Too many games logged");
        }
    }

    private void requireAddable(Set<Long> others, Long callerId) {
        if (others.isEmpty()) {
            return;
        }
        Set<Long> existing = playgroundUserRepository.findIdsByIdIn(others);
        for (Long userId : others) {
            if (!existing.contains(userId)) {
                throw new ResourceNotFoundException("user", "id", userId);
            }
        }
        if (!followService.blockedAmong(others, Set.of(callerId)).isEmpty()) {
            throw new ResourceNotFoundException("user", "id", others);
        }
    }

    private Map<Long, Person> requireOwnGuests(List<LogGameSideRequest> sides, Long callerId) {
        Set<Long> guestIds = sides.stream()
                .flatMap(side -> side.athletes().stream())
                .map(LogGameAthleteRequest::guestId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (guestIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Person> owned = personService.lockOwnGuests(guestIds, callerId).stream()
                .collect(Collectors.toMap(Person::getId, Function.identity()));
        for (Long guestId : guestIds) {
            if (!owned.containsKey(guestId)) {
                throw new ResourceNotFoundException("guest", "id", guestId);
            }
        }
        return owned;
    }

    private Map<Long, Person> requireMembers(
            List<LogGameSideRequest> sides, Long groupId, PlaygroundPrincipal principal) {
        Set<Long> memberIds = sides.stream()
                .flatMap(side -> side.athletes().stream())
                .map(LogGameAthleteRequest::memberId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        if (groupId == null) {
            throw new InvalidRequestException();
        }
        Map<Long, Person> members = gameParentMembers.findMembers(groupId, memberIds, principal);
        if (!members.keySet().containsAll(memberIds)) {
            throw new ResourceNotFoundException("member", "id", memberIds);
        }
        return members;
    }

    private static Set<Long> accountsAmong(List<LogGameSideRequest> sides, Collection<Person> named) {
        return Stream.concat(
                        sides.stream().flatMap(side -> side.athletes().stream()).map(LogGameAthleteRequest::userId),
                        named.stream().map(Person::getUserId))
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static List<LogGameSideRequest> stripNames(List<LogGameSideRequest> sides) {
        List<LogGameSideRequest> stripped = new ArrayList<>();
        for (LogGameSideRequest side : sides) {
            String name = side.name() == null ? null : stripName(side.name(), MAX_SIDE_NAME_LENGTH);
            List<LogGameAthleteRequest> athletes = new ArrayList<>();
            for (LogGameAthleteRequest athlete : side.athletes()) {
                athletes.add(
                        athlete.newGuestName() == null
                                ? athlete
                                : new LogGameAthleteRequest(
                                        athlete.userId(),
                                        athlete.guestId(),
                                        stripName(athlete.newGuestName(), Person.MAX_NAME_LENGTH),
                                        athlete.memberId()));
            }
            stripped.add(new LogGameSideRequest(name, athletes, side.score()));
        }
        return stripped;
    }

    private static String stripName(String name, int maxLength) {
        String stripped = name.strip();
        if (stripped.isEmpty()) {
            throw new InputNotAcceptedException();
        }
        if (stripped.length() > maxLength) {
            throw new SizeException();
        }
        return stripped;
    }

    private static void requireFormat(ParticipationRule rule, LogGameSideRequest side) {
        int athletes = side.athletes().size();
        if (rule.isSingles()) {
            Counts.requireOneTo(1, athletes);
            if (side.name() != null) {
                throw new InvalidRequestException();
            }
        } else if (rule.maxTeamSize() != null) {
            Counts.requireOneTo(rule.maxTeamSize(), athletes);
        } else if (athletes == 0 && side.name() == null) {
            throw new InputNotAcceptedException();
        }
    }

    private static boolean scoredOnBothSidesOrNeither(List<LogGameSideRequest> sides) {
        boolean first = sides.get(0).score() != null;
        boolean second = sides.get(1).score() != null;
        if (first != second) {
            throw new InputNotAcceptedException();
        }
        return first;
    }

    private Game newLoggedGame(LogGameRequest request, ResolvedStart start, String timeZone, Long callerId) {
        Game game = newPlayedGame(request.metadata(), start, timeZone, callerId, request.requestId());
        game.setStatEntryMode(StatEntryMode.SELF_REPORT);
        game.setPlace(request.place());
        game.setDescription(request.description());
        game.setVisibility(request.visibility());
        game.setGroupId(request.groupId());
        return game;
    }

    private Game newPlayedGame(
            GameMetadataRequest format, ResolvedStart start, String timeZone, Long callerId, UUID requestId) {
        Game game = new Game();
        game.setSportType(format.sportType());
        game.setGameStatus(GameStatus.COMPLETE);
        game.setOrigin(GameOrigin.LOGGED);
        game.setStartDate(start.startDate());
        game.setStartDay(start.startDay());
        game.setTimeZone(timeZone);
        game.setResultRecordedAt(clock.instant());
        game.setResultRecordedById(callerId);
        game.setRecordRequestId(requestId);
        return game;
    }

    private void saveOwner(Game game, Long callerId) {
        GameMember owner = new GameMember();
        owner.setGame(game);
        owner.setUser(playgroundUserRepository.getReferenceById(callerId));
        owner.setRole(GameRole.OWNER);
        gameMemberRepository.save(owner);
    }

    private static void requireStoredRule(ParticipationRule rule, GameMetadataEntity stored) {
        if (!rule.equals(ParticipationRule.of(stored))) {
            throw new IllegalStateException("Stored game metadata does not match the logged format");
        }
    }

    private Long saveSide(
            Game game, LogGameSideRequest request, Map<Long, Person> guests, Map<Long, Person> members, Long callerId) {
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(gameSideRepository.nextSideNumber(game.getId()));
        side.setName(request.name());
        gameSideRepository.save(side);

        List<Long> userIds = new ArrayList<>();
        List<Person> persons = new ArrayList<>();
        for (LogGameAthleteRequest athlete : request.athletes()) {
            if (athlete.userId() != null) {
                userIds.add(athlete.userId());
            } else if (athlete.guestId() != null) {
                persons.add(guests.get(athlete.guestId()));
            } else if (athlete.memberId() != null) {
                persons.add(members.get(athlete.memberId()));
            } else {
                persons.add(personService.addGuest(athlete.newGuestName(), callerId));
            }
        }
        persons.addAll(personService.getOwnPersons(userIds));
        gameAthleteAdder.add(side, persons);
        return side.getId();
    }
}
