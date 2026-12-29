package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PersonSource;
import com.wilton.playground.user.repository.PersonRepository;
import com.wilton.playground.user.service.PersonService;
import java.util.Collection;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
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
    @Transactional
    public Person addGuest(String name, Long addedByUserId) {
        if (!StringUtils.hasText(name)) {
            throw new InputNotAcceptedException();
        }
        String stripped = name.strip();
        if (stripped.length() > Person.MAX_NAME_LENGTH) {
            throw new SizeException();
        }
        return personRepository.save(Person.guest(stripped, addedByUserId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Person> getOwnGuests(Collection<Long> ids, Long addedByUserId) {
        return personRepository.findByIdInAndAddedByUserIdAndSource(ids, addedByUserId, PersonSource.ORGANIZER);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Person> getPersons(Collection<Long> ids) {
        return personRepository.findAllById(ids);
    }
}
