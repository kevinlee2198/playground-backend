package com.wilton.playground.integration;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class TokenRolesIntegrationTest extends AbstractIntegrationTest {

    @ParameterizedTest
    @ValueSource(strings = {CLIENT_ID, "another-client"})
    void deletingAGame_isDecidedByWhoOwnsIt_whateverOtherRolesTheTokenNames(String clientId) {
        HttpGraphQlTester owner = authenticatedTester("token-roles-owner");
        HttpGraphQlTester stranger =
                authenticatedTesterWithRoles("token-roles-stranger", Map.of(clientId, List.of("system")));
        String gameId = createPublicBasketballGameAndGetId(owner);

        assertRefusedError(deleteGame(stranger, gameId));

        deleteGame(owner, gameId)
                .path("deleteGame.__typename")
                .entity(String.class)
                .isEqualTo("DeleteGameResponse");
    }

    private GraphQlTester.Response deleteGame(HttpGraphQlTester tester, String gameId) {
        return tester.document("mutation { deleteGame(input: { id: %s }) { __typename } }".formatted(gameId))
                .execute();
    }
}
