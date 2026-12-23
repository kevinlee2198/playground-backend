package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.wilton.playground.core.job.OrphanLivestreamCleanupJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class OrphanLivestreamCleanupJobIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private AutowireCapableBeanFactory beanFactory;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpGraphQlTester owner;

    @BeforeEach
    void setUp() {
        owner = authenticatedTester("livestream-cleanup-owner");
        provisionUser(owner);
    }

    @Test
    void aStaleStream_isEndedOnce_andRaisesItsGamesRevisionByOne() throws Exception {
        String gameId = createPublicBasketballGameAndGetId(owner);
        startGame(gameId);
        Long mediaId = startLivestream(gameId);
        jdbc.update("UPDATE game_media SET last_heartbeat_at = now() - interval '4 minutes' WHERE id = ?", mediaId);
        long before = revisionOf(gameId);

        runJob();

        assertThat(mediaTypeOf(mediaId)).isEqualTo("VIDEO");
        assertThat(revisionOf(gameId)).isEqualTo(before + 1);

        runJob();

        assertThat(revisionOf(gameId)).isEqualTo(before + 1);
    }

    private void runJob() throws JobExecutionException {
        beanFactory.createBean(OrphanLivestreamCleanupJob.class).execute(mock(JobExecutionContext.class));
    }

    private void startGame(String gameId) {
        owner.document("mutation { startGame(input: { id: %s }) { __typename } }".formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");
    }

    private Long startLivestream(String gameId) {
        return owner.document("""
                        mutation {
                          startLivestream(input: {
                            gameId: %s,
                            source: YOUTUBE,
                            title: "First half",
                            url: "https://www.youtube.com/live/stale",
                            embedUrl: "https://www.youtube.com/embed/stale"
                          }) { ... on StartLivestreamResponse { gameMedia { id } } }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startLivestream.gameMedia.id")
                .entity(Long.class)
                .get();
    }

    private String mediaTypeOf(Long mediaId) {
        return jdbc.queryForObject("SELECT media_type FROM game_media WHERE id = ?", String.class, mediaId);
    }

    private long revisionOf(String gameId) {
        return owner.document("query { game(id: %s) { revision } }".formatted(gameId))
                .execute()
                .path("game.revision")
                .entity(Long.class)
                .get();
    }
}
