package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.league.shared.domain.CommunityKind;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

final class CommunityRules {

    static final Map<Action, Rule<CommunityState>> OF_A_COMMUNITY = Map.of(
            Action.UPDATE,
            new Rule<>(
                    Set.of(PlaygroundResourceAction.UPDATE, PlaygroundResourceAction.ARCHIVE),
                    community -> !community.archived()),
            Action.LEAVE,
            new Rule<>(
                    Set.of(PlaygroundResourceAction.LEAVE),
                    community -> community.viewerIsIn() && !community.viewerIsTheOnlyAdmin()),
            Action.ADD_MEMBER,
            new Rule<>(
                    Set.of(PlaygroundResourceAction.ADD),
                    community -> community.kind() != CommunityKind.ORGANIZATION && !community.archived()));

    static final Map<Action, Rule<MemberState>> OF_A_MEMBER = Map.of(
            Action.UPDATE,
            new Rule<>(
                    Set.of(PlaygroundResourceAction.UPDATE), member -> !member.hasAccount() && !member.inAnArchived()),
            Action.REMOVE,
            new Rule<>(Set.of(PlaygroundResourceAction.REMOVE), member -> !member.theOnlyAdmin()),
            Action.CHANGE_ROLE,
            new Rule<>(
                    Set.of(PlaygroundResourceAction.CHANGE_ROLE),
                    member -> member.kind() != CommunityKind.ORGANIZATION
                            && member.hasAccount()
                            && !member.theOnlyAdmin()));

    private CommunityRules() {}

    record CommunityState(CommunityKind kind, boolean archived, boolean viewerIsIn, boolean viewerIsTheOnlyAdmin) {}

    record MemberState(CommunityKind kind, boolean inAnArchived, boolean hasAccount, boolean theOnlyAdmin) {}

    record Rule<S>(Set<PlaygroundResourceAction> policyActions, Predicate<S> possibleNow) {}
}
