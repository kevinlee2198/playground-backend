package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Decides how a person is shown to a viewer. Everything that gives an athlete of a game or a member asks here. */
public interface PersonDisplay {

    /** How an athlete of a game is shown to the viewer whose blocks these are. */
    ShownPerson inGame(PersonToShow athlete, BlockedUserContext viewersBlocks);

    /**
     * The athletes of a side in the order to list them for the viewer whose blocks these are: as given, and those of
     * whom nothing is shown last.
     */
    <T> List<T> inOrder(Collection<T> athletes, Function<T, PersonToShow> person, BlockedUserContext viewersBlocks);

    /**
     * How a member of a league, group or organization is shown to somebody who may read its list of members and whose
     * blocks these are.
     */
    ShownPerson toFellowMember(PersonToShow person, BlockedUserContext viewersBlocks);

    /**
     * How a member is shown to somebody who may not read the list of members, such as on a team. A public league shows
     * a name that was typed in to everybody; anywhere else it is for the members only.
     */
    ShownPerson toOutsider(PersonToShow person, boolean inPublicLeague, BlockedUserContext viewersBlocks);

    static boolean hides(Long userId, BlockedUserContext context) {
        return BlockedUserContext.orEmpty(context).isBlocked(userId);
    }

    static Set<Long> shown(Collection<Long> userIds, BlockedUserContext context) {
        return userIds.stream()
                .filter(userId -> !hides(userId, context))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
