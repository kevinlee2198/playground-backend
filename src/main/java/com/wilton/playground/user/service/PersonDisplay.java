package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Decides how a person is shown to a viewer. Everything that gives a player of a game asks here. */
public interface PersonDisplay {

    /**
     * How these players of one game are shown to the viewer whose blocks these are, in the order to list them: as given,
     * and those of whom nothing is shown last.
     */
    <T> Map<T, ShownPerson> inGame(
            Collection<T> players, Function<T, PersonToShow> person, BlockedUserContext viewersBlocks);

    /** The id that stands for an account in this game when the viewer is not shown the account. */
    String hiddenUserId(Long accountId, Long gameId, PlaygroundPrincipal viewer);

    /** The one of these accounts that {@link #hiddenUserId} gave this id in this game, for this viewer. */
    Optional<Long> accountFor(
            String hiddenUserId, Long gameId, Collection<Long> candidates, PlaygroundPrincipal viewer);

    static boolean hides(Long userId, BlockedUserContext context) {
        return BlockedUserContext.orEmpty(context).isBlocked(userId);
    }

    static Set<Long> shown(Collection<Long> userIds, BlockedUserContext context) {
        return userIds.stream()
                .filter(userId -> !hides(userId, context))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
