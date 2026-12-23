package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class LivestreamEditRaceIntegrationTest extends AbstractIntegrationTest {

    private static final int ROUNDS = 3;

    @Autowired
    private GameMediaRepository gameMediaRepository;

    @Autowired
    private GameMediaService gameMediaService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Caller owner;
    private Long gameId;
    private Long mediaId;

    @BeforeEach
    void setUp() {
        HttpGraphQlTester tester = authenticatedTester("stream-edit-owner");
        owner = new Caller(tester, getCurrentUserId(tester), "stream-edit-owner");
        gameId = Long.valueOf(createPublicBasketballGameAndGetId(tester));
        mediaId = jdbc.queryForObject(
                "INSERT INTO game_media"
                        + " (game_id, user_id, media_type, media_source, url, title, last_heartbeat_at, created_by)"
                        + " VALUES (?, ?, 'LIVESTREAM', 'YOUTUBE', 'https://example.test/live', 'Before', now(), ?)"
                        + " RETURNING id",
                Long.class,
                gameId,
                owner.id(),
                owner.id());
    }

    @RepeatedTest(ROUNDS)
    void aTitleEditThatWaitsForTheStreamToEnd_leavesItEnded() throws Exception {
        String answer = behindTheMediaRow(this::endStream, this::editTitle);

        assertThat(answer).isEqualTo("VideoMedia");
        assertEndedWithTitle("After");
    }

    @RepeatedTest(ROUNDS)
    void aDeleteThatWaitsForAnotherDelete_answersNotFound_andPublishesNothing() throws Exception {
        long before = revision();

        String answer = behindTheMediaRow(
                () -> jdbc.update("DELETE FROM game_media WHERE id = ?", mediaId),
                () -> typename(owner, "deleteGameMedia(input: { id: %d })".formatted(mediaId)));

        assertThat(answer).isEqualTo("GameMediaNotFoundError");
        assertThat(revision()).isEqualTo(before);
    }

    @RepeatedTest(ROUNDS)
    void anEndThatWaitsForTheStreamToEnd_changesAndPublishesNothing() throws Exception {
        long before = revision();

        String answer = behindTheMediaRow(
                this::endStream, () -> typename(owner, "endLivestream(input: { id: %d })".formatted(mediaId)));

        assertThat(answer).isEqualTo("EndLivestreamResponse");
        assertEndedWithTitle("Before");
        assertThat(revision()).isEqualTo(before);
    }

    @RepeatedTest(ROUNDS)
    void endingAStreamersStreamBehindATitleEdit_keepsTheNewTitle() throws Exception {
        behindTheMediaRow(() -> jdbc.update("UPDATE game_media SET title = 'After' WHERE id = ?", mediaId), () -> {
            gameMediaService.endLivestreamByUserAndGame(owner.id(), gameId);
            return "";
        });

        assertEndedWithTitle("After");
    }

    private String behindTheMediaRow(Runnable holderStep, Callable<String> waiter) throws Exception {
        return waiterBehind(transactionManager, jdbc, "game media", holderStep, "game_media", waiter);
    }

    private void endStream() {
        assertThat(gameMediaRepository.endLivestreamsByGameId(gameId)).isOne();
    }

    private String editTitle() {
        return owner.tester()
                .document("""
                        mutation { updateLivestream(input: { id: %d, title: "After" }) {
                          ... on UpdateLivestreamResponse { gameMedia { __typename } }
                        } }
                        """.formatted(mediaId))
                .execute()
                .path("updateLivestream.gameMedia.__typename")
                .entity(String.class)
                .get();
    }

    private void assertEndedWithTitle(String title) {
        Map<String, Object> stored = jdbc.queryForMap(
                "SELECT media_type, title, last_heartbeat_at IS NULL AS stopped FROM game_media WHERE id = ?", mediaId);
        assertThat(stored).isEqualTo(Map.of("media_type", "VIDEO", "title", title, "stopped", true));
    }

    private long revision() {
        return gameRevision(owner.tester(), gameId.toString());
    }
}
