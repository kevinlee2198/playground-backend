package com.wilton.playground.user.service;

import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.List;

public interface PersonService {

    /**
     * Each account's own person, which was made with the account: one for each id, in the order of the ids. An id given
     * twice gets its person twice, so that the caller can still see the repeat.
     *
     * @throws IllegalStateException if one of them has none
     */
    List<Person> getOwnPersons(Collection<Long> userIds);

    Person addGuest(String name, Long addedByUserId);

    /** Somebody without an account who is a member of a league or group: never among the guests of who typed them in. */
    Person addMember(String name, Long addedByUserId);

    void rename(Person person, String name);

    /** Everything under this typed name belongs to the account from now on. The name itself stays as it was typed. */
    void giveTypedName(Person typedName, Long userId);

    void takeTypedNameBack(Person typedName);

    /**
     * The guests among these ids that this account typed in for a game. Until the caller's transaction ends, none of
     * them is given to an account, so that {@link Person#getUserId} stays true.
     */
    List<Person> lockOwnGuests(Collection<Long> ids, Long addedByUserId);

    /** Until the caller's transaction ends, none of these changes or goes to an account. */
    void lockForShare(Collection<Long> ids);
}
