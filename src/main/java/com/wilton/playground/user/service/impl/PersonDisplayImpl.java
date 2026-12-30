package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.ShownPerson;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import org.springframework.stereotype.Service;

@Service
class PersonDisplayImpl implements PersonDisplay {

    private static final ShownPerson NOTHING = new ShownPerson(null, null);

    @Override
    public <T> Map<T, ShownPerson> inGame(
            Collection<T> athletes, Function<T, PersonToShow> person, BlockedUserContext viewersBlocks) {
        Map<T, ShownPerson> shown = new LinkedHashMap<>();
        Map<T, ShownPerson> notShown = new LinkedHashMap<>();
        for (T athlete : athletes) {
            ShownPerson answer = show(person.apply(athlete), viewersBlocks);
            (answer.equals(NOTHING) ? notShown : shown).put(athlete, answer);
        }
        shown.putAll(notShown);
        return shown;
    }

    @Override
    public ShownPerson toFellowMember(PersonToShow person, BlockedUserContext viewersBlocks) {
        return show(person, viewersBlocks);
    }

    @Override
    public ShownPerson toOutsider(PersonToShow person, boolean inPublicLeague, BlockedUserContext viewersBlocks) {
        return person.accountId() == null && !inPublicLeague ? NOTHING : show(person, viewersBlocks);
    }

    private static ShownPerson show(PersonToShow person, BlockedUserContext viewersBlocks) {
        if (person.accountId() == null) {
            return new ShownPerson(person.typedName(), null);
        }
        return PersonDisplay.hides(person.accountId(), viewersBlocks)
                ? NOTHING
                : new ShownPerson(person.accountName(), person.accountId());
    }
}
