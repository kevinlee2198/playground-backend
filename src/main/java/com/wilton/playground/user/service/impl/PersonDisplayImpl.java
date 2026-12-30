package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.ShownPerson;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import org.springframework.stereotype.Service;

@Service
class PersonDisplayImpl implements PersonDisplay {

    private static final ShownPerson NOTHING = new ShownPerson(null, null);

    @Override
    public ShownPerson inGame(PersonToShow athlete, BlockedUserContext viewersBlocks) {
        return show(athlete, viewersBlocks);
    }

    @Override
    public <T> List<T> inOrder(
            Collection<T> athletes, Function<T, PersonToShow> person, BlockedUserContext viewersBlocks) {
        List<T> shown = new ArrayList<>();
        List<T> notShown = new ArrayList<>();
        for (T athlete : athletes) {
            boolean nothingIsShown = show(person.apply(athlete), viewersBlocks).equals(NOTHING);
            (nothingIsShown ? notShown : shown).add(athlete);
        }
        shown.addAll(notShown);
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
