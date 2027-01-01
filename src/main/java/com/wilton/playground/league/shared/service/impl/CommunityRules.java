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

    static final Map<MemberAction, MemberRule> MEMBER_RULES = Map.of(
            MemberAction.UPDATE,
            new MemberRule(
                    Set.of(PlaygroundResourceAction.UPDATE), member -> !member.hasAccount() && !member.inAnArchived()),
            MemberAction.REMOVE,
            new MemberRule(Set.of(PlaygroundResourceAction.REMOVE), member -> !member.theOnlyAdmin()),
            MemberAction.CHANGE_ROLE,
            new MemberRule(
                    Set.of(PlaygroundResourceAction.CHANGE_ROLE),
                    member -> member.kind() != CommunityKind.ORGANIZATION
                            && member.hasAccount()
                            && !member.theOnlyAdmin()),
            MemberAction.CLAIM,
            new MemberRule(
                    Set.of(PlaygroundResourceAction.CLAIM),
                    member -> !member.hasAccount() && member.canBeTheViewer() && !member.inAnArchived()),
            MemberAction.RELEASE,
            new MemberRule(Set.of(PlaygroundResourceAction.RELEASE), member -> !member.inAnArchived()));

    private CommunityRules() {}

    enum CommunityRule {
        UPDATE(
                Set.of(PlaygroundResourceAction.UPDATE, PlaygroundResourceAction.ARCHIVE),
                community -> !community.archived()),
        ADD_MEMBER(Set.of(PlaygroundResourceAction.ADD), community -> !community.archived()),
        INVITE(Set.of(PlaygroundResourceAction.SEND), community -> !community.archived()),
        ADD_GAME(Set.of(PlaygroundResourceAction.ADD_GAME), community -> !community.archived()),
        LEAVE(
                Set.of(PlaygroundResourceAction.LEAVE),
                community -> community.viewerIsIn() && !community.viewerIsTheOnlyAdmin());

        private final Set<PlaygroundResourceAction> policyActions;
        private final Predicate<CommunityState> possibleNow;

        CommunityRule(Set<PlaygroundResourceAction> policyActions, Predicate<CommunityState> possibleNow) {
            this.policyActions = policyActions;
            this.possibleNow = possibleNow;
        }

        Set<PlaygroundResourceAction> policyActions() {
            return policyActions;
        }

        Predicate<CommunityState> possibleNow() {
            return possibleNow;
        }
    }

    record MemberRule(Set<PlaygroundResourceAction> policyActions, Predicate<MemberState> possibleNow) {}

    record CommunityState(boolean archived, boolean viewerIsIn, boolean viewerIsTheOnlyAdmin) {}

    record MemberState(
            CommunityKind kind,
            boolean inAnArchived,
            boolean hasAccount,
            boolean theOnlyAdmin,
            boolean canBeTheViewer) {}

    static CommunityRule ruleFor(CommunityAction action) {
        return switch (action) {
            case LeagueAction.UPDATE, GroupAction.UPDATE, OrganizationAction.UPDATE -> CommunityRule.UPDATE;
            case LeagueAction.ADD_MEMBER, GroupAction.ADD_MEMBER -> CommunityRule.ADD_MEMBER;
            case LeagueAction.INVITE, GroupAction.INVITE, OrganizationAction.INVITE -> CommunityRule.INVITE;
            case GroupAction.ADD_GAME -> CommunityRule.ADD_GAME;
            case LeagueAction.LEAVE, GroupAction.LEAVE, OrganizationAction.LEAVE -> CommunityRule.LEAVE;
        };
    }
}
