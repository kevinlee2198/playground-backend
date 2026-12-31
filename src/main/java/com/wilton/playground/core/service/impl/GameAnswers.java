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
import com.wilton.playground.core.service.dto.event.AnswersChangedEvent;
import com.wilton.playground.core.service.dto.event.AthleteCannotComeEvent;
import com.wilton.playground.core.service.dto.event.PlaceFreeEvent;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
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
    private final ApplicationEventPublisher applicationEventPublisher;
    private final Clock clock;

    @Autowired
    GameAnswers(
            GameAthleteRepository gameAthleteRepository,
            GameSideRepository gameSideRepository,
            GameSides gameSides,
            GameScoreService gameScoreService,
            PersonService personService,
            GameGroupMembers gameGroupMembers,
            ApplicationEventPublisher applicationEventPublisher) {
        this(
                gameAthleteRepository,
                gameSideRepository,
                gameSides,
                gameScoreService,
                personService,
                gameGroupMembers,
                applicationEventPublisher,
                Clock.systemUTC());
    }

    GameAnswers(
            GameAthleteRepository gameAthleteRepository,
            GameSideRepository gameSideRepository,
            GameSides gameSides,
            GameScoreService gameScoreService,
            PersonService personService,
            GameGroupMembers gameGroupMembers,
            ApplicationEventPublisher applicationEventPublisher,
            Clock clock) {
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameSides = gameSides;
        this.gameScoreService = gameScoreService;
        this.personService = personService;
        this.gameGroupMembers = gameGroupMembers;
        this.applicationEventPublisher = applicationEventPublisher;
        this.clock = clock;
    }

    boolean isComing(Game game) {
        return ComingGames.isComing(game, clock.instant());
    }

    boolean hasBegun(Game game) {
        return ComingGames.hasBegun(game, clock.instant());
    }

    boolean playsOnTheLastDay(GameAthlete athlete) {
        return athlete.isPlays() && Attendance.isLastDay(athlete.getGame(), clock.instant());
    }

    void tellOfADropOut(GameAthlete athlete, boolean late) {
        Long inviterId = athlete.getInvitedById();
        if (late || inviterId != null) {
            applicationEventPublisher.publishEvent(new AthleteCannotComeEvent(
                    athlete.getGame().getId(), athlete.getPerson().getUserId(), late, inviterId));
        }
    }

    void putMakerIn(Game newGame, Long makerId) {
        Instant now = clock.instant();
        if (!ComingGames.isComing(newGame, now)) {
            return;
        }
        GameAthlete maker = new GameAthlete(newGame, ownPerson(makerId), null);
        maker.sayIn();
        gameAthleteRepository.save(maker);
        settle(newGame, now, false);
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
        settle(game, now, false);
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
        settle(game, now, false);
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
        if (!isExpectedIn(game, userId)) {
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
        List<GameAthlete> notInBefore = athletes.stream()
                .filter(athlete -> athlete.getAnswer() != GameAnswer.IN)
                .toList();
        for (GameAthlete athlete : athletes) {
            athlete.sayIn();
            if (side != null) {
                athlete.moveTo(side);
            }
        }
        gameAthleteRepository.saveAll(athletes);
        if (roster.attendance().coming()) {
            tellOfAnAnswer(game, GameAnswer.IN, notInBefore, actorId);
        }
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
        settle(game, now, false);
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
        List<GameAthlete> takenOff = athletes.stream()
                .filter(athlete -> athlete.getAnswer() != GameAnswer.OUT)
                .toList();
        tell(List.of(giveUpPlaces(game, losingTheirPlace, sayingOut)), actorId);
        tellOfAnAnswer(game, GameAnswer.OUT, takenOff, actorId);
        return true;
    }

    Set<Long> removeAccount(Collection<LockedGame> lockedGames, Long userId) {
        return remove(
                lockedGames, gameId -> gameAthleteRepository.findByGame_IdAndPerson_UserId(gameId, userId), userId);
    }

    Set<Long> removeTypedName(Collection<LockedGame> lockedGames, Long personId, Long actorId) {
        return remove(
                lockedGames, gameId -> gameAthleteRepository.findByGame_IdAndPerson_Id(gameId, personId), actorId);
    }

    private Set<Long> remove(
            Collection<LockedGame> lockedGames, Function<Long, Optional<GameAthlete>> placeIn, Long actorId) {
        List<Settled> settled = new ArrayList<>();
        for (LockedGame locked : lockedGames) {
            Game game = locked.game();
            placeIn.apply(game.getId()).ifPresent(athlete -> {
                Set<GameAthlete> losingTheirPlace = guestsOf(List.of(athlete));
                losingTheirPlace.add(athlete);
                settled.add(giveUpPlaces(game, losingTheirPlace, List.of()));
            });
        }
        tell(settled, actorId);
        return settled.stream().map(Settled::gameId).collect(Collectors.toSet());
    }

    private Set<GameAthlete> guestsOf(Collection<GameAthlete> hosts) {
        return new LinkedHashSet<>(gameAthleteRepository.findByBroughtBy_IdIn(
                hosts.stream().map(GameAthlete::getId).toList()));
    }

    private Settled giveUpPlaces(Game game, Set<GameAthlete> losingTheirPlace, List<GameAthlete> sayingOut) {
        boolean ofLeague = game.getLeagueId() != null;
        boolean aPlayerGoes =
                Stream.concat(losingTheirPlace.stream(), sayingOut.stream()).anyMatch(GameAthlete::isPlays);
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
        return settle(game, clock.instant(), aPlayerGoes);
    }

    boolean isExpectedIn(Game game, Long userId) {
        return accountsExpectedIn(game).test(userId);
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

    void forgetMembersWhoCannotCome(Game gameOfAGroup) {
        Predicate<Long> isMember = accountsExpectedIn(gameOfAGroup);
        gameAthleteRepository.deleteAll(gameAthleteRepository.findByGame_IdOrderByIdAsc(gameOfAGroup.getId()).stream()
                .filter(athlete -> athlete.getAnswer() == GameAnswer.OUT && athlete.getInvitedById() == null)
                .filter(athlete -> athlete.getPerson().getUserId() != null
                        && isMember.test(athlete.getPerson().getUserId()))
                .toList());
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

    Settled settleAfterAChange(LockedGame locked, boolean hasOtherPlaces) {
        Game game = locked.game();
        Instant now = clock.instant();
        if (!ComingGames.isComing(game, now)) {
            return Settled.withoutNews(game.getId());
        }
        ParticipationRule rule = gameSides.ruleOf(game);
        if (rule.isSingles() && !rule.addsASideEach(game.getPlaces())) {
            deleteSidesWithoutAScore(game);
        }
        return settle(game, now, hasOtherPlaces);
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

    void tell(Collection<Settled> settled, Long actorId) {
        Map<Long, List<Long>> gameIdsByAccount = new HashMap<>();
        for (Settled game : settled) {
            for (Long accountId : game.movedUpIds()) {
                gameIdsByAccount
                        .computeIfAbsent(accountId, _ -> new ArrayList<>())
                        .add(game.gameId());
            }
        }
        gameIdsByAccount.remove(actorId);
        if (!gameIdsByAccount.isEmpty()) {
            applicationEventPublisher.publishEvent(AnswersChangedEvent.movedUp(gameIdsByAccount));
        }
        settled.stream()
                .filter(Settled::hasAPlaceForWhoWaits)
                .forEach(game -> applicationEventPublisher.publishEvent(new PlaceFreeEvent(game.gameId(), actorId)));
    }

    private void tellOfAnAnswer(Game game, GameAnswer answer, Collection<GameAthlete> changed, Long actorId) {
        Map<Long, List<Long>> gameIdsByAccount = changed.stream()
                .map(athlete -> athlete.getPerson().getUserId())
                .filter(accountId -> accountId != null && !accountId.equals(actorId))
                .collect(Collectors.toMap(Function.identity(), _ -> List.of(game.getId())));
        if (!gameIdsByAccount.isEmpty()) {
            applicationEventPublisher.publishEvent(AnswersChangedEvent.by(actorId, answer, gameIdsByAccount));
        }
    }

    private Settled settle(Game game, Instant now, boolean mayHaveNewRoom) {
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
        return new Settled(
                game.getId(),
                movingUp.stream()
                        .map(athlete -> athlete.getPerson().getUserId())
                        .filter(Objects::nonNull)
                        .toList(),
                mayHaveNewRoom && roster.attendance().hasAPlaceForWhoWaits());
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
