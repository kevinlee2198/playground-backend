package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.TeamRosterChanges;
import com.wilton.playground.core.service.TeamRosterChanges.TimeOnTeam;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class LineUps {

    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameWriteGate gameWriteGate;
    private final PlayedGames playedGames;
    private final PersonService personService;
    private final TeamRosterChanges teamRosterChanges;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    LineUps(
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameWriteGate gameWriteGate,
            PlayedGames playedGames,
            PersonService personService,
            TeamRosterChanges teamRosterChanges,
            GameEventPublisher gameEventPublisher) {
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameWriteGate = gameWriteGate;
        this.playedGames = playedGames;
        this.personService = personService;
        this.teamRosterChanges = teamRosterChanges;
        this.gameEventPublisher = gameEventPublisher;
    }

    void put(LockedGame locked, GameSide side, Collection<Person> persons) {
        change(List.of(locked.game()), lineUp -> persons.forEach(person -> lineUp.add(person, side)));
    }

    void joined(Long leagueTeamId, Person person) {
        change(openGamesOf(leagueTeamId), lineUp -> lineUp.add(person, lineUp.sideOf(leagueTeamId)));
    }

    void left(Long leagueTeamId, Person person, Set<Long> stillOnLeagueTeamIds) {
        change(
                openGamesOf(leagueTeamId),
                lineUp -> lineUp.leaveTeam(person, leagueTeamId, stillOnLeagueTeamIds::contains));
    }

    void leftLeague(Long leagueId, Person person) {
        Instant now = Instant.now();
        List<Long> gameIds = gameRepository.findComingOrCancelledIdsOfPersonByLeagueId(
                leagueId, person.getId(), person.getUserId(), now);
        change(openToTheRoster(gameIds, now), lineUp -> lineUp.remove(lineUp.placesOf(person)));
    }

    void sameAccount(Person from, Person to) {
        Instant now = Instant.now();
        List<Game> games = locked(gameRepository.findComingOrEverCancelledIdsOfPerson(from.getId(), now));
        List<Game> cancelled = games.stream()
                .filter(game -> game.getGameStatus() == GameStatus.CANCELLED)
                .toList();
        List<Game> coming =
                games.stream().filter(game -> ComingGames.isComing(game, now)).toList();
        List<Game> notPlayed = new ArrayList<>(without(playedGames.withNumbersAmong(idsOf(cancelled)), cancelled));
        notPlayed.addAll(without(playedGames.among(idsOf(coming)), coming));
        change(notPlayed, lineUp -> lineUp.pass(from, to));
    }

    void openAgain(LockedGame locked, Instant closedAt) {
        Game game = locked.game();
        if (ComingGames.isComing(game, Instant.now())
                && playedGames.among(Set.of(game.getId())).isEmpty()) {
            catchUp(locked, closedAt);
        }
    }

    void catchUp(LockedGame locked, Instant oldStart) {
        change(List.of(locked.game()), lineUp -> {
            passTakenNames(lineUp);
            teamRosterChanges
                    .leftLeagueSince(locked.game().getLeagueId(), oldStart)
                    .forEach(person -> lineUp.remove(lineUp.placesOf(person)));
            List<GameSide> sides = lineUp.sidesOfLeagueTeams();
            List<TimeOnTeam> times = teamRosterChanges.since(
                    sides.stream().map(GameSide::getLeagueTeamId).toList(), oldStart);
            for (TimeOnTeam time : times) {
                if (!isOnTeamNow(time.person(), time.leagueTeamId(), times)) {
                    lineUp.leaveTeam(
                            time.person(),
                            time.leagueTeamId(),
                            leagueTeamId -> isOnTeamNow(time.person(), leagueTeamId, times));
                }
            }
            for (GameSide side : sides) {
                times.stream()
                        .filter(time -> time.isNowOn(side.getLeagueTeamId()))
                        .filter(time -> time.joinedAt().isAfter(oldStart))
                        .forEach(time -> lineUp.add(time.person(), side));
            }
        });
    }

    private void passTakenNames(LineUp lineUp) {
        List<Person> taken = lineUp.places.stream()
                .map(GameAthlete::getPerson)
                .filter(person -> person.getSource() != null && person.getUserId() != null)
                .toList();
        List<Person> ownRows = personService.getOwnPersons(
                taken.stream().map(Person::getUserId).toList());
        for (int i = 0; i < taken.size(); i++) {
            lineUp.pass(taken.get(i), ownRows.get(i));
        }
    }

    private static boolean isOnTeamNow(Person person, Long leagueTeamId, List<TimeOnTeam> times) {
        return times.stream()
                .anyMatch(time -> time.isNowOn(leagueTeamId) && time.person().isSameAs(person));
    }

    private List<Game> openGamesOf(Long leagueTeamId) {
        Instant now = Instant.now();
        return openToTheRoster(gameRepository.findComingOrCancelledIdsByLeagueTeamId(leagueTeamId, now), now);
    }

    private List<Game> openToTheRoster(List<Long> gameIds, Instant now) {
        List<Game> ahead = locked(gameIds).stream()
                .filter(game -> ComingGames.isComingOrCancelled(game, now))
                .toList();
        return without(playedGames.among(idsOf(ahead)), ahead);
    }

    private static List<Game> without(Set<Long> gameIds, List<Game> games) {
        return games.stream().filter(game -> !gameIds.contains(game.getId())).toList();
    }

    private List<Game> locked(List<Long> gameIds) {
        return gameWriteGate.lockForWrite(gameIds).stream()
                .map(LockedGame::game)
                .toList();
    }

    private void change(List<Game> lockedGames, Consumer<LineUp> change) {
        if (lockedGames.isEmpty()) {
            return;
        }
        List<Long> gameIds = idsOf(lockedGames);
        Map<Long, List<GameSide>> sides = gameSideRepository.findByGame_IdInOrderBySideNumberAsc(gameIds).stream()
                .collect(Collectors.groupingBy(side -> side.getGame().getId()));
        Map<Long, List<GameAthlete>> places = gameAthleteRepository.findByGame_IdInOrderByIdAsc(gameIds).stream()
                .collect(Collectors.groupingBy(place -> place.getGame().getId()));
        for (Long gameId : gameIds) {
            LineUp lineUp = new LineUp(sides.getOrDefault(gameId, List.of()), places.getOrDefault(gameId, List.of()));
            change.accept(lineUp);
            if (lineUp.changed) {
                gameEventPublisher.pushGameChanged(gameId);
            }
        }
    }

    private static List<Long> idsOf(List<Game> games) {
        return games.stream().map(Game::getId).toList();
    }

    private class LineUp {
        private final List<GameSide> sides;
        private final List<GameAthlete> places;
        private boolean changed;

        private LineUp(List<GameSide> sides, List<GameAthlete> places) {
            this.sides = sides;
            this.places = new ArrayList<>(places);
        }

        private List<GameSide> sidesOfLeagueTeams() {
            return sides.stream().filter(side -> side.getLeagueTeamId() != null).toList();
        }

        private GameSide sideOf(Long leagueTeamId) {
            return sides.stream()
                    .filter(side -> leagueTeamId.equals(side.getLeagueTeamId()))
                    .findFirst()
                    .orElseThrow();
        }

        private List<GameAthlete> placesOf(Person person) {
            return places.stream()
                    .filter(place -> place.getPerson().isSameAs(person))
                    .toList();
        }

        private void add(Person person, GameSide side) {
            List<GameAthlete> theirs = placesOf(person);
            if (theirs.isEmpty()) {
                places.add(gameAthleteRepository.save(new GameAthlete(side, person)));
                changed = true;
            } else if (theirs.getFirst().getSide() == null) {
                move(theirs.getFirst(), side);
            }
        }

        private void leaveTeam(Person person, Long leagueTeamId, Predicate<Long> isOnTeam) {
            GameSide left = sideOf(leagueTeamId);
            List<GameAthlete> onSide = placesOf(person).stream()
                    .filter(place -> place.isOn(left.getId()))
                    .toList();
            GameSide other = sidesOfLeagueTeams().stream()
                    .filter(side -> side != left && isOnTeam.test(side.getLeagueTeamId()))
                    .findFirst()
                    .orElse(null);
            if (other == null) {
                remove(onSide);
            } else {
                onSide.forEach(place -> move(place, other));
            }
        }

        private void pass(Person from, Person to) {
            GameAthlete place = places.stream()
                    .filter(each -> each.getPerson().getId().equals(from.getId()))
                    .findFirst()
                    .orElse(null);
            if (place == null) {
                return;
            }
            if (placesOf(to).stream().anyMatch(each -> each != place)) {
                remove(List.of(place));
            } else {
                place.passTo(to);
                changed = true;
            }
        }

        private void move(GameAthlete place, GameSide side) {
            place.moveTo(side);
            changed = true;
        }

        private void remove(List<GameAthlete> gone) {
            gameAthleteRepository.deleteAllByIdInBatch(
                    gone.stream().map(GameAthlete::getId).toList());
            changed |= places.removeAll(gone);
        }
    }
}
