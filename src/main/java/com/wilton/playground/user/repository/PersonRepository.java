package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PersonSource;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PersonRepository extends JpaRepository<Person, Long> {

    Optional<Person> findByUserIdAndSourceIsNull(Long userId);

    List<Person> findByIdInAndAddedByUserIdAndSource(Collection<Long> ids, Long addedByUserId, PersonSource source);
}
