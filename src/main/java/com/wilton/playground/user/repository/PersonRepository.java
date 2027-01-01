package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PersonSource;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface PersonRepository extends JpaRepository<Person, Long> {

    List<Person> findByUserIdInAndSourceIsNull(Collection<Long> userIds);

    @Lock(LockModeType.PESSIMISTIC_READ)
    List<Person> findWithShareLockByIdInOrderByIdAsc(Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_READ)
    List<Person> findWithShareLockByIdInAndAddedByUserIdAndSourceOrderByIdAsc(
            Collection<Long> ids, Long addedByUserId, PersonSource source);
}
