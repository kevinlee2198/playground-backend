package com.wilton.playground.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.test.TestConstants;
import graphql.GraphQLContext;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SecurityUtilSignedInTest {

    private static final PlaygroundPrincipal PERSON = TestConstants.principal(7L);

    private static final PlaygroundPrincipal VISITOR = SecurityUtil.getAnonymousUser();

    @Nested
    class IsSignedIn {

        @Test
        void aPersonIs_anAnonymousOrMissingPrincipalIsNot() {
            assertThat(SecurityUtil.isSignedIn(PERSON)).isTrue();
            assertThat(SecurityUtil.isSignedIn(VISITOR)).isFalse();
            assertThat(SecurityUtil.isSignedIn((PlaygroundPrincipal) null)).isFalse();
        }

        @Test
        void aPersonsIdIs_theAnonymousOrAMissingIdIsNot() {
            assertThat(SecurityUtil.isSignedIn(PERSON.id())).isTrue();
            assertThat(SecurityUtil.isSignedIn(VISITOR.id())).isFalse();
            assertThat(SecurityUtil.isSignedIn((Long) null)).isFalse();
        }
    }

    @Nested
    class SignedInId {

        @Test
        void isThePersonsId_andNullWhenNobodyIsSignedIn() {
            assertThat(SecurityUtil.signedInId(PERSON)).isEqualTo(PERSON.id());
            assertThat(SecurityUtil.signedInId(VISITOR)).isNull();
            assertThat(SecurityUtil.signedInId(null)).isNull();
        }
    }

    @Nested
    class PrincipalIn {

        @Test
        void isWhatTheContextHolds_andNullWhenItHoldsNone() {
            GraphQLContext context = GraphQLContext.newContext()
                    .of(SecurityUtil.PRINCIPAL_CONTEXT_KEY, PERSON)
                    .build();

            assertThat(SecurityUtil.principalIn(context)).isSameAs(PERSON);
            assertThat(SecurityUtil.principalIn(GraphQLContext.getDefault())).isNull();
        }
    }
}
