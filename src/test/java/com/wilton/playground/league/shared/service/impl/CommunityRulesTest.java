package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityState;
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
        void exactlyWhatHasARule_canBeAsked(Action action) {
            assertThat(CommunityRules.RULES.containsKey(action)).isEqualTo(action == Action.UPDATE);

            for (CommunityKind kind : CommunityKind.values()) {
                if (action == Action.UPDATE) {
                    assertThat(new CommunityQuestion(kind, ID, action).action()).isEqualTo(action);
                } else {
                    assertThatIllegalArgumentException().isThrownBy(() -> new CommunityQuestion(kind, ID, action));
                }
            }
        }
    }

    @Test
    void updating_isAskedOfThePolicy_asEditingAndClosing() {
        assertThat(CommunityRules.RULES.get(Action.UPDATE).policyActions())
                .containsExactlyInAnyOrder(PlaygroundResourceAction.UPDATE, PlaygroundResourceAction.ARCHIVE);
    }

    @Test
    void updating_needsOneThatIsNotArchived() {
        assertThat(possibleWhenArchived(false)).isTrue();
        assertThat(possibleWhenArchived(true)).isFalse();
    }

    private static boolean possibleWhenArchived(boolean archived) {
        return CommunityRules.RULES.get(Action.UPDATE).possibleNow().test(new CommunityState(archived));
    }
}
