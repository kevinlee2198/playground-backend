package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.GamesToSchedule;
import com.wilton.playground.core.service.dto.GamesToSchedule.GameToSchedule;
import com.wilton.playground.core.service.dto.GamesToSchedule.LineUp;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.hibernate.Session;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameScheduling {

    private static final int ROWS_IN_ONE_STATEMENT = 1000;

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameMetadataService gameMetadataService;
    private final PlaceTimeZones placeTimeZones;
    private final PersonService personService;
    private final GameReminderMarks gameReminderMarks;

    @Autowired
    GameScheduling(
            EntityManager entityManager,
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameMetadataService gameMetadataService,
            PlaceTimeZones placeTimeZones,
            PersonService personService,
            GameReminderMarks gameReminderMarks) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameMetadataService = gameMetadataService;
        this.placeTimeZones = placeTimeZones;
        this.personService = personService;
        this.gameReminderMarks = gameReminderMarks;
    }

    private record Player(GameSide side, Person person) {}

    List<Long> schedule(GamesToSchedule schedule) {
        List<Game> games = gamesOf(schedule);
        personService.lockForShare(schedule.games().stream()
                .flatMap(game -> Stream.of(game.home(), game.away()))
                .flatMap(lineUp -> lineUp.persons().stream())
                .map(Person::getId)
                .distinct()
                .toList());

        List<GameSide> sides = new ArrayList<>();
        List<Player> players = new ArrayList<>();
        for (int i = 0; i < games.size(); i++) {
            GameToSchedule toSchedule = schedule.games().get(i);
            GameSide home = sideOf(games.get(i), 1, toSchedule.home());
            GameSide away = sideOf(games.get(i), 2, toSchedule.away());
            sides.add(home);
            sides.add(away);
            players.addAll(playersOnce(home, toSchedule.home(), away, toSchedule.away()));
        }

        saveInBatches(games, schedule.metadata(), sides);
        gameAthleteRepository.insertPlayers(
                players.stream().map(player -> player.side().getId()).toArray(Long[]::new),
                players.stream().map(player -> player.person().getId()).toArray(Long[]::new),
                schedule.organizerId());
        games.forEach(gameReminderMarks::gameMade);
        return games.stream().map(Game::getId).toList();
    }

    private void saveInBatches(List<Game> games, GameMetadataRequest metadata, List<GameSide> sides) {
        Session session = entityManager.unwrap(Session.class);
        session.setJdbcBatchSize(ROWS_IN_ONE_STATEMENT);
        gameRepository.saveAll(games);
        games.forEach(game -> gameMetadataService.createGameMetadata(game, metadata));
        gameSideRepository.saveAllAndFlush(sides);
        session.setJdbcBatchSize(null);
    }

    private List<Game> gamesOf(GamesToSchedule schedule) {
        String timeZone = placeTimeZones.zoneOf(schedule.place(), schedule.timeZone());
        Instant now = Instant.now();
        List<Game> games = new ArrayList<>();
        for (GameToSchedule toSchedule : schedule.games()) {
            if (schedule.place() == null && toSchedule.court() != null) {
                throw new InputNotAcceptedException();
            }
            Game game = new Game();
            game.setPlace(Place.atCourt(schedule.place(), toSchedule.court()));
            game.setTimeZone(timeZone);
            game.setStartDate(TimeZones.momentOf(toSchedule.localStart(), timeZone));
            game.setSportType(schedule.metadata().sportType());
            game.setSeasonId(schedule.seasonId());
            game.setKind(GameKind.REGULAR);
            game.setStatEntryMode(null);
            if (!ComingGames.isComing(game, now)) {
                throw new InputNotAcceptedException();
            }
            games.add(game);
        }
        return games;
    }

    private static GameSide sideOf(Game game, int number, LineUp lineUp) {
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(number);
        side.setLeagueTeamId(lineUp.leagueTeamId());
        return side;
    }

    private static List<Player> playersOnce(GameSide home, LineUp ofHome, GameSide away, LineUp ofAway) {
        List<Player> players = new ArrayList<>();
        Stream.concat(
                        ofHome.persons().stream().map(person -> new Player(home, person)),
                        ofAway.persons().stream().map(person -> new Player(away, person)))
                .filter(next ->
                        players.stream().noneMatch(there -> there.person().isSameAs(next.person())))
                .forEachOrdered(players::add);
        return players;
    }
}
