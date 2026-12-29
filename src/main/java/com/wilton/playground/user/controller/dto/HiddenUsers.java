package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class HiddenUsers {

    private final PersonDisplay personDisplay;

    @Autowired
    public HiddenUsers(PersonDisplay personDisplay) {
        this.personDisplay = personDisplay;
    }

    public Object onGame(UserGraphQLDto user, Long gameId, PlaygroundPrincipal viewer, BlockedUserContext context) {
        return playersOnGame(List.of(user), gameId, viewer, context).getFirst();
    }

    public List<Object> playersOnGame(
            List<UserGraphQLDto> users, Long gameId, PlaygroundPrincipal viewer, BlockedUserContext context) {
        List<Object> players = new ArrayList<>(users.size());
        personDisplay
                .inGame(users, user -> new PersonToShow(null, user.getId(), user.getDisplayName()), context)
                .forEach((user, shown) -> players.add(
                        shown.accountId() == null
                                ? new HiddenUserGraphQLDto(personDisplay.hiddenUserId(user.getId(), gameId, viewer))
                                : user));
        return players;
    }
}
