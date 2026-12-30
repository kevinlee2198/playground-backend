package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.MemberQuestion;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityState;
import com.wilton.playground.league.shared.service.impl.CommunityRules.MemberState;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class CommunityRulesTest {

    private static final Long ID = 1L;

    @Nested
    @Tag("conventions")
    class Questions {

        @ParameterizedTest
        @EnumSource(Action.class)
        void exactlyWhatHasARule_canBeAskedOfACommunity(Action action) {
            for (CommunityKind kind : CommunityKind.values()) {
                if (CommunityRules.OF_A_COMMUNITY.containsKey(action)) {
                    assertThat(new CommunityQuestion(kind, ID, action).action()).isEqualTo(action);
                } else {
                    assertThatIllegalArgumentException().isThrownBy(() -> new CommunityQuestion(kind, ID, action));
                }
            }
        }

        @ParameterizedTest
        @EnumSource(Action.class)
        void exactlyWhatHasARule_canBeAskedOfAMember(Action action) {
            if (CommunityRules.OF_A_MEMBER.containsKey(action)) {
                assertThat(new MemberQuestion(ID, action).action()).isEqualTo(action);
            } else {
                assertThatIllegalArgumentException().isThrownBy(() -> new MemberQuestion(ID, action));
            }
        }

        @Test
        void theRules_areThese() {
            assertThat(CommunityRules.OF_A_COMMUNITY).containsOnlyKeys(Action.UPDATE, Action.LEAVE);
            assertThat(CommunityRules.OF_A_MEMBER).containsOnlyKeys(Action.REMOVE, Action.CHANGE_ROLE);
        }
    }

    @Nested
    class OfACommunity {

        @Test
        void updating_isAskedOfThePolicy_asEditingAndClosing() {
            assertThat(CommunityRules.OF_A_COMMUNITY.get(Action.UPDATE).policyActions())
                    .containsExactlyInAnyOrder(PlaygroundResourceAction.UPDATE, PlaygroundResourceAction.ARCHIVE);
        }

        @Test
        void updating_needsOneThatIsNotArchived() {
            assertThat(possible(Action.UPDATE, new CommunityState(false, true, true)))
                    .isTrue();
            assertThat(possible(Action.UPDATE, new CommunityState(false, false, false)))
                    .isTrue();
            assertThat(possible(Action.UPDATE, new CommunityState(true, true, true)))
                    .isFalse();
        }

        @Test
        void leaving_isAskedOfThePolicy_asLeaving() {
            assertThat(CommunityRules.OF_A_COMMUNITY.get(Action.LEAVE).policyActions())
                    .containsExactly(PlaygroundResourceAction.LEAVE);
        }

        @Test
        void leaving_isForWhoIsIn_andNotTheOnlyAdministrator_alsoWhenArchived() {
            assertThat(possible(Action.LEAVE, new CommunityState(false, true, false)))
                    .isTrue();
            assertThat(possible(Action.LEAVE, new CommunityState(true, true, false)))
                    .isTrue();
            assertThat(possible(Action.LEAVE, new CommunityState(false, false, false)))
                    .isFalse();
            assertThat(possible(Action.LEAVE, new CommunityState(false, true, true)))
                    .isFalse();
        }

        private static boolean possible(Action action, CommunityState state) {
            return CommunityRules.OF_A_COMMUNITY.get(action).possibleNow().test(state);
        }
    }

    @Nested
    class OfAMember {

        @Test
        void eachAction_isAskedOfThePolicy_asItself() {
            assertThat(CommunityRules.OF_A_MEMBER.get(Action.REMOVE).policyActions())
                    .containsExactly(PlaygroundResourceAction.REMOVE);
            assertThat(CommunityRules.OF_A_MEMBER.get(Action.CHANGE_ROLE).policyActions())
                    .containsExactly(PlaygroundResourceAction.CHANGE_ROLE);
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void removing_isForAnybodyButTheOnlyAdministrator(CommunityKind kind) {
            assertThat(possible(Action.REMOVE, new MemberState(kind, true, false)))
                    .isTrue();
            assertThat(possible(Action.REMOVE, new MemberState(kind, false, false)))
                    .isTrue();
            assertThat(possible(Action.REMOVE, new MemberState(kind, true, true)))
                    .isFalse();
        }

        @ParameterizedTest
        @EnumSource(
                value = CommunityKind.class,
                names = {"LEAGUE", "GROUP"})
        void changingARole_needsAnAccount_andAnotherAdministrator(CommunityKind kind) {
            assertThat(possible(Action.CHANGE_ROLE, new MemberState(kind, true, false)))
                    .isTrue();
            assertThat(possible(Action.CHANGE_ROLE, new MemberState(kind, false, false)))
                    .isFalse();
            assertThat(possible(Action.CHANGE_ROLE, new MemberState(kind, true, true)))
                    .isFalse();
        }

        @Test
        void inAnOrganization_thereIsNoOtherRole() {
            assertThat(possible(Action.CHANGE_ROLE, new MemberState(CommunityKind.ORGANIZATION, true, false)))
                    .isFalse();
        }

        private static boolean possible(Action action, MemberState state) {
            return CommunityRules.OF_A_MEMBER.get(action).possibleNow().test(state);
        }
    }
}
