package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.core.domain.GamePlayer;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GamePlayerRepository;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GamePlayerAdder {

    private final GamePlayerRepository gamePlayerRepository;
    private final PersonService personService;

    @Autowired
    GamePlayerAdder(GamePlayerRepository gamePlayerRepository, PersonService personService) {
        this.gamePlayerRepository = gamePlayerRepository;
        this.personService = personService;
    }

    void addAccounts(GameSide side, Collection<Long> userIds) {
        add(side, personService.getOwnPersons(userIds));
    }

    void add(GameSide side, Collection<Person> persons) {
        if (persons.isEmpty()) {
            return;
        }
        List<Person> players = new ArrayList<>(
                gamePlayerRepository.findPersonsByGameId(side.getGame().getId()));
        players.addAll(persons);
        if (isAnyTwice(players, Person::getId) || isAnyTwice(players, Person::getUserId)) {
            throw new DuplicateException();
        }
        gamePlayerRepository.saveAll(
                persons.stream().map(person -> new GamePlayer(side, person)).toList());
    }

    private static boolean isAnyTwice(List<Person> players, Function<Person, Long> id) {
        Set<Long> seen = new HashSet<>();
        return !players.stream().map(id).filter(Objects::nonNull).allMatch(seen::add);
    }
}
