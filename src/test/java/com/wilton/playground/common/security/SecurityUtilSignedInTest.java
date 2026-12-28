package com.wilton.playground.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.test.TestConstants;
import graphql.GraphQLContext;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SecurityUtilSignedInTest {

    private static final PlaygroundPrincipal PERSON = TestConstants.principal(7L);

    @Nested
    class PermissionPrincipalOf {

        @Test
        void aVisitorHasTheRoleOfAVisitor_andNobodysId() {
            PermissionPrincipal visitor = SecurityUtil.convertPlaygroundUserToPermissionPrincipal(null);

            assertThat(visitor.getRoles()).containsExactly("anonymous");
            assertThat(visitor.getId()).isEqualTo("-1");
        }
    }

    @Nested
    class SignedInId {

        @Test
        void isThePersonsId_andNullWhenNobodyIsSignedIn() {
            assertThat(SecurityUtil.signedInId(PERSON)).isEqualTo(PERSON.id());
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
