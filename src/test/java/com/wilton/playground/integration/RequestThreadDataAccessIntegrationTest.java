package com.wilton.playground.integration;

import static com.wilton.playground.integration.RequestThreadResumption.resumingOnTheRequestThread;
import static com.wilton.playground.integration.StatementCounter.preparedStatements;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statement;
import com.wilton.playground.integration.StatementCounter.Statements;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class RequestThreadDataAccessIntegrationTest extends AbstractIntegrationTest {

    @Test
    void aRequestResumedOnTheRequestThread_runsTheSameStatementsAsOnAnExecutorThread() {
        HttpGraphQlTester viewer = authenticatedTester("rtda-viewer");
        provisionUser(viewer);
        Long ownerId = getCurrentUserId(authenticatedTester("rtda-owner"));
        for (int i = 0; i < 3; i++) {
            followUser(authenticatedTester("rtda-follower-" + i), ownerId);
        }
        Runnable request = () -> viewer.document("""
                        query {
                          user(input: { id: %d }) {
                            followers(first: 20) { edges { node { follower { id } } } }
                          }
                        }
                        """.formatted(ownerId))
                .execute()
                .path("user.followers.edges[*].node.follower.id")
                .entityList(String.class)
                .hasSize(3);

        Statements onAnExecutorThread = preparedStatements(request);
        Statements onTheRequestThread = preparedStatements(() -> resumingOnTheRequestThread(request));

        String requestThread = onTheRequestThread.statements().getFirst().thread();
        assertThat(onTheRequestThread.statements())
                .extracting(Statement::thread)
                .filteredOn(requestThread::equals)
                .as("statements on the request thread after authentication, %s", onTheRequestThread)
                .hasSizeGreaterThan(1);
        assertThat(onTheRequestThread.count())
                .as(
                        "resumed on the request thread, %s%non an executor thread, %s",
                        onTheRequestThread, onAnExecutorThread)
                .isEqualTo(onAnExecutorThread.count());
    }
}
