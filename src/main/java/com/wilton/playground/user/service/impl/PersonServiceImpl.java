package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PersonSource;
import com.wilton.playground.user.repository.PersonRepository;
import com.wilton.playground.user.service.PersonService;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
class PersonServiceImpl implements PersonService {

    private final PersonRepository personRepository;

    @Autowired
    PersonServiceImpl(PersonRepository personRepository) {
        this.personRepository = personRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Person> getOwnPersons(Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        Map<Long, Person> own = personRepository.findByUserIdInAndSourceIsNull(userIds).stream()
                .collect(Collectors.toMap(Person::getUserId, Function.identity()));
        Set<Long> missing = new HashSet<>(userIds);
        missing.removeAll(own.keySet());
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No person of their own for the accounts " + missing);
        }
        return userIds.stream().map(own::get).toList();
    }

    @Override
    @Transactional
    public Person addGuest(String name, Long addedByUserId) {
        return personRepository.save(Person.guest(accepted(name), addedByUserId));
    }

    @Override
    @Transactional
    public Person addMember(String name, Long addedByUserId) {
        return personRepository.save(Person.member(accepted(name), addedByUserId));
    }

    @Override
    @Transactional
    public void rename(Person person, String name) {
        person.setName(accepted(name));
        personRepository.save(person);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void giveTypedName(Person typedName, Long userId) {
        typedName.setUserId(userId);
        personRepository.save(typedName);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void takeTypedNameBack(Person typedName) {
        typedName.setUserId(null);
        personRepository.save(typedName);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Person> lockOwnGuests(Collection<Long> ids, Long addedByUserId) {
        return personRepository.findWithShareLockByIdInAndAddedByUserIdAndSourceOrderByIdAsc(
                ids, addedByUserId, PersonSource.ORGANIZER);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForShare(Collection<Long> ids) {
        if (!ids.isEmpty()) {
            personRepository.findWithShareLockByIdInOrderByIdAsc(ids);
        }
    }

    private static String accepted(String name) {
        if (!StringUtils.hasText(name)) {
            throw new InputNotAcceptedException();
        }
        String stripped = name.strip();
        if (stripped.length() > Person.MAX_NAME_LENGTH) {
            throw new SizeException();
        }
        return stripped;
    }
}
