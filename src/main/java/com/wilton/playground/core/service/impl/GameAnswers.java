package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameGroupMembers;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameAnswers {

    static final Comparator<GameAthlete> LONGEST_WAITING_FIRST =
            Comparator.comparing(GameAthlete::getWaitingSince).thenComparing(GameAthlete::getId);

    private final GameAthleteRepository gameAthleteRepository;
    private final GameSideRepository gameSideRepository;
    private final GameSides gameSides;
    private final GameScoreService gameScoreService;
    private final PersonService personService;
    private final GameGroupMembers gameGroupMembers;
    private final Clock clock;

    @Autowired
    GameAnswers(
            GameAthleteRepository gameAthleteRepository,
            GameSideRepository gameSideRepository,
            GameSides gameSides,
            GameScoreService gameScoreService,
            PersonService personService,
            GameGroupMembers gameGroupMembers) {
        this(
                gameAthleteRepository,
                gameSideRepository,
                gameSides,
                gameScoreService,
                personService,
                gameGroupMembers,
                Clock.systemUTC());
    }

    GameAnswers(
            GameAthleteRepository gameAthleteRepository,
            GameSideRepository gameSideRepository,
            GameSides gameSides,
            GameScoreService gameScoreService,
            PersonService personService,
            GameGroupMembers gameGroupMembers,
            Clock clock) {
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameSides = gameSides;
        this.gameScoreService = gameScoreService;
        this.personService = personService;
        this.gameGroupMembers = gameGroupMembers;
        this.clock = clock;
    }

    boolean isComing(Game game) {
        return ComingGames.isComing(game, clock.instant());
    }

    boolean hasBegun(Game game) {
        return ComingGames.hasBegun(game, clock.instant());
    }

    void putMakerIn(Game newGame, Long makerId) {
        Instant now = clock.instant();
        if (!ComingGames.isComing(newGame, now)) {
            return;
        }
        GameAthlete maker = new GameAthlete(newGame, ownPerson(makerId), null);
        maker.sayIn();
        gameAthleteRepository.save(maker);
        settle(newGame, now);
    }

    boolean putRegularsIn(Game game, List<Person> regulars) {
        Instant now = clock.instant();
        if (regulars.isEmpty() || !ComingGames.isComing(game, now)) {
            return false;
        }
        Roster roster = rosterOf(game, now);
        Attendance attendance = roster.attendance();
        List<GameAthlete> placed = new ArrayList<>();
        for (Person person : regulars) {
            GameAthlete athlete = Objects.requireNonNullElseGet(
                    roster.placeOf(person.getUserId()), () -> new GameAthlete(game, person, null));
            if (athlete.getAnswer() != null) {
                continue;
            }
            if (attendance.letsTheNextOneIn()) {
                athlete.sayIn();
                attendance = attendance.withOneMorePlaying();
            } else {
                athlete.waitSince(now);
                attendance = attendance.withOneMoreWaiting();
            }
            placed.add(athlete);
        }
        if (placed.isEmpty()) {
            return false;
        }
        gameAthleteRepository.saveAll(placed);
        settle(game, now);
        return true;
    }

    void sayIn(LockedGame locked, Long userId, Long sideId) {
        Game game = locked.game();
        Instant now = clock.instant();
        requireComing(game, now);
        if (sideId != null
                && (game.getLeagueId() != null || gameSides.ruleOf(game).isSingles())) {
            throw new InvalidRequestException();
        }
        Roster roster = rosterOf(game, now);
        GameAthlete athlete = roster.placeOf(userId);
        if (athlete == null) {
            athlete = new GameAthlete(game, ownPerson(userId), null);
        }
        if (!athlete.isPlays() && !roster.attendance().letsTheNextOneIn()) {
            if (athlete.getAnswer() != GameAnswer.WAITING) {
                athlete.waitSince(now);
            }
            gameAthleteRepository.save(athlete);
            return;
        }
        if (sideId != null && !athlete.isOn(sideId)) {
            athlete.moveTo(gameSides.lockSideWithRoom(sideId, game));
        }
        athlete.sayIn();
        gameAthleteRepository.save(athlete);
        settle(game, now);
    }

    boolean sayCannot(LockedGame locked, Long userId) {
        Game game = locked.game();
        requireComing(game, clock.instant());
        GameAthlete athlete = gameAthleteRepository
                .findByGame_IdAndPerson_UserId(game.getId(), userId)
                .orElse(null);
        if (athlete != null) {
            return takeOff(locked, List.of(athlete), userId);
        }
        if (!accountsExpectedIn(game).test(userId)) {
            return false;
        }
        GameAthlete absent = new GameAthlete(game, ownPerson(userId), null);
        absent.sayOut();
        gameAthleteRepository.save(absent);
        return true;
    }

    void putIn(LockedGame locked, GameSide side, Collection<Person> persons, UUID requestId, Long actorId) {
        Game game = locked.game();
        Roster roster = rosterOf(game, clock.instant());
        List<GameAthlete> athletes = persons.stream()
                .map(person -> Objects.requireNonNullElseGet(
                        roster.placeOf(person.getUserId()), () -> new GameAthlete(game, person, requestId)))
                .toList();
        if (roster.attendance().coming()
                && athletes.stream().anyMatch(athlete -> hasToAnswerThemselves(athlete, game, actorId))) {
            throw new WrongStateException();
        }
        long newcomers = athletes.stream().filter(athlete -> !athlete.isPlays()).count();
        if (!roster.attendance().hasRoomFor(newcomers)) {
            throw new FullException();
        }
        for (GameAthlete athlete : athletes) {
            athlete.sayIn();
            if (side != null) {
                athlete.moveTo(side);
            }
        }
        gameAthleteRepository.saveAll(athletes);
    }

    private static boolean hasToAnswerThemselves(GameAthlete athlete, Game game, Long actorId) {
        return actorId.equals(athlete.getPerson().getUserId())
                ? game.getLeagueId() == null && !athlete.isPlays()
                : athlete.getAnswer() == GameAnswer.OUT;
    }

    GameAthlete bring(LockedGame locked, GameSide side, Person guest, UUID requestId, Long hostUserId) {
        Game game = locked.game();
        Instant now = clock.instant();
        GameAthlete athlete = GameAthlete.guestOf(rosterOf(game, now).placeOf(hostUserId), guest, requestId);
        athlete.sayIn();
        if (side != null) {
            athlete.moveTo(side);
        }
        gameAthleteRepository.save(athlete);
        settle(game, now);
        return athlete;
    }

    boolean takeOff(LockedGame locked, Collection<GameAthlete> athletes, Long actorId) {
        Game game = locked.game();
        Predicate<Long> isExpected = accountsExpectedIn(game);
        Set<GameAthlete> losingTheirPlace = guestsOf(athletes);
        List<GameAthlete> sayingOut = new ArrayList<>();
        for (GameAthlete athlete : athletes) {
            Long userId = athlete.getPerson().getUserId();
            if (userId == null || !userId.equals(actorId) && !isExpected.test(userId)) {
                losingTheirPlace.add(athlete);
            } else if (athlete.getAnswer() != GameAnswer.OUT) {
                sayingOut.add(athlete);
            }
        }
        if (losingTheirPlace.isEmpty() && sayingOut.isEmpty()) {
            return false;
        }
        giveUpPlaces(game, losingTheirPlace, sayingOut);
        return true;
    }

    boolean removeAccount(LockedGame locked, Long userId) {
        Game game = locked.game();
        GameAthlete athlete = gameAthleteRepository
                .findByGame_IdAndPerson_UserId(game.getId(), userId)
                .orElse(null);
        if (athlete == null) {
            return false;
        }
        Set<GameAthlete> losingTheirPlace = guestsOf(List.of(athlete));
        losingTheirPlace.add(athlete);
        giveUpPlaces(game, losingTheirPlace, List.of());
        return true;
    }

    private Set<GameAthlete> guestsOf(Collection<GameAthlete> hosts) {
        return new LinkedHashSet<>(gameAthleteRepository.findByBroughtBy_IdIn(
                hosts.stream().map(GameAthlete::getId).toList()));
    }

    private void giveUpPlaces(Game game, Set<GameAthlete> losingTheirPlace, List<GameAthlete> sayingOut) {
        boolean ofLeague = game.getLeagueId() != null;
        Set<Long> sidesWithoutTheirAthlete = gameSides.ruleOf(game).isSingles()
                ? Stream.concat(losingTheirPlace.stream(), ofLeague ? Stream.empty() : sayingOut.stream())
                        .filter(athlete -> athlete.getSide() != null)
                        .map(athlete -> athlete.getSide().getId())
                        .collect(Collectors.toSet())
                : Set.of();
        gameAthleteRepository.deleteAll(losingTheirPlace);
        for (GameAthlete athlete : sayingOut) {
            athlete.sayOut();
            if (!ofLeague) {
                athlete.leaveSide();
            }
        }
        deleteSides(sidesWithoutTheirAthlete);
        settle(game, clock.instant());
    }

    private Predicate<Long> accountsExpectedIn(Game game) {
        if (game.getLeagueId() != null) {
            return _ -> true;
        }
        Long groupId = game.getGroupId();
        if (groupId == null) {
            return _ -> false;
        }
        return gameGroupMembers.accountIdsByGroupId(Set.of(groupId)).getOrDefault(groupId, Set.of())::contains;
    }

    void takeSideAway(LockedGame locked, GameSide side, Long actorId) {
        Game game = locked.game();
        List<GameAthlete> onSide = gameAthleteRepository.findByGame_IdOrderByIdAsc(game.getId()).stream()
                .filter(athlete -> athlete.isOn(side.getId()))
                .toList();
        if (gameSides.ruleOf(game).isSingles() && !onSide.isEmpty()) {
            takeOff(locked, onSide, actorId);
            return;
        }
        deleteSidesButKeepIn(onSide, Set.of(side.getId()));
    }

    void askAgain(Game game, Long moverId) {
        boolean ofLeague = game.getLeagueId() != null;
        boolean singles = gameSides.ruleOf(game).isSingles();
        List<GameAthlete> broughtAlong = new ArrayList<>();
        Set<Long> emptiedSides = new HashSet<>();
        for (GameAthlete athlete : gameAthleteRepository.findByGame_IdOrderByIdAsc(game.getId())) {
            Long userId = athlete.getPerson().getUserId();
            boolean isBroughtAlong = athlete.getBroughtById() != null;
            boolean staysIn = !isBroughtAlong && athlete.isPlays() && (userId == null || userId.equals(moverId));
            if (isBroughtAlong) {
                broughtAlong.add(athlete);
            } else if (!staysIn) {
                athlete.askAgain();
            }
            boolean keepsSide = ofLeague || singles && staysIn;
            if (!keepsSide) {
                if (staysIn) {
                    athlete.sayIn();
                }
                if (singles && athlete.getSide() != null) {
                    emptiedSides.add(athlete.getSide().getId());
                }
                athlete.leaveSide();
            }
        }
        gameAthleteRepository.deleteAll(broughtAlong);
        deleteSides(emptiedSides);
    }

    void settleAfterAChange(LockedGame locked) {
        Game game = locked.game();
        Instant now = clock.instant();
        if (!ComingGames.isComing(game, now)) {
            return;
        }
        ParticipationRule rule = gameSides.ruleOf(game);
        if (rule.isSingles() && !rule.addsASideEach(game.getPlaces())) {
            deleteSidesWithoutAScore(game);
        }
        settle(game, now);
    }

    boolean clearSidesForAnotherFormat(LockedGame locked) {
        Game game = locked.game();
        if (gameSides.ruleOf(game).isSingles()) {
            deleteSidesWithoutAScore(game);
        }
        return gameSideRepository.findByGame_IdIn(List.of(game.getId())).isEmpty();
    }

    private void deleteSidesWithoutAScore(Game game) {
        Set<Long> sideIds = gameSideRepository.findByGame_IdIn(List.of(game.getId())).stream()
                .map(GameSide::getId)
                .collect(Collectors.toSet());
        if (sideIds.isEmpty()) {
            return;
        }
        sideIds.removeAll(gameScoreService
                .scoresOf(game.getSportType().scoreKind(), sideIds)
                .keySet());
        List<GameAthlete> onThem = gameAthleteRepository.findByGame_IdOrderByIdAsc(game.getId()).stream()
                .filter(athlete -> athlete.getSide() != null
                        && sideIds.contains(athlete.getSide().getId()))
                .toList();
        deleteSidesButKeepIn(onThem, sideIds);
    }

    private void deleteSidesButKeepIn(List<GameAthlete> onThem, Set<Long> sideIds) {
        for (GameAthlete athlete : onThem) {
            athlete.sayIn();
            athlete.leaveSide();
        }
        deleteSides(sideIds);
    }

    private void settle(Game game, Instant now) {
        gameAthleteRepository.flush();
        Roster roster = rosterOf(game, now);
        List<GameAthlete> movingUp = roster.athletes().stream()
                .filter(athlete -> athlete.getAnswer() == GameAnswer.WAITING)
                .sorted(LONGEST_WAITING_FIRST)
                .limit(roster.attendance().movingUp())
                .toList();
        if (!movingUp.isEmpty()) {
            movingUp.forEach(GameAthlete::sayIn);
            gameAthleteRepository.flush();
        }
        if (gameSides.ruleOf(game).givesASideEach(game.getPlaces())) {
            giveASideEach(
                    game,
                    roster.athletes().stream().filter(GameAthlete::isPlays).toList());
        }
    }

    private void giveASideEach(Game game, List<GameAthlete> playing) {
        if (!ParticipationRule.allowsSidesOf(playing.size())) {
            return;
        }
        for (GameAthlete athlete : playing) {
            if (athlete.getSide() == null) {
                athlete.moveTo(gameSides.addSinglesSide(game));
            }
        }
    }

    private void deleteSides(Set<Long> sideIds) {
        if (!sideIds.isEmpty()) {
            gameAthleteRepository.flush();
            gameSideRepository.deleteAllByIdInBatch(sideIds);
        }
    }

    private Roster rosterOf(Game game, Instant now) {
        List<GameAthlete> athletes = gameAthleteRepository.findByGame_IdOrderByIdAsc(game.getId());
        long playing = athletes.stream().filter(GameAthlete::isPlays).count();
        long waiting = athletes.stream()
                .filter(athlete -> athlete.getAnswer() == GameAnswer.WAITING)
                .count();
        return new Roster(athletes, Attendance.of(game, now, playing, waiting));
    }

    private Person ownPerson(Long userId) {
        return personService.getOwnPersons(List.of(userId)).getFirst();
    }

    private static void requireComing(Game game, Instant now) {
        if (!ComingGames.isComing(game, now)) {
            throw new WrongStateException();
        }
    }

    private record Roster(List<GameAthlete> athletes, Attendance attendance) {

        GameAthlete placeOf(Long userId) {
            return athletes.stream()
                    .filter(athlete ->
                            userId != null && userId.equals(athlete.getPerson().getUserId()))
                    .findFirst()
                    .orElse(null);
        }
    }
}
