package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

final class CommunityRules {

    static final Map<Action, CommunityRule> RULES = Map.of(
            Action.UPDATE,
            new CommunityRule(
                    Set.of(PlaygroundResourceAction.UPDATE, PlaygroundResourceAction.ARCHIVE),
                    community -> !community.archived()));

    private CommunityRules() {}

    record CommunityState(boolean archived) {}

    record CommunityRule(Set<PlaygroundResourceAction> policyActions, Predicate<CommunityState> possibleNow) {}
}
