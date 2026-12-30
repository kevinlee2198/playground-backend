package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameAthleteAdder {

    private final GameAthleteRepository gameAthleteRepository;
    private final PersonService personService;

    @Autowired
    GameAthleteAdder(GameAthleteRepository gameAthleteRepository, PersonService personService) {
        this.gameAthleteRepository = gameAthleteRepository;
        this.personService = personService;
    }

    void addAccounts(GameSide side, Collection<Long> userIds) {
        add(side, personService.getOwnPersons(userIds));
    }

    void add(GameSide side, Collection<Person> persons) {
        addAll(
                side,
                persons.stream().map(person -> new GameAthlete(side, person)).toList());
    }

    void add(GameSide side, Person person, UUID requestId) {
        addAll(side, List.of(new GameAthlete(side, person, requestId)));
    }

    private void addAll(GameSide side, List<GameAthlete> athletes) {
        if (athletes.isEmpty()) {
            return;
        }
        List<Person> persons = new ArrayList<>(
                gameAthleteRepository.findPersonsByGameId(side.getGame().getId()));
        athletes.forEach(athlete -> persons.add(athlete.getPerson()));
        if (isAnyTwice(persons, Person::getId) || isAnyTwice(persons, Person::getUserId)) {
            throw new DuplicateException();
        }
        gameAthleteRepository.saveAll(athletes);
    }

    private static boolean isAnyTwice(List<Person> persons, Function<Person, Long> id) {
        Set<Long> seen = new HashSet<>();
        return !persons.stream().map(id).filter(Objects::nonNull).allMatch(seen::add);
    }
}
