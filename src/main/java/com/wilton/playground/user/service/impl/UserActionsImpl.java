package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.UserActions;
import com.wilton.playground.user.service.UserQuestion;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class UserActionsImpl implements UserActions {

    private final FollowService followService;

    @Autowired
    UserActionsImpl(FollowService followService) {
        this.followService = followService;
    }

    @Override
    public Map<UserQuestion, Boolean> can(Set<UserQuestion> questions, PlaygroundPrincipal principal) {
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return questions.stream().collect(Collectors.toMap(Function.identity(), _ -> false));
        }
        Long viewerId = principal.id();
        Set<Long> mayMessage = mayMessage(
                viewerId,
                questions.stream()
                        .filter(question -> question.action() == Action.SEND_MESSAGE)
                        .map(UserQuestion::userId)
                        .collect(Collectors.toSet()));
        return questions.stream()
                .collect(Collectors.toMap(
                        Function.identity(),
                        question -> question.action() == Action.UPDATE
                                ? viewerId.equals(question.userId())
                                : mayMessage.contains(question.userId())));
    }

    @Override
    public Set<Long> mayMessage(Long userId, Set<Long> otherUserIds) {
        Set<Long> others = new HashSet<>(otherUserIds);
        others.remove(userId);
        return others.isEmpty() ? others : followService.filterMutualFollows(userId, others);
    }
}
