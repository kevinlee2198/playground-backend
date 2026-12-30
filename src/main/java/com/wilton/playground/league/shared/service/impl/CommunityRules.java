package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.service.CommunityAction;
import com.wilton.playground.league.shared.service.GroupAction;
import com.wilton.playground.league.shared.service.LeagueAction;
import com.wilton.playground.league.shared.service.MemberAction;
import com.wilton.playground.league.shared.service.OrganizationAction;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

final class CommunityRules {

    static final Rule<CommunityState> UPDATE = new Rule<>(
            Set.of(PlaygroundResourceAction.UPDATE, PlaygroundResourceAction.ARCHIVE),
            community -> !community.archived());
    static final Rule<CommunityState> ADD_MEMBER =
            new Rule<>(Set.of(PlaygroundResourceAction.ADD), community -> !community.archived());
    static final Rule<CommunityState> LEAVE = new Rule<>(
            Set.of(PlaygroundResourceAction.LEAVE),
            community -> community.viewerIsIn() && !community.viewerIsTheOnlyAdmin());

    static final Map<MemberAction, Rule<MemberState>> OF_A_MEMBER = Map.of(
            MemberAction.UPDATE,
            new Rule<>(
                    Set.of(PlaygroundResourceAction.UPDATE), member -> !member.hasAccount() && !member.inAnArchived()),
            MemberAction.REMOVE,
            new Rule<>(Set.of(PlaygroundResourceAction.REMOVE), member -> !member.theOnlyAdmin()),
            MemberAction.CHANGE_ROLE,
            new Rule<>(
                    Set.of(PlaygroundResourceAction.CHANGE_ROLE),
                    member -> member.kind() != CommunityKind.ORGANIZATION
                            && member.hasAccount()
                            && !member.theOnlyAdmin()));

    private CommunityRules() {}

    record CommunityState(boolean archived, boolean viewerIsIn, boolean viewerIsTheOnlyAdmin) {}

    record MemberState(CommunityKind kind, boolean inAnArchived, boolean hasAccount, boolean theOnlyAdmin) {}

    record Rule<S>(Set<PlaygroundResourceAction> policyActions, Predicate<S> possibleNow) {}

    static Rule<CommunityState> ruleFor(CommunityAction action) {
        return switch (action) {
            case LeagueAction.UPDATE, GroupAction.UPDATE, OrganizationAction.UPDATE -> UPDATE;
            case LeagueAction.ADD_MEMBER, GroupAction.ADD_MEMBER -> ADD_MEMBER;
            case LeagueAction.LEAVE, GroupAction.LEAVE, OrganizationAction.LEAVE -> LEAVE;
        };
    }
}
