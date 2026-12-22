package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class GameMediaIntegrationTest extends AbstractIntegrationTest {

    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final String YOUTUBE_URL_2 = "https://www.youtube.com/watch?v=abcdefghijk";

    @MockitoBean
    private UrlResolutionService urlResolutionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void stubUrlResolutionService() {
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

        when(urlResolutionService.resolve(any())).thenAnswer(invocation -> {
            String url = invocation.getArgument(0);
            MediaSource source = detectSourceFromHost(url);
            MediaType type = (source == MediaSource.CUSTOM_URL) ? MediaType.LINK : MediaType.VIDEO;
            return new UrlResolutionResult(type, source, url, null, null, null, null, null, null);
        });
    }

    private static MediaSource detectSourceFromHost(String url) {
        if (url == null) {
            return MediaSource.CUSTOM_URL;
        }
        String lower = url.toLowerCase();
        if (lower.contains("youtube")) {
            return MediaSource.YOUTUBE;
        }
        if (lower.contains("twitch")) {
            return MediaSource.TWITCH;
        }
        return MediaSource.CUSTOM_URL;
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

    private void addIndividualParticipant(HttpGraphQlTester tester, String gameId, Long userId) {
        tester.document("""
                        mutation {
                          addGameParticipant(input: {
                            individual: { gameId: %s, userId: %s }
                          }) {
                            ... on AddGameParticipantResponse {
                              participant { id }
                            }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("addGameParticipant.participant.id")
                .hasValue();
    }

    private String addTeamAndGetId(HttpGraphQlTester tester, String gameId, Long userId) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: {
                            teamInstance: { gameId: %s, name: "Home", userIds: [%s] }
                          }) {
                            ... on AddGameParticipantResponse {
                              participant { id }
                            }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private String mediaTypeOf(String mediaId) {
        return jdbcTemplate.queryForObject(
                "SELECT media_type FROM game_media WHERE id = ?", String.class, Long.parseLong(mediaId));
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

            addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL);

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

    @Nested
    class LivestreamLifecycle {

        private static final String USER_ID = "integ-gm-ls";

        @Test
        void startLivestream_heartbeat_endLivestream_transitionsTypename() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-full");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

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
        void endingAnImageOrLink_invalidInput_itemUnchanged() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-not-live");
            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            String linkId = addGameMediaLinkAndGetId(tester, gameId, "https://example.com/recap");
            assertThat(mediaTypeOf(linkId)).isEqualTo("LINK");

            assertEndingIsRefused(tester, linkId);
            assertThat(mediaTypeOf(linkId)).isEqualTo("LINK");

            jdbcTemplate.update("UPDATE game_media SET media_type = 'IMAGE' WHERE id = ?", Long.parseLong(linkId));
            assertEndingIsRefused(tester, linkId);
            assertThat(mediaTypeOf(linkId)).isEqualTo("IMAGE");
        }

        private static void assertEndingIsRefused(HttpGraphQlTester tester, String mediaId) {
            tester.document("""
                            mutation {
                              endLivestream(input: { id: %s }) {
                                __typename
                                ... on InvalidInputError { field code }
                              }
                            }
                            """.formatted(mediaId))
                    .execute()
                    .path("endLivestream.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidInputError")
                    .path("endLivestream.field")
                    .valueIsNull()
                    .path("endLivestream.code")
                    .entity(String.class)
                    .isEqualTo("NOT_A_LIVESTREAM");
        }

        @Test
        void startLivestream_gameNotInProgress_returnsGameNotInProgressError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-scheduled");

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

            startLivestreamAndGetId(tester, gameId);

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

        @Test
        void removeUserFromTeamInstance_byAccountId_endsTheRemovedMembersLivestream() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-remover");
            HttpGraphQlTester member = authenticatedTester(USER_ID + "-removed");
            Long memberId = getCurrentUserId(member);
            String gameId = createBasketballGameAndGetId(owner);
            String teamId = addTeamAndGetId(owner, gameId, memberId);
            startGame(owner, gameId);
            String mediaId = startLivestreamAndGetId(member, gameId);
            assertThat(mediaTypeOf(mediaId)).isEqualTo("LIVESTREAM");

            owner.document("""
                            mutation {
                              removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s }) { __typename }
                            }
                            """.formatted(teamId, memberId))
                    .execute()
                    .path("removeUserFromTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveUserFromTeamInstanceResponse");

            assertThat(mediaTypeOf(mediaId)).as("the member's livestream ended").isEqualTo("VIDEO");
        }
    }

    @Nested
    class DeleteGameMedia {

        private static final String USER_ID = "integ-gm-delete";

        @Test
        void deleteOwnMedia_removedFromGallery() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-own");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            String mediaId = addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL);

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

            String gameId = createTennisSinglesGameAndGetId(owner);
            startGame(owner, gameId);

            Long participantUserId = getCurrentUserId(participant);
            addIndividualParticipant(owner, gameId, participantUserId);

            String mediaId = addGameMediaLinkAndGetId(participant, gameId, YOUTUBE_URL);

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
        void stranger_onScheduledPublicGame_getsForbidden() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-sch");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-stranger-sch");
            provisionUser(stranger);

            String gameId = createBasketballGameAndGetId(owner);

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
        void stranger_onPrivateGame_getsGameNotFoundError() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-priv");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-stranger-priv");
            provisionUser(stranger);

            String gameId = owner.document("""
                            mutation {
                              createGame(input: { basketball: {
                                startDate: "2026-04-01T18:00:00Z",
                                metadata: { format: FIVE_ON_FIVE },
                                visibility: PRIVATE
                              }}) {
                                ... on CreateGameResponse { game { id } }
                              }
                            }
                            """)
                    .execute()
                    .path("createGame.game.id")
                    .entity(String.class)
                    .get();
            startGame(owner, gameId);

            stranger.document("""
                            query {
                              resolveUrl(input: { url: "%s", gameId: %s }) {
                                __typename
                              }
                            }
                            """.formatted(YOUTUBE_URL, gameId))
                    .execute()
                    .path("resolveUrl.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotFoundError");

            stranger.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                                __typename
                              }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .path("addGameMediaLink.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotFoundError");
        }

        @Test
        void nonParticipant_cannotResolveUrl() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-ru");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-stranger-ru");
            provisionUser(stranger);

            String gameId = createBasketballGameAndGetId(owner);
            startGame(owner, gameId);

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
            Long blockedId = getCurrentUserId(blocked);

            String gameId = createTennisSinglesGameAndGetId(owner);
            startGame(owner, gameId);

            addIndividualParticipant(owner, gameId, blockedId);
            addGameMediaLinkAndGetId(blocked, gameId, YOUTUBE_URL);

            addGameMediaLinkAndGetId(owner, gameId, YOUTUBE_URL_2);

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

            viewer.document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(blockedId))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(blockedId));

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

    @Nested
    class GameStatusCheck {

        private static final String USER_ID = "integ-gm-status";

        @Test
        void addGameMediaLink_onScheduledGame_returnsGameNotInProgressError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-sched");

            String gameId = createBasketballGameAndGetId(tester);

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
        void addGameMediaLink_onFinalizedGame_succeeds() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-finalized");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            endGame(tester, gameId);
            tester.document("""
                            mutation {
                              finalizeGameResults(input: { id: %s }) { __typename }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("finalizeGameResults.__typename")
                    .entity(String.class)
                    .isEqualTo("FinalizeGameResultsResponse");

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

    @Nested
    class ArchivedLeagueGame {

        private HttpGraphQlTester admin;
        private HttpGraphQlTester player;
        private String leagueId;
        private String gameId;

        @BeforeEach
        void inProgressLeagueGame() {
            admin = authenticatedTester("integ-gm-league-admin");
            provisionUser(admin);
            player = authenticatedTester("integ-gm-league-player");
            provisionUser(player);
            Long playerId = getCurrentUserId(player);
            LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
            leagueId = leagues.createLeague(leagues.createOrganization("Media Org"), "Media League", "UNLISTED");
            String seasonId = leagues.createSeason(leagueId);
            String homeTeamId = leagues.createTeam(seasonId, "Home");
            String awayTeamId = leagues.createTeam(seasonId, "Away");
            leagues.addMember(leagueId, player, playerId);
            leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, playerId));
            gameId = leagues.scheduleGame(
                    leagueId,
                    seasonId,
                    homeTeamId,
                    awayTeamId,
                    "PUBLIC",
                    Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
            startGame(admin, gameId);
        }

        @Test
        void addGameMediaLink_archivedLeagueGame_participant_stillAdds() {
            archiveLeague();

            player.document("""
                            mutation {
                              addGameMediaLink(input: { gameId: %s, url: "%s" }) { __typename }
                            }
                            """.formatted(gameId, YOUTUBE_URL))
                    .execute()
                    .path("addGameMediaLink.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameMediaLinkResponse");
        }

        @Test
        void deleteGameMedia_archivedLeagueGame_adder_stillDeletes() {
            String mediaId = addGameMediaLinkAndGetId(player, gameId, YOUTUBE_URL);
            archiveLeague();

            player.document("""
                            mutation {
                              deleteGameMedia(input: { id: %s }) { __typename }
                            }
                            """.formatted(mediaId))
                    .execute()
                    .path("deleteGameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("DeleteGameMediaResponse");
            player.document("query { game(id: %s) { media(first: 10) { edges { node { id } } } } }".formatted(gameId))
                    .execute()
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        private void archiveLeague() {
            admin.document("mutation { archiveLeague(leagueId: \"%s\") { __typename } }".formatted(leagueId))
                    .execute()
                    .path("archiveLeague.__typename")
                    .entity(String.class)
                    .isEqualTo("ArchiveLeagueResponse");
        }
    }
}
