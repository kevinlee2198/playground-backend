package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.exception.ScoreOfAnotherSportException;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GuestParticipantRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameRecordingService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.GamePlayerRequest;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.LogGameSideRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.exception.InvalidSportConfigException;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import com.wilton.playground.core.service.impl.GameStartResolver.ResolvedStart;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameRecordingServiceImpl implements GameRecordingService {

    private static final Logger log = LoggerFactory.getLogger(GameRecordingServiceImpl.class);

    private static final int MAX_LOGGED_PER_HOUR = 20;

    private final PermissionService permissionService;
    private final GameRepository gameRepository;
    private final GameService gameService;
    private final GameMemberRepository gameMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final LocationService locationService;
    private final GameMetadataService gameMetadataService;
    private final ParticipantMetadataService participantMetadataService;
    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GuestParticipantRepository guestParticipantRepository;
    private final FollowService followService;
    private final RecordedGamePlayers recordedGamePlayers;
    private final Clock clock;

    @Autowired
    GameRecordingServiceImpl(
            PermissionService permissionService,
            GameRepository gameRepository,
            GameService gameService,
            GameMemberRepository gameMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            LocationService locationService,
            GameMetadataService gameMetadataService,
            ParticipantMetadataService participantMetadataService,
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GuestParticipantRepository guestParticipantRepository,
            FollowService followService,
            RecordedGamePlayers recordedGamePlayers) {
        this(
                permissionService,
                gameRepository,
                gameService,
                gameMemberRepository,
                playgroundUserRepository,
                locationService,
                gameMetadataService,
                participantMetadataService,
                teamInstanceRepository,
                individualParticipantRepository,
                guestParticipantRepository,
                followService,
                recordedGamePlayers,
                Clock.systemUTC());
    }

    GameRecordingServiceImpl(
            PermissionService permissionService,
            GameRepository gameRepository,
            GameService gameService,
            GameMemberRepository gameMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            LocationService locationService,
            GameMetadataService gameMetadataService,
            ParticipantMetadataService participantMetadataService,
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GuestParticipantRepository guestParticipantRepository,
            FollowService followService,
            RecordedGamePlayers recordedGamePlayers,
            Clock clock) {
        this.permissionService = permissionService;
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.gameMemberRepository = gameMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.locationService = locationService;
        this.gameMetadataService = gameMetadataService;
        this.participantMetadataService = participantMetadataService;
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.guestParticipantRepository = guestParticipantRepository;
        this.followService = followService;
        this.recordedGamePlayers = recordedGamePlayers;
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

        ResolvedStart start = GameStartResolver.resolve(request.start(), clock);
        if (!LoggedGameRules.ALLOWED_VISIBILITIES.contains(request.visibility())) {
            throw new InvalidInputException("visibility", "VISIBILITY_NOT_ALLOWED");
        }
        Set<Long> others = requireEachPlayerAtMostOnce(request.sides());
        others.remove(principal.id());
        List<LogGameSideRequest> sides = stripNames(request.sides());
        ParticipationRule rule = ParticipationRule.of(request.metadata());
        for (int i = 0; i < sides.size(); i++) {
            requireFormat(rule, sides.get(i), i);
        }
        boolean scored = scoredOnBothSidesOrNeither(sides);
        requireScoresForTheSport(sides, request.sportType());
        requireUnderTheHourlyLimit(principal.id());
        Map<Long, GuestParticipant> guests = requireOwnGuests(sides, principal.id());
        requireAddable(others, principal.id());

        Game game = gameRepository.saveAndFlush(newLoggedGame(request, start, scored, principal.id()));
        if (request.location() != null) {
            game.setLocation(locationService.saveLocation(request.location()));
        }
        saveOwner(game, principal.id());
        requireStoredRule(rule, createMetadata(game, request.metadata()));
        List<Long> sideIds = new ArrayList<>();
        for (LogGameSideRequest side : sides) {
            sideIds.add(saveSide(game, rule.type(), side, guests, principal.id()));
        }
        if (scored) {
            saveScores(game.getSportType(), rule.type(), sides, sideIds);
        }
        if (!others.isEmpty()) {
            recordedGamePlayers.added(game.getId(), others, principal.id());
        }

        gameRepository.flush();
        log.info("Game {} logged", game.getId());
        return game;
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

    private void requireUnderTheHourlyLimit(Long callerId) {
        long loggedInTheLastHour = gameRepository.countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(
                callerId, GameOrigin.LOGGED, clock.instant().minus(Duration.ofHours(1)));
        if (loggedInTheLastHour >= MAX_LOGGED_PER_HOUR) {
            throw new RateLimitExceededException(
                    "You have logged too many games in the last hour. Please try again later.", 3600);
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
        Set<Long> blocked = followService.blockedAmong(others, Set.of(callerId));
        if (!blocked.isEmpty()) {
            throw new PlayerNotAddableException(blocked);
        }
    }

    private Map<Long, GuestParticipant> requireOwnGuests(List<LogGameSideRequest> sides, Long callerId) {
        Map<Long, String> fields = new LinkedHashMap<>();
        for (int i = 0; i < sides.size(); i++) {
            List<GamePlayerRequest> players = sides.get(i).players();
            for (int j = 0; j < players.size(); j++) {
                Long guestId = players.get(j).guestId();
                if (guestId != null) {
                    fields.put(guestId, playerField(i, j) + ".guestId");
                }
            }
        }
        if (fields.isEmpty()) {
            return Map.of();
        }
        Map<Long, GuestParticipant> owned =
                guestParticipantRepository
                        .findByIdInAndAddedByUserIdAndSource(fields.keySet(), callerId, GuestSource.ORGANIZER)
                        .stream()
                        .collect(Collectors.toMap(GuestParticipant::getId, Function.identity()));
        for (Map.Entry<Long, String> field : fields.entrySet()) {
            if (!owned.containsKey(field.getKey())) {
                throw new InvalidInputException(field.getValue(), "GUEST_NOT_FOUND");
            }
        }
        return owned;
    }

    private static Set<Long> requireEachPlayerAtMostOnce(List<LogGameSideRequest> sides) {
        Set<Long> accounts = new LinkedHashSet<>();
        Set<Long> guests = new HashSet<>();
        for (int i = 0; i < sides.size(); i++) {
            List<GamePlayerRequest> players = sides.get(i).players();
            for (int j = 0; j < players.size(); j++) {
                GamePlayerRequest player = players.get(j);
                if (player.userId() != null && !accounts.add(player.userId())) {
                    throw new InvalidInputException(playerField(i, j) + ".userId", "DUPLICATE_PLAYER");
                }
                if (player.guestId() != null && !guests.add(player.guestId())) {
                    throw new InvalidInputException(playerField(i, j) + ".guestId", "DUPLICATE_PLAYER");
                }
            }
        }
        return accounts;
    }

    private static List<LogGameSideRequest> stripNames(List<LogGameSideRequest> sides) {
        List<LogGameSideRequest> stripped = new ArrayList<>();
        for (int i = 0; i < sides.size(); i++) {
            LogGameSideRequest side = sides.get(i);
            String name = side.name() == null ? null : requireNotBlank(side.name(), sideField(i) + ".name");
            List<GamePlayerRequest> players = new ArrayList<>();
            for (int j = 0; j < side.players().size(); j++) {
                GamePlayerRequest player = side.players().get(j);
                players.add(
                        player.newGuestName() == null
                                ? player
                                : new GamePlayerRequest(
                                        player.userId(),
                                        player.guestId(),
                                        requireNotBlank(player.newGuestName(), playerField(i, j) + ".newGuestName")));
            }
            stripped.add(new LogGameSideRequest(name, players, side.score()));
        }
        return stripped;
    }

    private static String requireNotBlank(String name, String field) {
        String stripped = name.strip();
        if (stripped.isEmpty()) {
            throw new InvalidInputException(field, "NAME_BLANK");
        }
        return stripped;
    }

    private static void requireFormat(ParticipationRule rule, LogGameSideRequest side, int index) {
        int players = side.players().size();
        if (rule.type() == ParticipationType.INDIVIDUAL) {
            requireSize(players, 1, index);
            if (side.name() != null) {
                throw new InvalidInputException(sideField(index) + ".name", "NAME_NOT_ALLOWED");
            }
        } else if (rule.maxTeamSize() != null) {
            requireSize(players, rule.maxTeamSize(), index);
        } else if (players == 0 && side.name() == null) {
            throw new InvalidInputException(sideField(index), "SIDE_EMPTY");
        }
    }

    private static void requireSize(int players, int max, int index) {
        if (players == 0) {
            throw new InvalidInputException(sideField(index), "SIDE_EMPTY");
        }
        if (players > max) {
            throw new InvalidInputException(sideField(index), "SIDE_SIZE");
        }
    }

    private static boolean scoredOnBothSidesOrNeither(List<LogGameSideRequest> sides) {
        boolean first = sides.get(0).score() != null;
        boolean second = sides.get(1).score() != null;
        if (first != second) {
            throw new InvalidInputException(sideField(first ? 1 : 0) + ".score", "SCORE_INCOMPLETE");
        }
        return first;
    }

    private static void requireScoresForTheSport(List<LogGameSideRequest> sides, SportType sportType) {
        for (int i = 0; i < sides.size(); i++) {
            ParticipantMetadataInputGraphQLDto score = sides.get(i).score();
            if (score != null && !isForSport(score, sportType)) {
                throw new InvalidInputException(sideField(i) + ".score", "INVALID_SCORE");
            }
        }
    }

    private static boolean isForSport(ParticipantMetadataInputGraphQLDto score, SportType sportType) {
        return switch (sportType) {
            case BASEBALL -> score.baseball() != null;
            case BASKETBALL -> score.basketball() != null;
            case TENNIS -> score.tennis() != null;
            case FOOTBALL -> score.football() != null;
            case PICKLEBALL -> score.pickleball() != null;
            case VOLLEYBALL -> score.volleyball() != null;
        };
    }

    private Game newLoggedGame(LogGameRequest request, ResolvedStart start, boolean scored, Long callerId) {
        Game game = new Game();
        game.setSportType(request.sportType());
        game.setGameStatus(GameStatus.COMPLETE);
        game.setOrigin(GameOrigin.LOGGED);
        game.setStatEntryMode(StatEntryMode.SELF_REPORT);
        game.setStartDate(start.startDate());
        game.setStartDay(start.startDay());
        game.setDescription(request.description());
        game.setVisibility(request.visibility());
        game.setResultRecordedAt(clock.instant());
        game.setResultRecordedById(callerId);
        game.setRecordRequestId(request.requestId());
        game.setScoreRecorded(scored);
        game.setShareToken(ShareTokens.newToken());
        return game;
    }

    private void saveOwner(Game game, Long callerId) {
        GameMember owner = new GameMember();
        owner.setGame(game);
        owner.setUser(playgroundUserRepository.getReferenceById(callerId));
        owner.setRole(GameRole.OWNER);
        gameMemberRepository.save(owner);
    }

    private GameMetadataEntity createMetadata(Game game, GameMetadataRequest metadata) {
        try {
            return gameMetadataService.createGameMetadata(game, metadata);
        } catch (IllegalArgumentException e) {
            throw new InvalidSportConfigException(e.getMessage());
        }
    }

    private static void requireStoredRule(ParticipationRule rule, GameMetadataEntity stored) {
        if (!rule.equals(new ParticipationRule(stored.getParticipationType(), stored.getMaxTeamSize()))) {
            throw new IllegalStateException("Stored game metadata does not match the logged format");
        }
    }

    private Long saveSide(
            Game game,
            ParticipationType type,
            LogGameSideRequest side,
            Map<Long, GuestParticipant> guests,
            Long callerId) {
        if (type == ParticipationType.TEAM) {
            TeamInstance team = new TeamInstance();
            team.setGame(game);
            team.setName(side.name());
            for (GamePlayerRequest player : side.players()) {
                if (player.userId() != null) {
                    team.getRoster().add(playgroundUserRepository.getReferenceById(player.userId()));
                } else if (player.guestId() != null) {
                    team.getGuests().add(guests.get(player.guestId()));
                } else {
                    team.getGuests().add(saveGuest(player.newGuestName(), callerId));
                }
            }
            TeamInstance saved = teamInstanceRepository.save(team);
            participantMetadataService.createTeamMetadata(saved);
            return saved.getId();
        }
        GamePlayerRequest player = side.players().getFirst();
        IndividualParticipant participant = new IndividualParticipant();
        participant.setGame(game);
        if (player.userId() != null) {
            participant.setUserId(player.userId());
        } else if (player.guestId() != null) {
            participant.setGuestParticipantId(player.guestId());
        } else {
            participant.setGuestParticipantId(
                    saveGuest(player.newGuestName(), callerId).getId());
        }
        IndividualParticipant saved = individualParticipantRepository.save(participant);
        participantMetadataService.createIndividualMetadata(saved);
        return saved.getId();
    }

    private GuestParticipant saveGuest(String displayName, Long callerId) {
        GuestParticipant guest = new GuestParticipant();
        guest.setDisplayName(displayName);
        guest.setAddedByUserId(callerId);
        guest.setSource(GuestSource.ORGANIZER);
        return guestParticipantRepository.save(guest);
    }

    private void saveScores(
            SportType sportType, ParticipationType type, List<LogGameSideRequest> sides, List<Long> sideIds) {
        for (int i = 0; i < sides.size(); i++) {
            ParticipantMetadataInputGraphQLDto score = sides.get(i).score();
            try {
                if (type == ParticipationType.TEAM) {
                    participantMetadataService.updateTeamMetadata(sideIds.get(i), sportType, score);
                } else {
                    participantMetadataService.updateIndividualMetadata(sideIds.get(i), sportType, score);
                }
            } catch (ScoreOfAnotherSportException e) {
                throw new InvalidInputException(sideField(i) + ".score", "INVALID_SCORE");
            }
        }
    }

    private static String sideField(int index) {
        return "sides[" + index + "]";
    }

    private static String playerField(int side, int player) {
        return sideField(side) + ".players[" + player + "]";
    }
}
