package com.wilton.playground.user.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Map;
import java.util.Set;

public interface UserActions {

    Map<UserQuestion, Boolean> can(Set<UserQuestion> questions, PlaygroundPrincipal principal);

    /**
     * Which of these people the user may start a chat with, put in a group, or write to in a direct chat; never the
     * user. Every check of this rule asks here. Two lists of people offer by the same rule without asking, and change
     * with it: the query mutualFollows ({@link FollowService#getMutualFollows}) and the people picker of the app's chat.
     */
    Set<Long> mayMessage(Long userId, Set<Long> otherUserIds);
}
