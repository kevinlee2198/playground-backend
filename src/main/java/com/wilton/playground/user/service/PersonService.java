package com.wilton.playground.user.service;

import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.List;

public interface PersonService {

    Person addGuest(String name, Long addedByUserId);

    /** The guests among these ids that this account typed in for a game. Nobody else's guest is in the answer. */
    List<Person> getOwnGuests(Collection<Long> ids, Long addedByUserId);

    List<Person> getPersons(Collection<Long> ids);
}
