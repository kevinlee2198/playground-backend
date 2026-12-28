package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.core.Disposable;

class GameChangedEventIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER_SUB = "game-updated-owner";
    private static final String GUEST_SUB = "game-updated-guest";
    private static final String BYSTANDER_SUB = "game-updated-bystander";
    private static final String MEMBER_IDS = "members(first: 10) { edges { node { user { id } } } }";
    private static final String VIDEO_URL = "https://www.youtube.com/watch?v=updated";
    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);

    @MockitoBean
    private UrlResolutionService urlResolutionService;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester guest;
    private Long guestId;

    @BeforeEach
    void setUp() {
        owner = provisionedTester(OWNER_SUB);
        guest = provisionedTester(GUEST_SUB);
        guestId = getCurrentUserId(guest);
    }

    @Test
    void newDescription_isPushed_andTheSameDescriptionAgainIsNot() throws InterruptedException {
        String gameId = createPublicBasketballGameAndGetId(owner);

        try (Watcher watcher = watch(OWNER_SUB, gameId, "description")) {
            describe(gameId, "Bring water");
            watcher.nextUpdate(1)
                    .path("gameEvents.game.description")
                    .entity(String.class)
                    .isEqualTo("Bring water");

            describe(gameId, "Bring water");
            describe(gameId, "Bring two balls");
            watcher.nextUpdate(2)
                    .path("gameEvents.game.description")
                    .entity(String.class)
                    .isEqualTo("Bring two balls");
        }
    }

    @Test
    void anotherCourtAtTheSamePlace_isPushed_andTheSameCourtAgainIsNot() throws InterruptedException {
        String gameId = createPublicBasketballGameAndGetId(owner);
        update(gameId, "place: { own: { name: \"A park\" } }, court: \"Court 3\"");

        try (Watcher watcher = watch(OWNER_SUB, gameId, "court place { name }")) {
            update(gameId, "court: \"Court 4\"");
            GraphQlTester.Response moved = watcher.nextUpdate(2);
            moved.path("gameEvents.game.court").entity(String.class).isEqualTo("Court 4");
            moved.path("gameEvents.game.place.name").entity(String.class).isEqualTo("A park");

            update(gameId, "court: \"Court 4\"");
            update(gameId, "court: null");
            watcher.nextUpdate(3).path("gameEvents.game.court").valueIsNull();
        }
    }

    @Test
    void addedAndRemovedEditor_arePushed() throws InterruptedException {
        String gameId = createPublicBasketballGameAndGetId(owner);

        try (Watcher watcher = watch(OWNER_SUB, gameId, MEMBER_IDS)) {
            addEditor(gameId, guestId);
            assertThat(memberIds(watcher.nextUpdate(1))).hasSize(2).contains(guestId);

            mutate(owner, "removeGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, guestId));
            assertThat(memberIds(watcher.nextUpdate(2))).hasSize(1).doesNotContain(guestId);
        }
    }

    @Test
    void twoManagerChangesAtOnce_bothSurvive_andEachIsPushedWithItsOwnRevision() throws Exception {
        String gameId = createPublicBasketballGameAndGetId(owner);
        Long secondEditorId = getCurrentUserId(provisionedTester(BYSTANDER_SUB));

        try (Watcher watcher = watch(OWNER_SUB, gameId, MEMBER_IDS);
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbc, Long.valueOf(gameId))) {
            List<String> answers =
                    gate.runInQueueOrder(() -> addEditor(gameId, guestId), () -> addEditor(gameId, secondEditorId));

            assertThat(answers).containsOnly("AddGameEditorResponse");
            GraphQlTester.Response first = watcher.next("GameChangedEvent");
            GraphQlTester.Response second = watcher.next("GameChangedEvent");
            assertThat(revisionIn(first)).isBetween(1L, 2L);
            assertThat(memberIds(first)).containsAnyOf(guestId, secondEditorId);
            assertThat(revisionIn(second)).isEqualTo(2);
            assertThat(memberIds(second)).hasSize(3).contains(guestId, secondEditorId);
        }
    }

    @Test
    void addedAndDeletedVideo_arePushed() throws InterruptedException {
        when(urlResolutionService.resolve(VIDEO_URL))
                .thenReturn(new UrlResolutionResult(
                        MediaType.VIDEO, MediaSource.YOUTUBE, VIDEO_URL, null, null, null, null));
        String gameId = createPublicBasketballGameAndGetId(owner);
        mutate(owner, "startGame(input: { id: %s })".formatted(gameId));
        long before = revisionOf(gameId);

        try (Watcher watcher = watch(OWNER_SUB, gameId, "media(first: 10) { edges { node { id __typename } } }")) {
            String mediaId = addVideo(gameId);
            assertThat(mediaTypes(watcher.nextUpdate(before + 1))).containsExactly("VideoMedia");

            assertThat(mutate(owner, "deleteGameMedia(input: { id: %s })".formatted(mediaId)))
                    .isEqualTo("DeleteGameMediaResponse");
            assertThat(mediaTypes(watcher.nextUpdate(before + 2))).isEmpty();
        }
    }

    @Test
    void invitation_isPushed_andOnlyTheInviteeAndTheManagersSeeIt() throws InterruptedException {
        provisionedTester(BYSTANDER_SUB);
        String gameId = createPublicBasketballGameAndGetId(owner);
        String selection = "viewerInvitation { id status } invitations(first: 10) { edges { node { id status } } }";

        try (Watcher manager = watch(OWNER_SUB, gameId, selection);
                Watcher invitee = watch(GUEST_SUB, gameId, selection);
                Watcher bystander = watch(BYSTANDER_SUB, gameId, selection)) {
            String invitationId = sendInvitation(gameId);

            assertThat(invitationStatuses(manager.nextUpdate(1))).containsExactly("PENDING");
            GraphQlTester.Response seenByInvitee = invitee.nextUpdate(1);
            seenByInvitee
                    .path("gameEvents.game.viewerInvitation.id")
                    .entity(String.class)
                    .isEqualTo(invitationId);
            assertThat(invitationStatuses(seenByInvitee)).isEmpty();
            assertSeesNoInvitation(bystander.nextUpdate(1));

            mutate(guest, "acceptGameInvitation(input: { invitationId: %s })".formatted(invitationId));

            assertThat(invitationStatuses(manager.nextUpdate(2))).containsExactly("ACCEPTED");
            invitee.nextUpdate(2)
                    .path("gameEvents.game.viewerInvitation.status")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
            assertSeesNoInvitation(bystander.nextUpdate(2));
        }
    }

    @Test
    void deletedSeason_isPushedToItsGames() throws InterruptedException {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner);
        String leagueId = leagues.createLeague(leagues.createOrganization("Updated Org"), "Updated League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String gameId = leagues.scheduleGame(
                leagueId,
                seasonId,
                leagues.createTeam(seasonId, "Updated Home"),
                leagues.createTeam(seasonId, "Updated Away"),
                "PUBLIC");
        long before = revisionOf(gameId);

        try (Watcher watcher = watch(OWNER_SUB, gameId, "season { id }")) {
            assertThat(mutate(owner, "deleteSeason(seasonId: %s)".formatted(seasonId)))
                    .isEqualTo("DeleteSeasonResponse");

            watcher.nextUpdate(before + 1).path("gameEvents.game.season").valueIsNull();
        }
    }

    private static void assertSeesNoInvitation(GraphQlTester.Response push) {
        push.path("gameEvents.game.viewerInvitation").valueIsNull();
        assertThat(invitationStatuses(push)).isEmpty();
    }

    private static List<String> invitationStatuses(GraphQlTester.Response push) {
        return push.path("gameEvents.game.invitations.edges[*].node.status")
                .entityList(String.class)
                .get();
    }

    private static List<Long> memberIds(GraphQlTester.Response push) {
        return push.path("gameEvents.game.members.edges[*].node.user.id")
                .entityList(Long.class)
                .get();
    }

    private static List<String> mediaTypes(GraphQlTester.Response push) {
        return push.path("gameEvents.game.media.edges[*].node.__typename")
                .entityList(String.class)
                .get();
    }

    private static long revisionIn(GraphQlTester.Response push) {
        return push.path("gameEvents.game.revision").entity(Long.class).get();
    }

    private void describe(String gameId, String description) {
        update(gameId, "description: \"%s\"".formatted(description));
    }

    private void update(String gameId, String change) {
        assertThat(mutate(owner, "updateGame(input: { id: %s, %s })".formatted(gameId, change)))
                .isEqualTo("UpdateGameResponse");
    }

    private String addEditor(String gameId, Long userId) {
        return mutate(owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, userId));
    }

    private String addVideo(String gameId) {
        return owner.document("""
                        mutation {
                          addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                            ... on AddGameMediaLinkResponse { gameMedia { id } }
                          }
                        }
                        """.formatted(gameId, VIDEO_URL))
                .execute()
                .path("addGameMediaLink.gameMedia.id")
                .entity(String.class)
                .get();
    }

    private String sendInvitation(String gameId) {
        return owner.document("""
                        mutation {
                          sendGameInvitations(input: { gameId: %s, userIds: [%d] }) {
                            ... on SendGameInvitationsResponse { invitations { id } }
                          }
                        }
                        """.formatted(gameId, guestId))
                .execute()
                .path("sendGameInvitations.invitations[0].id")
                .entity(String.class)
                .get();
    }

    private static String mutate(HttpGraphQlTester caller, String mutation) {
        return caller.document("mutation { %s { __typename } }".formatted(mutation))
                .execute()
                .path(mutation.substring(0, mutation.indexOf('(')) + ".__typename")
                .entity(String.class)
                .get();
    }

    private long revisionOf(String gameId) {
        return owner.document("query { game(id: %s) { revision } }".formatted(gameId))
                .execute()
                .path("game.revision")
                .entity(Long.class)
                .get();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private Watcher watch(String keycloakSub, String gameId, String gameSelection) throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester(keycloakSub)
                .document(
                        "subscription { gameEvents(gameId: %s) { __typename ... on GameChangedEvent { game { revision %s } } } }"
                                .formatted(gameId, gameSelection))
                .executeSubscription()
                .toFlux()
                .subscribe(pushes::add);
        Watcher watcher = new Watcher(pushes, subscription);
        watcher.next("GameSubscriptionStartedEvent");
        return watcher;
    }

    private record Watcher(BlockingQueue<GraphQlTester.Response> pushes, Disposable subscription)
            implements AutoCloseable {

        GraphQlTester.Response nextUpdate(long revision) throws InterruptedException {
            GraphQlTester.Response push = next("GameChangedEvent");
            assertThat(revisionIn(push)).isEqualTo(revision);
            return push;
        }

        GraphQlTester.Response next(String typename) throws InterruptedException {
            GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(push).as("subscription push").isNotNull();
            push.path("gameEvents.__typename").entity(String.class).isEqualTo(typename);
            return push;
        }

        @Override
        public void close() {
            subscription.dispose();
        }
    }
}
