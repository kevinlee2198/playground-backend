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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
        change(List.of(locked.game()), lineUp -> {
            boolean changed = false;
            for (Person person : persons) {
                changed |= lineUp.add(person, side);
            }
            return changed;
        });
    }

    void joined(Long leagueTeamId, Person person) {
        Instant now = Instant.now();
        change(
                openToTheRoster(gameRepository.findComingOrCancelledIdsByLeagueTeamId(leagueTeamId, now), now),
                lineUp -> lineUp.add(person, lineUp.sideOf(leagueTeamId)));
    }

    void left(Long leagueTeamId, Person person, Set<Long> stillOnLeagueTeamIds) {
        Instant now = Instant.now();
        change(
                openToTheRoster(gameRepository.findComingOrCancelledIdsByLeagueTeamId(leagueTeamId, now), now),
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
        Set<Long> played = new HashSet<>(playedGames.among(idsOf(coming)));
        played.addAll(playedGames.withNumbersAmong(idsOf(cancelled)));
        change(
                Stream.concat(cancelled.stream(), coming.stream())
                        .filter(game -> !played.contains(game.getId()))
                        .toList(),
                lineUp -> lineUp.pass(from, to));
    }

    void catchUp(LockedGame locked, Instant oldStart) {
        change(List.of(locked.game()), lineUp -> {
            boolean changed = passTakenNames(lineUp);
            List<GameSide> sides = lineUp.sidesOfLeagueTeams();
            List<TimeOnTeam> times = teamRosterChanges.since(
                    sides.stream().map(GameSide::getLeagueTeamId).toList(), oldStart);
            for (TimeOnTeam time : times) {
                if (time.endedAt() != null && !isOnTeamNow(time.person(), time.leagueTeamId(), times)) {
                    changed |= lineUp.leaveTeam(
                            time.person(),
                            time.leagueTeamId(),
                            leagueTeamId -> isOnTeamNow(time.person(), leagueTeamId, times));
                }
            }
            for (GameSide side : sides) {
                for (TimeOnTeam time : times) {
                    if (time.endedAt() == null
                            && time.leagueTeamId().equals(side.getLeagueTeamId())
                            && time.joinedAt().isAfter(oldStart)) {
                        changed |= lineUp.add(time.person(), side);
                    }
                }
            }
            return changed;
        });
    }

    private boolean passTakenNames(LineUp lineUp) {
        List<Person> taken = lineUp.places.stream()
                .map(GameAthlete::getPerson)
                .filter(person -> person.getSource() != null && person.getUserId() != null)
                .toList();
        List<Person> ownRows = personService.getOwnPersons(
                taken.stream().map(Person::getUserId).toList());
        boolean changed = false;
        for (int i = 0; i < taken.size(); i++) {
            changed |= lineUp.pass(taken.get(i), ownRows.get(i));
        }
        return changed;
    }

    private static boolean isOnTeamNow(Person person, Long leagueTeamId, List<TimeOnTeam> times) {
        return times.stream()
                .anyMatch(time -> time.endedAt() == null
                        && time.leagueTeamId().equals(leagueTeamId)
                        && time.person().isSameAs(person));
    }

    private List<Game> openToTheRoster(List<Long> gameIds, Instant now) {
        List<Game> ahead = locked(gameIds).stream()
                .filter(game -> ComingGames.isComingOrCancelled(game, now))
                .toList();
        Set<Long> played = playedGames.among(idsOf(ahead));
        return ahead.stream().filter(game -> !played.contains(game.getId())).toList();
    }

    private List<Game> locked(List<Long> gameIds) {
        return gameWriteGate.lockForWrite(gameIds).stream()
                .map(LockedGame::game)
                .toList();
    }

    private void change(List<Game> lockedGames, Predicate<LineUp> change) {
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
            if (change.test(lineUp)) {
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

        private boolean add(Person person, GameSide side) {
            List<GameAthlete> theirs = placesOf(person);
            if (theirs.isEmpty()) {
                places.add(gameAthleteRepository.save(new GameAthlete(side, person)));
                return true;
            }
            GameAthlete place = theirs.getFirst();
            if (place.getSide() != null) {
                return false;
            }
            place.moveTo(side);
            return true;
        }

        private boolean leaveTeam(Person person, Long leagueTeamId, Predicate<Long> isOnTeam) {
            GameSide left = sideOf(leagueTeamId);
            List<GameAthlete> onSide = placesOf(person).stream()
                    .filter(place -> place.isOn(left.getId()))
                    .toList();
            GameSide other = sides.stream()
                    .filter(side -> side != left && side.getLeagueTeamId() != null)
                    .filter(side -> isOnTeam.test(side.getLeagueTeamId()))
                    .findFirst()
                    .orElse(null);
            if (other == null) {
                return remove(onSide);
            }
            onSide.forEach(place -> place.moveTo(other));
            return !onSide.isEmpty();
        }

        private boolean pass(Person from, Person to) {
            GameAthlete place = places.stream()
                    .filter(each -> each.getPerson().getId().equals(from.getId()))
                    .findFirst()
                    .orElse(null);
            if (place == null) {
                return false;
            }
            if (placesOf(to).stream().anyMatch(each -> each != place)) {
                return remove(List.of(place));
            }
            place.passTo(to);
            return true;
        }

        private boolean remove(List<GameAthlete> gone) {
            gameAthleteRepository.deleteAll(gone);
            places.removeAll(gone);
            return !gone.isEmpty();
        }
    }
}
