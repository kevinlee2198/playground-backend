package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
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
    private final GameAnswers gameAnswers;

    @Autowired
    LineUps(
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameWriteGate gameWriteGate,
            PlayedGames playedGames,
            PersonService personService,
            TeamRosterChanges teamRosterChanges,
            GameEventPublisher gameEventPublisher,
            GameAnswers gameAnswers) {
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameWriteGate = gameWriteGate;
        this.playedGames = playedGames;
        this.personService = personService;
        this.teamRosterChanges = teamRosterChanges;
        this.gameEventPublisher = gameEventPublisher;
        this.gameAnswers = gameAnswers;
    }

    void put(LockedGame locked, GameSide side, Collection<Person> persons) {
        change(List.of(locked.game()), lineUp -> persons.forEach(person -> lineUp.add(person, side)));
    }

    void fillEmptySides(LockedGame locked) {
        change(List.of(locked.game()), lineUp -> {
            List<GameSide> empty = lineUp.sidesOfLeagueTeams().stream()
                    .filter(side -> lineUp.places.stream().noneMatch(place -> place.isOn(side.getId())))
                    .toList();
            if (empty.isEmpty()) {
                return;
            }
            List<TimeOnTeam> times = teamRosterChanges.since(
                    empty.stream().map(GameSide::getLeagueTeamId).toList(), Instant.now());
            for (GameSide side : empty) {
                times.stream()
                        .filter(time -> time.isNowOn(side.getLeagueTeamId()))
                        .forEach(time -> lineUp.add(time.person(), side));
            }
        });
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
        List<LockedGame> locked = gameWriteGate.lockForWrite(gameRepository.findIdsByPersonId(from.getId()));
        if (!playedGames
                .findPersonsWhoPlayedWith(Set.of(from.getId()), to.getUserId())
                .isEmpty()) {
            throw new WrongStateException();
        }
        List<Game> games = locked.stream().map(LockedGame::game).toList();
        Set<Long> withAPlaceToSpare = new HashSet<>();
        change(
                without(playedGames.playedAmong(games), games),
                lineUp -> lineUp.pass(from, to, spare -> {
                    if (spare.getGame().getLeagueId() == null) {
                        withAPlaceToSpare.add(spare.getGame().getId());
                    } else {
                        lineUp.remove(List.of(spare));
                    }
                }));
        gameAnswers.removeTypedName(
                locked.stream()
                        .filter(game -> withAPlaceToSpare.contains(game.game().getId()))
                        .toList(),
                from.getId(),
                to.getUserId());
        idsOf(games).forEach(gameEventPublisher::pushGameChanged);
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
            lineUp.pass(taken.get(i), ownRows.get(i), spare -> lineUp.remove(List.of(spare)));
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
        return lockOpenToTheRoster(gameIds, now).stream().map(LockedGame::game).toList();
    }

    List<LockedGame> lockOpenToTheRoster(Collection<Long> gameIds, Instant now) {
        List<LockedGame> ahead = gameWriteGate.lockForWrite(gameIds).stream()
                .filter(locked -> ComingGames.isComingOrCancelled(locked.game(), now))
                .toList();
        Set<Long> played = playedGames.among(
                ahead.stream().map(locked -> locked.game().getId()).toList());
        return ahead.stream()
                .filter(locked -> !played.contains(locked.game().getId()))
                .toList();
    }

    private static List<Game> without(Set<Long> gameIds, List<Game> games) {
        return games.stream().filter(game -> !gameIds.contains(game.getId())).toList();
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

        private void pass(Person from, Person to, Consumer<GameAthlete> giveUp) {
            GameAthlete place = places.stream()
                    .filter(each -> each.getPerson().getId().equals(from.getId()))
                    .findFirst()
                    .orElse(null);
            if (place == null) {
                return;
            }
            List<GameAthlete> own =
                    placesOf(to).stream().filter(each -> each != place).toList();
            if (own.stream().anyMatch(each -> countsBefore(each, place))) {
                giveUp.accept(place);
                return;
            }
            remove(own);
            place.passTo(to);
            changed = true;
        }

        private static boolean countsBefore(GameAthlete own, GameAthlete ofTheName) {
            return own.isPlays()
                    || own.getAnswer() == GameAnswer.OUT
                    || own.getAnswer() != null && !ofTheName.isPlays();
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
