package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.GraphQlResponse;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LivestreamAuthorizationOrderIntegrationTest extends AbstractIntegrationTest {

    private static final String SECRET_TITLE = "Closed Door Scrimmage Footage";
    private static final String SECRET_DESCRIPTION = "Coaching notes for the starting lineup";
    private static final String SECRET_SLUG = "closeddoorvod";
    private static final String LIVE_SLUG = "stillgoinglive";

    private static final Map<String, String> MISSING_GAME = Map.of(
            "__typename", "GameNotFoundError", "message", "game not found with id : '{gameId}'", "gameId", "{gameId}");

    private HttpGraphQlTester owner;
    private HttpGraphQlTester stranger;

    @BeforeEach
    void provisionAccounts() {
        owner = provisionedTester("lao-owner");
        stranger = provisionedTester("lao-stranger");
    }

    @Nested
    class EndLivestream {

        @Test
        void stranger_endLivestream_onAVideoOfAPrivateGame_getsTheSameAnswerAsOnALiveStream() {
            String gameId = createTennisGame("PRIVATE");
            startGame(gameId);
            String videoId = endedStream(owner, gameId);
            String liveId = startedStream(owner, gameId, LIVE_SLUG, "Live Now", "Second half");

            GraphQlResponse onVideo = endLivestream(stranger, videoId);
            GraphQlResponse onLive = endLivestream(stranger, liveId);

            assertForbidden(onLive);
            assertThat(onVideo.toMap()).isEqualTo(onLive.toMap());
            assertCarriesNoSecret(onVideo);
            assertCarriesNoSecret(onLive);
            assertThat(mediaTypes(gameId)).isEqualTo(Map.of(videoId, "VideoMedia", liveId, "LivestreamMedia"));
        }

        @Test
        void participantNotAllowedToEnd_onAVideo_getsTheSameRefusalAsOnALiveStream() {
            HttpGraphQlTester participant = provisionedTester("lao-participant");
            String gameId = createTennisGame("PRIVATE");
            addIndividualParticipant(gameId, getCurrentUserId(participant));
            startGame(gameId);
            String videoId = endedStream(owner, gameId);
            String liveId = startedStream(owner, gameId, LIVE_SLUG, "Live Now", "Second half");

            GraphQlResponse onVideo = endLivestream(participant, videoId);
            GraphQlResponse onLive = endLivestream(participant, liveId);

            assertForbidden(onLive);
            assertThat(onVideo.toMap()).isEqualTo(onLive.toMap());
            assertCarriesNoSecret(onVideo);
            assertThat(mediaTypes(gameId)).isEqualTo(Map.of(videoId, "VideoMedia", liveId, "LivestreamMedia"));
        }

        @Test
        void creatorOwnerAndEditor_endLivestream_onAVideo_stillReturnsIt_unchanged() {
            HttpGraphQlTester creator = provisionedTester("lao-creator");
            HttpGraphQlTester editor = provisionedTester("lao-editor");
            String gameId = createTennisGame("PRIVATE");
            addIndividualParticipant(gameId, getCurrentUserId(creator));
            addEditor(gameId, getCurrentUserId(editor));
            startGame(gameId);
            String mediaId = startedStream(creator, gameId, SECRET_SLUG, SECRET_TITLE, SECRET_DESCRIPTION);

            Map<String, Object> ended = endedMedia(endLivestream(creator, mediaId));
            assertThat(ended)
                    .containsEntry("id", mediaId)
                    .containsEntry("__typename", "VideoMedia")
                    .containsEntry("title", SECRET_TITLE)
                    .containsEntry("description", SECRET_DESCRIPTION);

            Map<String, Object> stored = endedMedia(endLivestream(creator, mediaId));
            assertThat(withoutUpdatedAt(stored)).isEqualTo(withoutUpdatedAt(ended));

            for (HttpGraphQlTester caller : List.of(owner, editor, creator)) {
                assertThat(endedMedia(endLivestream(caller, mediaId))).isEqualTo(stored);
            }
        }

        @Test
        void endLivestream_missingId_answersAsToday() {
            String gameId = createTennisGame("PRIVATE");
            startGame(gameId);
            String missingId = String.valueOf(Long.parseLong(endedStream(owner, gameId)) + 1_000_000);

            GraphQlResponse response = endLivestream(stranger, missingId);

            assertThat(response.toMap()).containsOnlyKeys("data");
            assertThat(response.field("endLivestream").<Map<String, Object>>getValue())
                    .isEqualTo(Map.of(
                            "__typename",
                            "GameMediaNotFoundError",
                            "message",
                            "game_media not found with id : '" + missingId + "'"));
        }
    }

    @Nested
    class StartLivestream {

        @Test
        void stranger_startLivestream_onAPrivateGame_getsTheMissingGameAnswer_whateverItsStatus() {
            String scheduledId = createTennisGame("PRIVATE");
            String inProgressId = createTennisGame("PRIVATE");
            startGame(inProgressId);
            String completeId = createTennisGame("PRIVATE");
            startGame(completeId);
            endGame(completeId);
            String missingId = String.valueOf(Long.parseLong(completeId) + 1_000_000);

            assertThat(missingGameAnswer(missingId)).isEqualTo(MISSING_GAME);
            for (String gameId : List.of(scheduledId, inProgressId, completeId)) {
                assertThat(missingGameAnswer(gameId)).as("game " + gameId).isEqualTo(MISSING_GAME);
            }
            assertThat(mediaTypes(inProgressId)).isEmpty();
        }

        @Test
        void stranger_startLivestream_onAPublicGameNotInProgress_stillGetsGameNotInProgress() {
            String gameId = createTennisGame("PUBLIC");

            assertThat(startAnswer(stranger, gameId))
                    .containsEntry("__typename", "GameNotInProgressError")
                    .containsEntry(
                            "message",
                            "Livestreams can only be started for games that are in progress. Current status: SCHEDULED");
        }

        @Test
        void stranger_startLivestream_onAPublicGameInProgress_isForbidden() {
            String gameId = createTennisGame("PUBLIC");
            startGame(gameId);

            GraphQlResponse response = startLivestream(stranger, gameId, LIVE_SLUG, "Live Now", "Second half");

            assertThat(response.getErrors())
                    .singleElement()
                    .satisfies(error -> assertThat(error.getExtensions()).containsEntry("classification", "FORBIDDEN"));
            assertThat(mediaTypes(gameId)).isEmpty();
        }

        @Test
        void ownerOrParticipant_startLivestream_onTheirPrivateGame_unchanged() {
            HttpGraphQlTester participant = provisionedTester("lao-participant");
            String gameId = createTennisGame("PRIVATE");
            addIndividualParticipant(gameId, getCurrentUserId(participant));

            for (HttpGraphQlTester caller : List.of(owner, participant)) {
                assertThat(startAnswer(caller, gameId))
                        .containsEntry("__typename", "GameNotInProgressError")
                        .containsEntry(
                                "message",
                                "Livestreams can only be started for games that are in progress. Current status: SCHEDULED");
            }

            startGame(gameId);
            String ownerStreamId = startedStream(owner, gameId, LIVE_SLUG, "Live Now", "Second half");
            assertThat(endedMedia(endLivestream(owner, ownerStreamId))).containsEntry("__typename", "VideoMedia");
            String participantStreamId = startedStream(participant, gameId, SECRET_SLUG, SECRET_TITLE, null);

            assertThat(mediaTypes(gameId))
                    .isEqualTo(Map.of(ownerStreamId, "VideoMedia", participantStreamId, "LivestreamMedia"));
        }

        private Map<String, String> missingGameAnswer(String gameId) {
            GraphQlResponse response = startLivestream(stranger, gameId, LIVE_SLUG, "Live Now", "Second half");
            String raw = response.toMap().toString();
            for (GameStatus status : GameStatus.values()) {
                assertThat(raw).doesNotContain(status.name());
            }
            assertThat(response.toMap()).containsOnlyKeys("data");
            Map<String, Object> answer = response.field("startLivestream").getValue();
            Map<String, String> normalized = new HashMap<>();
            answer.forEach((key, value) -> {
                String text = String.valueOf(value);
                normalized.put(key, text.equals(gameId) ? "{gameId}" : text.replace("'" + gameId + "'", "'{gameId}'"));
            });
            return normalized;
        }
    }

    private static void assertForbidden(GraphQlResponse response) {
        assertThat(response.toMap()).containsOnlyKeys("data", "errors");
        assertThat(response.field("endLivestream").<Object>getValue()).isNull();
        assertThat(response.getErrors())
                .singleElement()
                .satisfies(error -> assertThat(error.getExtensions()).containsEntry("classification", "FORBIDDEN"));
    }

    private static void assertCarriesNoSecret(GraphQlResponse response) {
        assertThat(response.toMap().toString())
                .doesNotContain(SECRET_TITLE)
                .doesNotContain(SECRET_DESCRIPTION)
                .doesNotContain(SECRET_SLUG);
    }

    private String endedStream(HttpGraphQlTester caller, String gameId) {
        String mediaId = startedStream(caller, gameId, SECRET_SLUG, SECRET_TITLE, SECRET_DESCRIPTION);
        assertThat(endedMedia(endLivestream(caller, mediaId))).containsEntry("__typename", "VideoMedia");
        return mediaId;
    }

    private static Map<String, Object> endedMedia(GraphQlResponse response) {
        assertThat(response.getErrors()).isEmpty();
        assertThat(response.field("endLivestream.__typename").<String>getValue())
                .isEqualTo("EndLivestreamResponse");
        return response.field("endLivestream.gameMedia").getValue();
    }

    private static Map<String, Object> withoutUpdatedAt(Map<String, Object> media) {
        Map<String, Object> copy = new HashMap<>(media);
        copy.remove("updatedAt");
        return copy;
    }

    private static GraphQlResponse endLivestream(HttpGraphQlTester caller, String mediaId) {
        return caller.document("""
                        mutation {
                          endLivestream(input: { id: %s }) {
                            __typename
                            ... on EndLivestreamResponse {
                              gameMedia {
                                id
                                __typename
                                source
                                url
                                thumbnailUrl
                                title
                                description
                                embedUrl
                                createdAt
                                updatedAt
                                addedBy { id username }
                              }
                            }
                            ... on GameMediaNotFoundError { message }
                          }
                        }
                        """.formatted(mediaId)).execute().returnResponse();
    }

    private static String startedStream(
            HttpGraphQlTester caller, String gameId, String slug, String title, String description) {
        GraphQlResponse response = startLivestream(caller, gameId, slug, title, description);
        assertThat(response.getErrors()).isEmpty();
        assertThat(response.field("startLivestream.gameMedia.__typename").<String>getValue())
                .isEqualTo("LivestreamMedia");
        return response.field("startLivestream.gameMedia.id").getValue();
    }

    private static Map<String, Object> startAnswer(HttpGraphQlTester caller, String gameId) {
        GraphQlResponse response = startLivestream(caller, gameId, LIVE_SLUG, "Live Now", "Second half");
        assertThat(response.toMap()).containsOnlyKeys("data");
        return response.field("startLivestream").getValue();
    }

    private static GraphQlResponse startLivestream(
            HttpGraphQlTester caller, String gameId, String slug, String title, String description) {
        String descriptionArgument = description == null ? "" : ", description: \"%s\"".formatted(description);
        return caller.document("""
                        mutation {
                          startLivestream(input: {
                            gameId: %s,
                            source: YOUTUBE,
                            title: "%s"%s,
                            url: "https://www.youtube.com/live/%s",
                            embedUrl: "https://www.youtube.com/embed/%s"
                          }) {
                            __typename
                            ... on StartLivestreamResponse { gameMedia { id __typename } }
                            ... on GameNotFoundError { message gameId }
                            ... on GameNotInProgressError { message }
                          }
                        }
                        """.formatted(gameId, title, descriptionArgument, slug, slug))
                .execute()
                .returnResponse();
    }

    private Map<String, String> mediaTypes(String gameId) {
        GraphQlResponse response =
                owner.document("""
                        query {
                          game(id: %s) {
                            media(first: 10) { edges { node { id __typename } } }
                          }
                        }
                        """.formatted(gameId)).execute().returnResponse();
        assertThat(response.getErrors()).isEmpty();
        List<Object> edges = response.field("game.media.edges").getValue();
        Map<String, String> types = new HashMap<>();
        for (int i = 0; i < edges.size(); i++) {
            types.put(
                    response.field("game.media.edges[%d].node.id".formatted(i)).getValue(),
                    response.field("game.media.edges[%d].node.__typename".formatted(i))
                            .getValue());
        }
        return types;
    }

    private String createTennisGame(String visibility) {
        return owner.document("""
                        mutation {
                          createGame(input: { tennis: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: SINGLES },
                            visibility: %s
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private void startGame(String gameId) {
        owner.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse { game { gameStatus } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("IN_PROGRESS");
    }

    private void endGame(String gameId) {
        owner.document("""
                        mutation {
                          endGame(input: { id: %s }) {
                            ... on EndGameResponse { game { gameStatus } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("endGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE");
    }

    private void addIndividualParticipant(String gameId, Long userId) {
        owner.document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %s } }) {
                            ... on AddGameParticipantResponse { participant { id } }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("addGameParticipant.participant.id")
                .hasValue();
    }

    private void addEditor(String gameId, Long userId) {
        owner.document("mutation { addGameEditor(input: { gameId: %s, userId: %d }) { __typename } }"
                        .formatted(gameId, userId))
                .execute()
                .path("addGameEditor.__typename")
                .entity(String.class)
                .isEqualTo("AddGameEditorResponse");
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
