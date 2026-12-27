package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatementCounter.preparedStatements;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class StatementCounterIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PlaygroundUserRepository users;

    @Test
    void countsTheCallersStatements_notThoseOfAnotherThreadMeanwhile() {
        try (ExecutorService otherThread = Executors.newSingleThreadExecutor()) {
            Statements statements = preparedStatements(() -> {
                users.count();
                CompletableFuture.runAsync(users::count, otherThread).join();
            });

            assertThat(statements.count()).as("%s", statements).isOne();
        }
    }

    @Test
    void countsASaveTheSame_whetherOrNotItFetchesTheNextBlockOfIds() {
        int moreThanABlockOfIds = 51;

        List<Statements> saves = IntStream.range(0, moreThanABlockOfIds)
                .mapToObj(number ->
                        preparedStatements(() -> users.save(TestConstants.playgroundUser(null, "sc-saved-" + number))))
                .toList();

        assertThat(saves).allSatisfy(save -> assertThat(save.count()).isOne());
    }

    @Test
    void countsAGraphQlRequestOnEveryServerThread_notStatementsRunAlongside() throws Exception {
        HttpGraphQlTester viewer = authenticatedTester("sc-viewer");
        provisionUser(viewer);
        Long targetId = getCurrentUserId(authenticatedTester("sc-target"));
        Runnable request = () -> viewer.document("query { user(input: { id: %d }) { id } }".formatted(targetId))
                .execute()
                .path("user.id")
                .hasValue();

        Statements quiet = preparedStatements(request);
        Statements busy;
        AtomicBoolean running = new AtomicBoolean(true);
        CountDownLatch backgroundStarted = new CountDownLatch(1);
        try (ExecutorService background = Executors.newSingleThreadExecutor()) {
            Future<?> backgroundStatements = background.submit(() -> {
                while (running.get()) {
                    users.count();
                    backgroundStarted.countDown();
                }
            });
            try {
                assertThat(backgroundStarted.await(5, TimeUnit.SECONDS)).isTrue();
                busy = preparedStatements(request);
            } finally {
                running.set(false);
            }
            backgroundStatements.get(5, TimeUnit.SECONDS);
        }

        assertThat(quiet.count())
                .as("the request's statements on the request and executor threads, %s", quiet)
                .isEqualTo(3);
        assertThat(busy.count())
                .as("with statements running on another thread, %s", busy)
                .isEqualTo(quiet.count());
    }
}
