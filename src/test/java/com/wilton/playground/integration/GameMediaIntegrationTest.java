package com.wilton.playground.integration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import java.net.URI;
import java.net.URISyntaxException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class GameMediaIntegrationTest extends AbstractIntegrationTest {

    // -------------------------------------------------------------------------
    // Shared test URLs
    // -------------------------------------------------------------------------
    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final String YOUTUBE_URL_2 = "https://www.youtube.com/watch?v=abcdefghijk";

    /**
     * Mock UrlResolutionService to avoid external HTTP calls and the RestClient.Builder
     * dependency that is unavailable in the reactive test context loaded by
     * {@code @AutoConfigureHttpGraphQlTester}.
     *
     * <p>validateUrl is a no-op (void, Mockito default). detectProvider is stubbed to return
     * YOUTUBE for YouTube hosts and TWITCH for Twitch hosts, matching production behaviour for
     * the URLs used in these tests.
     */
    @MockitoBean
    private UrlResolutionService urlResolutionService;

    @BeforeEach
    void stubUrlResolutionService() {
        // validateUrl is void — no-op by default
        doNothing().when(urlResolutionService).validateUrl(any());

        // detectProvider: matches known providers by hostname substring, falls back to CUSTOM_URL
        when(urlResolutionService.detectProvider(any())).thenAnswer(invocation -> {
            String host = invocation.getArgument(0);
            if (host == null) {
                return MediaSource.CUSTOM_URL;
            }
            String lower = host.toLowerCase();
            if (lower.contains("youtube")) {
                return MediaSource.YOUTUBE;
            }
            if (lower.contains("twitch")) {
                return MediaSource.TWITCH;
            }
            return MediaSource.CUSTOM_URL;
        });

        // resolve: used by the resolveUrl query
        when(urlResolutionService.resolve(any())).thenAnswer(invocation -> {
            String url = invocation.getArgument(0);
            MediaSource source = urlResolutionService.detectProvider(extractHostFromUrl(url));
            MediaType type = (source == MediaSource.CUSTOM_URL) ? MediaType.LINK : MediaType.VIDEO;
            return new UrlResolutionResult(type, source, url, null, null, null, null, null, null);
        });
    }

    // -------------------------------------------------------------------------
    // Helper methods
    // -------------------------------------------------------------------------

    private static String extractHostFromUrl(String url) {
        if (url == null) {
            return null;
        }
        try {
            URI uri = new URI(url);
            return uri.getHost();
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private String createBasketballGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse { game { id gameStatus } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("IN_PROGRESS");
    }

    private void endGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          endGame(input: { id: %s }) {
                            ... on EndGameResponse { game { id gameStatus } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("endGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE");
    }

    private String addGameMediaLinkAndGetId(HttpGraphQlTester tester, String gameId, String url) {
        return tester.document("""
                        mutation {
                          addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                            ... on AddGameMediaLinkResponse {
                              gameMedia {
                                id
                                __typename
                              }
                            }
                          }
                        }
                        """.formatted(gameId, url))
                .execute()
                .path("addGameMediaLink.gameMedia.id")
                .entity(String.class)
                .get();
    }

    private String addIndividualParticipantAndGetPlayerId(HttpGraphQlTester tester, String gameId, String playerId) {
        tester.document("""
                        mutation {
                          addGameParticipant(input: {
                            individual: { gameId: %s, playerId: %s }
                          }) {
                            ... on AddGameParticipantResponse {
                              participant { id }
                            }
                          }
                        }
                        """.formatted(gameId, playerId))
                .execute()
                .path("addGameParticipant.participant.id")
                .hasValue();
        return playerId;
    }

    private String startLivestreamAndGetId(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        mutation {
                          startLivestream(input: {
                            gameId: %s,
                            source: YOUTUBE,
                            title: "Test Stream",
                            url: "https://www.youtube.com/live/teststream",
                            embedUrl: "https://www.youtube.com/embed/teststream"
                          }) {
                            ... on StartLivestreamResponse {
                              gameMedia { id __typename }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startLivestream.gameMedia.id")
                .entity(String.class)
                .get();
    }

    // -------------------------------------------------------------------------
    // LinkFlow
    // -------------------------------------------------------------------------

    @Nested
    class LinkFlow {

        private static final String USER_ID = "integ-gm-link";

        @Test
        void addGameMediaLink_createsVideoMediaForYouTubeUrl() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-add");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                                __typename
                                ... on AddGameMediaLinkResponse {
                                  gameMedia {
                                    id
                                    __typename
                                    source
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .path("addGameMediaLink.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameMediaLinkResponse")
                    .path("addGameMediaLink.gameMedia.id")
                    .hasValue()
                    .path("addGameMediaLink.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("VideoMedia")
                    .path("addGameMediaLink.gameMedia.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE");
        }

        @Test
        void addGameMediaLink_duplicateUrl_returnsDuplicateMediaError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-dup");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            // Add the URL the first time
            addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL);

            // Add the same URL again — should return DuplicateMediaError
            tester.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                                __typename
                                ... on DuplicateMediaError {
                                  message
                                  existingGameMediaId
                                }
                              }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .path("addGameMediaLink.__typename")
                    .entity(String.class)
                    .isEqualTo("DuplicateMediaError")
                    .path("addGameMediaLink.existingGameMediaId")
                    .hasValue();
        }

        @Test
        void gameMediaConnection_returnsAddedLinkWithCorrectTypename() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-conn");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL);

            tester.document("""
                            query {
                              game(id: %s) {
                                media(first: 10) {
                                  edges {
                                    node {
                                      id
                                      __typename
                                      source
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("game.media.edges[0].node.__typename")
                    .entity(String.class)
                    .isEqualTo("VideoMedia")
                    .path("game.media.edges[0].node.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE");
        }

        @Test
        void resolveUrl_returnsPreviewDataForYouTubeUrl() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-resolve");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            query {
                              resolveUrl(input: { url: "%s", gameId: %s }) {
                                __typename
                                ... on ResolveUrlResponse {
                                  type
                                  source
                                  resolvedUrl
                                }
                              }
                            }
                            """.formatted(YOUTUBE_URL, gameId))
                    .execute()
                    .path("resolveUrl.__typename")
                    .entity(String.class)
                    .isEqualTo("ResolveUrlResponse")
                    .path("resolveUrl.type")
                    .entity(String.class)
                    .isEqualTo("VIDEO")
                    .path("resolveUrl.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE")
                    .path("resolveUrl.resolvedUrl")
                    .entity(String.class)
                    .isEqualTo(YOUTUBE_URL);
        }
    }

    // -------------------------------------------------------------------------
    // LivestreamLifecycle
    // -------------------------------------------------------------------------

    @Nested
    class LivestreamLifecycle {

        private static final String USER_ID = "integ-gm-ls";

        @Test
        void startLivestream_heartbeat_endLivestream_transitionsTypename() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-full");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            // Start livestream — expect LivestreamMedia
            String mediaId = tester.document("""
                            mutation {
                              startLivestream(input: {
                                gameId: %s,
                                source: YOUTUBE,
                                title: "My Stream",
                                description: "Live game coverage",
                                url: "https://www.youtube.com/live/abc123",
                                embedUrl: "https://www.youtube.com/embed/abc123"
                              }) {
                                __typename
                                ... on StartLivestreamResponse {
                                  gameMedia {
                                    id
                                    __typename
                                    source
                                    title
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("startLivestream.__typename")
                    .entity(String.class)
                    .isEqualTo("StartLivestreamResponse")
                    .path("startLivestream.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamMedia")
                    .path("startLivestream.gameMedia.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE")
                    .path("startLivestream.gameMedia.title")
                    .entity(String.class)
                    .isEqualTo("My Stream")
                    .path("startLivestream.gameMedia.id")
                    .entity(String.class)
                    .get();

            // Heartbeat — confirm still LivestreamMedia
            tester.document("""
                            mutation {
                              livestreamHeartbeat(input: { id: %s }) {
                                __typename
                                ... on LivestreamHeartbeatResponse {
                                  gameMedia {
                                    __typename
                                  }
                                }
                              }
                            }
                            """.formatted(mediaId))
                    .execute()
                    .path("livestreamHeartbeat.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamHeartbeatResponse")
                    .path("livestreamHeartbeat.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamMedia");

            // End livestream — expect VideoMedia
            tester.document("""
                            mutation {
                              endLivestream(input: { id: %s }) {
                                __typename
                                ... on EndLivestreamResponse {
                                  gameMedia {
                                    id
                                    __typename
                                    source
                                  }
                                }
                              }
                            }
                            """.formatted(mediaId))
                    .execute()
                    .path("endLivestream.__typename")
                    .entity(String.class)
                    .isEqualTo("EndLivestreamResponse")
                    .path("endLivestream.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("VideoMedia")
                    .path("endLivestream.gameMedia.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE");
        }

        @Test
        void startLivestream_gameNotInProgress_returnsGameNotInProgressError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-scheduled");

            // Game is SCHEDULED — startLivestream should fail
            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              startLivestream(input: {
                                gameId: %s,
                                source: YOUTUBE,
                                title: "Stream",
                                url: "https://www.youtube.com/live/abc",
                                embedUrl: "https://www.youtube.com/embed/abc"
                              }) {
                                __typename
                                ... on GameNotInProgressError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("startLivestream.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotInProgressError");
        }

        @Test
        void startLivestream_secondConcurrentLivestream_returnsError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-concurrent");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            // Start first livestream
            startLivestreamAndGetId(tester, gameId);

            // Attempt second livestream — should fail with BAD_REQUEST (unique constraint
            // violation: only one active LIVESTREAM per game is allowed)
            tester.document("""
                            mutation {
                              startLivestream(input: {
                                gameId: %s,
                                source: TWITCH,
                                title: "Second Stream",
                                url: "https://www.twitch.tv/testchannel",
                                embedUrl: "https://player.twitch.tv/?channel=testchannel"
                              }) {
                                __typename
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .errors()
                    .expect(error -> "BAD_REQUEST".equals(error.getExtensions().get("classification")))
                    .verify();
        }
    }

    // -------------------------------------------------------------------------
    // DeleteGameMedia
    // -------------------------------------------------------------------------

    @Nested
    class DeleteGameMedia {

        private static final String USER_ID = "integ-gm-delete";

        @Test
        void deleteOwnMedia_removedFromGallery() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-own");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            String mediaId = addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL);

            // Delete the media
            tester.document("""
                            mutation {
                              deleteGameMedia(input: { id: %s }) {
                                __typename
                                ... on DeleteGameMediaResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(mediaId))
                    .execute()
                    .path("deleteGameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("DeleteGameMediaResponse")
                    .path("deleteGameMedia.id")
                    .entity(String.class)
                    .isEqualTo(mediaId);

            // Verify removed from gallery
            tester.document("""
                            query {
                              game(id: %s) {
                                media(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        @Test
        void deleteMediaAsOrganizer_allowed() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-org");
            HttpGraphQlTester participant = authenticatedTester(USER_ID + "-part");
            provisionUser(participant);

            // Use tennis singles so the participant can be added as an IndividualParticipant.
            // Basketball (FIVE_ON_FIVE) requires TeamInstance participants.
            String gameId = createTennisSinglesGameAndGetId(owner);
            startGame(owner, gameId);

            // Owner adds the participant to the game so they have a game role
            String participantPlayerId = getPlayerIdForUser(participant);
            addIndividualParticipantAndGetPlayerId(owner, gameId, participantPlayerId);

            // Participant adds media
            String mediaId = addGameMediaLinkAndGetId(participant, gameId, YOUTUBE_URL);

            // Owner (organizer) deletes participant's media
            owner.document("""
                            mutation {
                              deleteGameMedia(input: { id: %s }) {
                                __typename
                                ... on DeleteGameMediaResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(mediaId))
                    .execute()
                    .path("deleteGameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("DeleteGameMediaResponse")
                    .path("deleteGameMedia.id")
                    .entity(String.class)
                    .isEqualTo(mediaId);
        }
    }

    // -------------------------------------------------------------------------
    // Authorization
    // -------------------------------------------------------------------------

    @Nested
    class Authorization {

        private static final String USER_ID = "integ-gm-authz";

        @Test
        void nonParticipant_cannotAddMedia() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-stranger");
            provisionUser(stranger);

            String gameId = createBasketballGameAndGetId(owner);
            startGame(owner, gameId);

            // Stranger tries to add media — should fail with FORBIDDEN
            stranger.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                                __typename
                              }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .errors()
                    .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                    .verify();
        }

        @Test
        void nonParticipant_cannotResolveUrl() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-ru");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-stranger-ru");
            provisionUser(stranger);

            String gameId = createBasketballGameAndGetId(owner);
            startGame(owner, gameId);

            // Stranger tries to resolve URL — should fail with FORBIDDEN
            stranger.document("""
                            query {
                              resolveUrl(input: { url: "%s", gameId: %s }) {
                                __typename
                                ... on ResolveUrlResponse { resolvedUrl }
                              }
                            }
                            """.formatted(YOUTUBE_URL, gameId))
                    .execute()
                    .errors()
                    .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                    .verify();
        }

        @Test
        void blockedUserMedia_isExcludedFromGameMedia() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-blk");
            HttpGraphQlTester blocked = authenticatedTester(USER_ID + "-blocked-blk");
            HttpGraphQlTester viewer = authenticatedTester(USER_ID + "-viewer-blk");
            provisionUser(blocked);
            provisionUser(viewer);

            // Use tennis singles so the blocked user can be added as an IndividualParticipant.
            // Basketball (FIVE_ON_FIVE) requires TeamInstance participants.
            String gameId = createTennisSinglesGameAndGetId(owner);
            startGame(owner, gameId);

            // Blocked user adds media as a participant (owner adds them first)
            String blockedPlayerId = getPlayerIdForUser(blocked);
            addIndividualParticipantAndGetPlayerId(owner, gameId, blockedPlayerId);
            addGameMediaLinkAndGetId(blocked, gameId, YOUTUBE_URL);

            // Owner also adds media (so there are two items total)
            addGameMediaLinkAndGetId(owner, gameId, YOUTUBE_URL_2);

            // Before block: owner sees both items (authenticated pre-condition check)
            owner.document("""
                            query {
                              game(id: %s) {
                                media(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(2);

            // Viewer blocks the blocked user
            viewer.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(USER_ID + "-blocked-blk"))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(USER_ID + "-blocked-blk");

            // Now viewer sees only owner's media (blocked user's media is excluded)
            viewer.document("""
                            query {
                              game(id: %s) {
                                media(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }
    }

    // -------------------------------------------------------------------------
    // GameStatusCheck
    // -------------------------------------------------------------------------

    @Nested
    class GameStatusCheck {

        private static final String USER_ID = "integ-gm-status";

        @Test
        void addGameMediaLink_onScheduledGame_returnsGameNotInProgressError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-sched");

            String gameId = createBasketballGameAndGetId(tester);
            // Game is still SCHEDULED — do NOT call startGame

            tester.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                                __typename
                                ... on GameNotInProgressError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .path("addGameMediaLink.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotInProgressError");
        }

        @Test
        void addGameMediaLink_onInProgressGame_succeeds() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-inprog");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                                __typename
                                ... on AddGameMediaLinkResponse {
                                  gameMedia { id }
                                }
                              }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .path("addGameMediaLink.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameMediaLinkResponse");
        }

        @Test
        void addGameMediaLink_onCompleteGame_succeeds() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-complete");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            endGame(tester, gameId);

            tester.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                                __typename
                                ... on AddGameMediaLinkResponse {
                                  gameMedia { id }
                                }
                              }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .path("addGameMediaLink.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameMediaLinkResponse");
        }

        @Test
        void startLivestream_onCompleteGame_returnsGameNotInProgressError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-ls-complete");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            endGame(tester, gameId);

            // startLivestream requires IN_PROGRESS, not COMPLETE
            tester.document("""
                            mutation {
                              startLivestream(input: {
                                gameId: %s,
                                source: YOUTUBE,
                                title: "Stream",
                                url: "https://www.youtube.com/live/xyz",
                                embedUrl: "https://www.youtube.com/embed/xyz"
                              }) {
                                __typename
                                ... on GameNotInProgressError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("startLivestream.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotInProgressError");
        }
    }
}
