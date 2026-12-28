package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class GameMediaIntegrationTest extends AbstractIntegrationTest {

    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final String YOUTUBE_URL_2 = "https://www.youtube.com/watch?v=abcdefghijk";
    private static final String ARTICLE_URL = "https://example.com/article";
    private static final String UNREACHABLE_URL = "https://unreachable.invalid/clip";
    private static final int LINKS_PER_GAME_AND_HOUR = 10;
    private static final String MISSING_ID = "999999999";

    private static final String TYPE = "__typename";
    private static final String RESOLVE_URL = """
            query {
              answer: resolveUrl(input: { gameId: %s, url: "%s" }) { __typename ... on Error { message } }
            }
            """;
    private static final String ADD_LINK = """
            mutation {
              answer: addGameMediaLink(input: { gameId: %s, url: "%s" }) { __typename ... on Error { message } }
            }
            """;
    private static final String ADD_LINK_AND_READ_IT = """
            mutation {
              answer: addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                __typename
                ... on AddGameMediaLinkResponse { gameMedia { id addedBy { id } } }
              }
            }
            """;
    private static final String DELETE_MEDIA = """
            mutation {
              answer: deleteGameMedia(input: { id: %s }) { __typename ... on Error { message } }
            }
            """;
    private static final Map<String, Object> REFUSED =
            Map.of(TYPE, "RefusedError", "message", "This can't be done now");
    private static final ParameterizedTypeReference<Map<String, Object>> ANSWER = new ParameterizedTypeReference<>() {};

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private UrlResolutionService urlResolutionService;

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
            return new UrlResolutionResult(type, source, url, null, null, null, null);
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
        return createBasketballGameAndGetId(tester, GameVisibility.PUBLIC);
    }

    private String createBasketballGameAndGetId(HttpGraphQlTester tester, GameVisibility visibility) {
        return tester.document("""
                        mutation {
                          createGame(input: {
                            requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } },
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            visibility: %s
                          }) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """.formatted(UUID.randomUUID(), visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createStartedPrivateGameAndGetId(HttpGraphQlTester tester) {
        String gameId = createBasketballGameAndGetId(tester, GameVisibility.PRIVATE);
        startGame(tester, gameId);
        return gameId;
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

    private static Map<String, Object> answer(HttpGraphQlTester tester, String call, Object... arguments) {
        return tester.document(call.formatted(arguments))
                .execute()
                .path("answer")
                .entity(ANSWER)
                .get();
    }

    private List<Long> savedMedia(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM game_media WHERE game_id = ?", Long.class, Long.parseLong(gameId));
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
        void theSameLinkTwice_returnsTheFirst() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-dup");
            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            String first = addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL);

            assertThat(answer(tester, RESOLVE_URL, gameId, YOUTUBE_URL)).containsEntry(TYPE, "ResolveUrlResponse");
            assertThat(addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL)).isEqualTo(first);

            assertThat(savedMedia(gameId)).containsExactly(Long.valueOf(first));
        }

        @Test
        void theSameLinkTwice_doesNotCountAgainstTheLimit() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-limit");
            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            String first = addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL);
            for (int link = 1; link < LINKS_PER_GAME_AND_HOUR; link++) {
                addGameMediaLinkAndGetId(tester, gameId, "https://example.com/" + link);
            }

            assertThat(answer(tester, ADD_LINK, gameId, YOUTUBE_URL_2)).containsEntry(TYPE, "RateLimitedError");
            assertThat(addGameMediaLinkAndGetId(tester, gameId, YOUTUBE_URL)).isEqualTo(first);

            assertThat(savedMedia(gameId)).hasSize(LINKS_PER_GAME_AND_HOUR);
        }

        @ParameterizedTest
        @ValueSource(strings = {RESOLVE_URL, ADD_LINK})
        void aLinkThatCannotBeOpened_isInput(String call) {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-closed");
            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            when(urlResolutionService.resolve(UNREACHABLE_URL)).thenThrow(new InputNotAcceptedException());

            assertThat(answer(tester, call, gameId, UNREACHABLE_URL))
                    .containsExactlyInAnyOrderEntriesOf(
                            Map.of(TYPE, "InputError", "message", "Check what you entered"));

            assertThat(savedMedia(gameId)).isEmpty();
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

        @Test
        void deleteMediaOfAnotherParticipant_refusedForAStrangerAndAParticipant_videoStays() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-refuse-owner");
            HttpGraphQlTester participant = authenticatedTester(USER_ID + "-refuse-part");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-refuse-stranger");
            provisionUser(participant);
            provisionUser(stranger);
            String gameId = createTennisSinglesGameAndGetId(owner);
            startGame(owner, gameId);
            addIndividualParticipant(owner, gameId, getCurrentUserId(participant));
            String mediaId = addGameMediaLinkAndGetId(owner, gameId, YOUTUBE_URL);

            assertThat(answer(stranger, DELETE_MEDIA, mediaId)).isEqualTo(REFUSED);
            assertThat(answer(participant, DELETE_MEDIA, mediaId)).isEqualTo(REFUSED);

            owner.document("query { game(id: %s) { media(first: 10) { edges { node { id } } } } }".formatted(gameId))
                    .execute()
                    .path("game.media.edges[*].node.id")
                    .entityList(String.class)
                    .containsExactly(mediaId);
        }

        @Test
        void mediaOfAGameThatIsNotVisible_isRefusedLikeMissingMedia_andStays() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-hidden-owner");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-hidden-stranger");
            provisionUser(stranger);
            String gameId = createStartedPrivateGameAndGetId(owner);
            String mediaId = addGameMediaLinkAndGetId(owner, gameId, YOUTUBE_URL);

            assertThat(answer(stranger, DELETE_MEDIA, mediaId)).isEqualTo(REFUSED);
            assertThat(answer(stranger, DELETE_MEDIA, MISSING_ID)).isEqualTo(REFUSED);

            assertThat(savedMedia(gameId)).containsExactly(Long.valueOf(mediaId));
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

            assertThat(answer(stranger, ADD_LINK, gameId, YOUTUBE_URL)).isEqualTo(REFUSED);
            assertThat(savedMedia(gameId)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {RESOLVE_URL, ADD_LINK})
        void aLinkForAGameThatIsNotVisible_isRefused(String call) {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-priv");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-stranger-priv");
            provisionUser(stranger);
            String gameId = createStartedPrivateGameAndGetId(owner);

            assertThat(answer(stranger, call, gameId, YOUTUBE_URL)).isEqualTo(REFUSED);
            assertThat(answer(stranger, call, MISSING_ID, YOUTUBE_URL)).isEqualTo(REFUSED);

            assertThat(savedMedia(gameId)).isEmpty();
        }

        @Test
        void nonParticipant_cannotResolveUrl() {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-ru");
            HttpGraphQlTester stranger = authenticatedTester(USER_ID + "-stranger-ru");
            provisionUser(stranger);

            String gameId = createBasketballGameAndGetId(owner);
            startGame(owner, gameId);

            assertThat(answer(stranger, RESOLVE_URL, gameId, YOUTUBE_URL)).isEqualTo(REFUSED);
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

            block(viewer, blockedId);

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

        @ParameterizedTest
        @CsvSource({"true, " + YOUTUBE_URL, "false, " + ARTICLE_URL})
        void aLinkSomeoneElseAdded_isReturnedWithThem_andWithoutAnItemOnceInABlock(boolean callerBlocks, String url) {
            HttpGraphQlTester owner = authenticatedTester(USER_ID + "-owner-again-" + callerBlocks);
            HttpGraphQlTester adder = authenticatedTester(USER_ID + "-adder-again-" + callerBlocks);
            provisionUser(adder);
            Long adderId = getCurrentUserId(adder);
            String gameId = createTennisSinglesGameAndGetId(owner);
            startGame(owner, gameId);
            addIndividualParticipant(owner, gameId, adderId);
            String first = addGameMediaLinkAndGetId(adder, gameId, url);
            HttpGraphQlTester someoneElse = authenticatedTester(USER_ID + "-someone-else-" + callerBlocks);
            provisionUser(someoneElse);
            block(owner, getCurrentUserId(someoneElse));
            assertThat(answer(owner, ADD_LINK_AND_READ_IT, gameId, url))
                    .containsEntry(TYPE, "AddGameMediaLinkResponse")
                    .containsEntry("gameMedia", Map.of("id", first, "addedBy", Map.of("id", adderId.toString())));
            if (callerBlocks) {
                block(owner, adderId);
            } else {
                block(adder, getCurrentUserId(owner));
            }

            assertThat(answer(owner, ADD_LINK_AND_READ_IT, gameId, url))
                    .containsEntry(TYPE, "AddGameMediaLinkResponse")
                    .containsEntry("gameMedia", null);

            assertThat(savedMedia(gameId)).containsExactly(Long.valueOf(first));
            owner.document("query { game(id: %s) { media(first: 10) { edges { node { id } } } } }".formatted(gameId))
                    .execute()
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        private void block(HttpGraphQlTester tester, Long userId) {
            tester.document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(userId))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(userId));
        }
    }

    @Nested
    class GameStatusCheck {

        private static final String USER_ID = "integ-gm-status";

        @Test
        void addGameMediaLink_onScheduledGame_isRefused() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-sched");

            String gameId = createBasketballGameAndGetId(tester);

            assertThat(answer(tester, ADD_LINK, gameId, YOUTUBE_URL)).isEqualTo(REFUSED);
            assertThat(savedMedia(gameId)).isEmpty();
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
