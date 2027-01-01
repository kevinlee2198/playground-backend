package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.service.CommunityAction;
import com.wilton.playground.league.shared.service.GroupAction;
import com.wilton.playground.league.shared.service.LeagueAction;
import com.wilton.playground.league.shared.service.MemberAction;
import com.wilton.playground.league.shared.service.OrganizationAction;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityRule;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityState;
import com.wilton.playground.league.shared.service.impl.CommunityRules.MemberState;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class CommunityRulesTest {

    @Nested
    @Tag("conventions")
    class Questions {

        @ParameterizedTest
        @EnumSource
        void everyActionOnAMember_hasARule(MemberAction action) {
            assertThat(CommunityRules.MEMBER_RULES).containsKey(action);
        }
    }

    @Nested
    class OfACommunity {

        @Test
        void theSameWord_hasTheSameRule_whateverItIsAskedAbout() {
            assertThat(rulesFor(LeagueAction.UPDATE, GroupAction.UPDATE, OrganizationAction.UPDATE))
                    .containsOnly(CommunityRule.UPDATE);
            assertThat(rulesFor(LeagueAction.ADD_MEMBER, GroupAction.ADD_MEMBER))
                    .containsOnly(CommunityRule.ADD_MEMBER);
            assertThat(rulesFor(LeagueAction.LEAVE, GroupAction.LEAVE, OrganizationAction.LEAVE))
                    .containsOnly(CommunityRule.LEAVE);
        }

        @Test
        void updating_isAskedOfThePolicy_asEditingAndClosing() {
            assertThat(CommunityRule.UPDATE.policyActions())
                    .containsExactlyInAnyOrder(PlaygroundResourceAction.UPDATE, PlaygroundResourceAction.ARCHIVE);
        }

        @Test
        void updating_needsOneThatIsNotArchived() {
            assertThat(possible(CommunityRule.UPDATE, new CommunityState(false, true, true)))
                    .isTrue();
            assertThat(possible(CommunityRule.UPDATE, new CommunityState(false, false, false)))
                    .isTrue();
            assertThat(possible(CommunityRule.UPDATE, new CommunityState(true, true, true)))
                    .isFalse();
        }

        @Test
        void addingAMember_isForOneThatIsNotArchived() {
            assertThat(CommunityRule.ADD_MEMBER.policyActions()).containsExactly(PlaygroundResourceAction.ADD);
            assertThat(possible(CommunityRule.ADD_MEMBER, new CommunityState(false, false, false)))
                    .isTrue();
            assertThat(possible(CommunityRule.ADD_MEMBER, new CommunityState(true, true, false)))
                    .isFalse();
        }

        @Test
        void addingAGame_isForAGroupThatIsNotArchived() {
            CommunityRule rule = CommunityRules.ruleFor(GroupAction.ADD_GAME);

            assertThat(rule.policyActions()).containsExactly(PlaygroundResourceAction.ADD_GAME);
            assertThat(possible(rule, new CommunityState(false, false, false))).isTrue();
            assertThat(possible(rule, new CommunityState(true, true, false))).isFalse();
        }

        @Test
        void leaving_isAskedOfThePolicy_asLeaving() {
            assertThat(CommunityRule.LEAVE.policyActions()).containsExactly(PlaygroundResourceAction.LEAVE);
        }

        @Test
        void leaving_isForWhoIsIn_andNotTheOnlyAdministrator_alsoWhenArchived() {
            assertThat(possible(CommunityRule.LEAVE, new CommunityState(false, true, false)))
                    .isTrue();
            assertThat(possible(CommunityRule.LEAVE, new CommunityState(true, true, false)))
                    .isTrue();
            assertThat(possible(CommunityRule.LEAVE, new CommunityState(false, false, false)))
                    .isFalse();
            assertThat(possible(CommunityRule.LEAVE, new CommunityState(false, true, true)))
                    .isFalse();
        }

        private static Stream<CommunityRule> rulesFor(CommunityAction... actions) {
            return Stream.of(actions).map(CommunityRules::ruleFor);
        }

        private static boolean possible(CommunityRule rule, CommunityState state) {
            return rule.possibleNow().test(state);
        }
    }

    @Nested
    class OfAMember {

        @Test
        void eachAction_isAskedOfThePolicy_asItself() {
            assertThat(CommunityRules.MEMBER_RULES.get(MemberAction.UPDATE).policyActions())
                    .containsExactly(PlaygroundResourceAction.UPDATE);
            assertThat(CommunityRules.MEMBER_RULES.get(MemberAction.REMOVE).policyActions())
                    .containsExactly(PlaygroundResourceAction.REMOVE);
            assertThat(CommunityRules.MEMBER_RULES.get(MemberAction.CHANGE_ROLE).policyActions())
                    .containsExactly(PlaygroundResourceAction.CHANGE_ROLE);
            assertThat(CommunityRules.MEMBER_RULES.get(MemberAction.CLAIM).policyActions())
                    .containsExactly(PlaygroundResourceAction.CLAIM);
            assertThat(CommunityRules.MEMBER_RULES.get(MemberAction.RELEASE).policyActions())
                    .containsExactly(PlaygroundResourceAction.RELEASE);
        }

        @Test
        void aNewName_isForATypedNameThatIsNotInAnArchivedOne() {
            assertThat(possible(MemberAction.UPDATE, member(CommunityKind.LEAGUE, false, false, false)))
                    .isTrue();
            assertThat(possible(MemberAction.UPDATE, member(CommunityKind.LEAGUE, true, false, false)))
                    .isFalse();
            assertThat(possible(MemberAction.UPDATE, member(CommunityKind.LEAGUE, false, true, false)))
                    .isFalse();
        }

        @Test
        void takingAName_isForATypedNameThatCanBeTheViewer_andNotInAnArchivedOne() {
            assertThat(possible(MemberAction.CLAIM, new MemberState(CommunityKind.GROUP, false, false, false, true)))
                    .isTrue();
            assertThat(possible(MemberAction.CLAIM, new MemberState(CommunityKind.GROUP, false, false, false, false)))
                    .isFalse();
            assertThat(possible(MemberAction.CLAIM, new MemberState(CommunityKind.GROUP, false, true, false, true)))
                    .isFalse();
            assertThat(possible(MemberAction.CLAIM, new MemberState(CommunityKind.GROUP, true, false, false, true)))
                    .isFalse();
        }

        @Test
        void givingANameBack_isNotInAnArchivedOne() {
            assertThat(possible(MemberAction.RELEASE, member(CommunityKind.LEAGUE, false, true, false)))
                    .isTrue();
            assertThat(possible(MemberAction.RELEASE, member(CommunityKind.LEAGUE, true, true, false)))
                    .isFalse();
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void removing_isForAnybodyButTheOnlyAdministrator_alsoWhenArchived(CommunityKind kind) {
            assertThat(possible(MemberAction.REMOVE, member(kind, false, true, false)))
                    .isTrue();
            assertThat(possible(MemberAction.REMOVE, member(kind, true, false, false)))
                    .isTrue();
            assertThat(possible(MemberAction.REMOVE, member(kind, false, true, true)))
                    .isFalse();
        }

        @ParameterizedTest
        @EnumSource(
                value = CommunityKind.class,
                names = {"LEAGUE", "GROUP"})
        void changingARole_needsAnAccount_andAnotherAdministrator(CommunityKind kind) {
            assertThat(possible(MemberAction.CHANGE_ROLE, member(kind, false, true, false)))
                    .isTrue();
            assertThat(possible(MemberAction.CHANGE_ROLE, member(kind, false, false, false)))
                    .isFalse();
            assertThat(possible(MemberAction.CHANGE_ROLE, member(kind, false, true, true)))
                    .isFalse();
        }

        @Test
        void inAnOrganization_thereIsNoOtherRole() {
            assertThat(possible(MemberAction.CHANGE_ROLE, member(CommunityKind.ORGANIZATION, false, true, false)))
                    .isFalse();
        }

        private static MemberState member(
                CommunityKind kind, boolean inAnArchived, boolean hasAccount, boolean theOnlyAdmin) {
            return new MemberState(kind, inAnArchived, hasAccount, theOnlyAdmin, false);
        }

        private static boolean possible(MemberAction action, MemberState state) {
            return CommunityRules.MEMBER_RULES.get(action).possibleNow().test(state);
        }
    }
}
