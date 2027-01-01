package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.service.GameReminders;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class GamesInAGroupIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String GROUP_NAME = "Tuesday Hoops";
    private static final String STRANGER_SUB = "in-group-stranger";
    private static final String MEMBER_SUB = "in-group-member";
    private static final Duration IN_A_WEEK = Duration.ofDays(7);
    private static final long NO_SUCH_GROUP = 999_999_999L;
    private static final String CHANGED = "UpdateGameResponse";
    private static final String REFUSED = "RefusedError";

    @Autowired
    private GameReminders gameReminders;

    private Account admin;
    private Account member;
    private Account otherMember;
    private Account stranger;
    private GroupTestFixtures groups;
    private String groupId;

    @BeforeEach
    void aGroup() {
        admin = account("in-group-admin");
        member = account(MEMBER_SUB);
        otherMember = account("in-group-other-member");
        stranger = account(STRANGER_SUB);
        groups = new GroupTestFixtures(admin.tester());
        groupId = groups.createGroup(GROUP_NAME);
        groups.addMember(groupId, member.tester(), member.id());
        groups.addMember(groupId, otherMember.tester(), otherMember.id());
    }

    private enum Reader {
        MEMBER,
        FORMER_MEMBER,
        PLAYER_OUTSIDE_THE_GROUP,
        FOLLOWER,
        STRANGER,
        VISITOR,
        HOLDER_OF_THE_LINK
    }

    private static final Set<Reader> EVERYBODY = EnumSet.allOf(Reader.class);
    private static final Set<Reader> THE_GAMES_PEOPLE = EnumSet.of(Reader.PLAYER_OUTSIDE_THE_GROUP);

    @Test
    void aMemberPlansAGame_forTheGroupOnly_andMembersAnswerItWithoutAnInvitation() {
        String gameId = planned(member, "places: 1");

        assertThat(visibilityOf(member, gameId)).isEqualTo("PRIVATE");
        assertThat(groupNameOf(otherMember, gameId)).isEqualTo(GROUP_NAME);
        assertThat(answersOf(gameId))
                .as("whoever plans it is asked like the others")
                .isEmpty();
        assertThat(idsInTheGroup(otherMember)).containsExactly(gameId);
        assertThat(canRead(stranger, gameId, null)).isFalse();

        change(otherMember, sayIn(gameId));
        change(member, sayIn(gameId));

        assertThat(answersOf(gameId))
                .containsExactlyInAnyOrderEntriesOf(Map.of(otherMember.id(), "IN", member.id(), "WAITING"));
        assertRefused(stranger, sayIn(gameId));
    }

    @Test
    void aRetryOfPlanning_givesTheSameGame_alsoAfterLeaving() {
        String call = plan(groupId, "visibility: PRIVATE");
        String gameId = createdGame(member, call);
        change(member, MemberTestFixtures.leave("groupId", groupId));

        assertThat(createdGame(member, call)).isEqualTo(gameId);
        assertThat(gamesStored()).isOne();
    }

    @Test
    void aMemberAddsAPlayedGame_andEverybodyInTheGroupSeesIt() {
        String gameId = added(member, GameVisibility.PRIVATE);

        assertThat(groupNameOf(otherMember, gameId)).isEqualTo(GROUP_NAME);
        assertThat(idsInTheGroup(otherMember)).containsExactly(gameId);
        assertThat(canRead(stranger, gameId, null)).isFalse();
    }

    @Test
    void theGuardsOfAPlayedGame_andTheLimitOfAnHour_holdInAGroup() {
        String gameId = added(member, GameVisibility.PRIVATE);
        assertRefused(member, "updateGame(input: { id: %s, localStart: \"2026-01-01T10:00\" })".formatted(gameId));
        assertThat(mutationTypename(admin, chooseWhoSeesIt(gameId, "PUBLIC"))).isEqualTo("InputError");
        change(admin, chooseWhoSeesIt(gameId, "LINK"));

        for (int game = 1; game < 20; game++) {
            added(member, GameVisibility.PRIVATE);
        }

        assertThat(add(member, groupId, GameVisibility.PRIVATE)).containsEntry("__typename", "RateLimitedError");
        assertThat(gamesStored()).isEqualTo(20);
    }

    @Test
    void onlyAnAdmin_opensAGameOfTheGroupToOthers_whilePlanningOrAddingIt() {
        for (String visibility : List.of("PUBLIC", "LINK")) {
            assertRefused(member, plan(groupId, "visibility: " + visibility));
        }
        assertThat(add(member, groupId, GameVisibility.LINK)).containsEntry("__typename", REFUSED);
        assertThat(gamesStored()).isZero();

        assertThat(visibilityOf(member, planned(admin, "visibility: PUBLIC"))).isEqualTo("PUBLIC");
        assertThat(visibilityOf(member, planned(admin, "visibility: LINK"))).isEqualTo("LINK");
        assertThat(visibilityOf(member, added(admin, GameVisibility.LINK))).isEqualTo("LINK");
        assertThat(mutationTypename(admin, plan(groupId, "visibility: PROTECTED")))
                .isEqualTo("InputError");
    }

    @Test
    void aGroupSomebodyMayNotUse_isAnsweredLikeOneThatDoesNotExist_whateverTheReason() {
        List<String> notTheirs = groupsTheMemberMayNotUse();
        String own = pickupGame(member, "PUBLIC");
        int before = gamesStored();

        for (String id : notTheirs) {
            assertThat(refusalWithoutReference(member, plan(id, "")))
                    .containsEntry("__typename", REFUSED)
                    .isEqualTo(refusalWithoutReference(member, plan(String.valueOf(NO_SUCH_GROUP), "")));
            assertThat(refusedToAdd(id)).isEqualTo(refusedToAdd(String.valueOf(NO_SUCH_GROUP)));
            assertThat(refusalWithoutReference(member, moveInto(own, id)))
                    .containsEntry("__typename", REFUSED)
                    .isEqualTo(refusalWithoutReference(member, moveInto(own, String.valueOf(NO_SUCH_GROUP))));
        }

        assertThat(gamesStored()).isEqualTo(before);
        assertThat(groupIdOf(own)).isNull();
    }

    private List<String> groupsTheMemberMayNotUse() {
        String hidden = groups.createGroup("Hidden");
        String left = groups.createGroup("Left");
        groups.addMember(left, member.tester(), member.id());
        change(member, MemberTestFixtures.leave("groupId", left));
        String archived = groups.createGroup("Archived");
        groups.addMember(archived, member.tester(), member.id());
        change(admin, "archiveGroup(groupId: %s)".formatted(archived));
        LeagueTestFixtures leagues = new LeagueTestFixtures(member.tester());
        String organization = leagues.createOrganization("An organization");
        return List.of(hidden, left, archived, organization, leagues.createLeague(organization, "A league", "PUBLIC"));
    }

    private Map<String, Object> refusedToAdd(String id) {
        Map<String, Object> answer = refusalWithoutReference(member, "logGame(input: %s)".formatted(playedIn(id)));
        assertThat(answer).containsEntry("__typename", REFUSED);
        return answer;
    }

    @ParameterizedTest
    @EnumSource(GameVisibility.class)
    void whoCanOpenAGame_beforeAndAfterItsMoves(GameVisibility chosen) {
        Account player = account("in-group-player");
        Map<Reader, Account> readers = readers(player);
        String gameId = pickupGame(member, "PUBLIC");
        change(player, sayIn(gameId));
        change(member, chooseWhoSeesIt(gameId, chosen.name()));
        String link = linkOf(member, gameId);

        assertThat(opened(readers, gameId, link)).as("before").isEqualTo(opensOutside(chosen));

        change(member, moveInto(gameId, groupId));

        GameVisibility inTheGroup = chosen == GameVisibility.PROTECTED ? GameVisibility.PRIVATE : chosen;
        Set<Reader> withTheMembers = EnumSet.copyOf(opensOutside(inTheGroup));
        withTheMembers.add(Reader.MEMBER);
        assertThat(visibilityOf(member, gameId)).isEqualTo(inTheGroup.name());
        assertThat(sameLink(link, linkOf(member, gameId))).isTrue();
        assertThat(opened(readers, gameId, link)).as("in the group").isEqualTo(withTheMembers);
        for (Reader reader : withTheMembers) {
            Map<String, Object> game = gameFor(readers.get(reader), gameId, link);
            assertThat(game).as(reader.name()).containsEntry("belongsTo", "GROUP");
            assertThat(game.get("group") != null)
                    .as("%s sees which group", reader)
                    .isEqualTo(reader == Reader.MEMBER);
        }

        change(admin, takeOut(gameId));

        assertThat(visibilityOf(member, gameId)).isEqualTo(inTheGroup.name());
        assertThat(sameLink(link, linkOf(member, gameId))).isTrue();
        assertThat(opened(readers, gameId, link)).as("taken out").isEqualTo(opensOutside(inTheGroup));
        assertThat(gameFor(player, gameId, null)).containsEntry("belongsTo", "NOTHING");
    }

    private static Set<Reader> opensOutside(GameVisibility visibility) {
        return switch (visibility) {
            case PUBLIC, PROTECTED -> EVERYBODY;
            case LINK -> EnumSet.of(Reader.PLAYER_OUTSIDE_THE_GROUP, Reader.HOLDER_OF_THE_LINK);
            case PRIVATE -> THE_GAMES_PEOPLE;
        };
    }

    private Map<Reader, Account> readers(Account player) {
        Account former = account("in-group-former");
        groups.addMember(groupId, former.tester(), former.id());
        groups.removeMember(groupId, former.id());
        Account follower = account("in-group-follower");
        followUser(follower.tester(), member.id());
        Map<Reader, Account> readers = new EnumMap<>(Reader.class);
        readers.put(Reader.MEMBER, otherMember);
        readers.put(Reader.FORMER_MEMBER, former);
        readers.put(Reader.PLAYER_OUTSIDE_THE_GROUP, player);
        readers.put(Reader.FOLLOWER, follower);
        readers.put(Reader.STRANGER, stranger);
        readers.put(Reader.HOLDER_OF_THE_LINK, stranger);
        return readers;
    }

    private Set<Reader> opened(Map<Reader, Account> readers, String gameId, String link) {
        return EVERYBODY.stream()
                .filter(reader ->
                        canRead(readers.get(reader), gameId, reader == Reader.HOLDER_OF_THE_LINK ? link : null))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Reader.class)));
    }

    @Test
    void movingInAndOut_isOnlyForWhoMayDoIt() {
        Account editor = account("in-group-editor");
        String gameId = pickupGame(member, "PUBLIC");
        change(member, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, editor.id()));
        groups.addMember(groupId, editor.tester(), editor.id());

        for (Account notTheOwner : List.of(editor, otherMember, admin, stranger)) {
            assertRefused(notTheOwner, moveInto(gameId, groupId));
        }
        assertThat(groupIdOf(gameId)).isNull();
        assertThat(mutationTypename(member, takeOut(gameId)))
                .as("it is in no group already")
                .isEqualTo(CHANGED);
        change(member, moveInto(gameId, groupId));
        assertThat(mutationTypename(member, moveInto(gameId, groupId)))
                .as("it is there already")
                .isEqualTo(CHANGED);

        for (Account notAnAdmin : List.of(member, editor, otherMember, stranger)) {
            assertRefused(notAnAdmin, takeOut(gameId));
        }
        assertRefused(admin, moveInto(gameId, groups.createGroup("Another one")));
        assertThat(groupIdOf(gameId)).isEqualTo(Long.valueOf(groupId));
        change(admin, takeOut(gameId));
        assertThat(groupIdOf(gameId)).isNull();
    }

    @Test
    void theGamesPeopleStayWithIt_andWhoRunsItFollowsWhatItBelongsTo() {
        Account player = account("in-group-player");
        String gameId = pickupGame(member, "PUBLIC");
        change(player, sayIn(gameId));
        Map<Long, String> answers = answersOf(gameId);
        assertThat(runs(member, gameId)).isTrue();

        change(member, moveInto(gameId, groupId));

        assertThat(runs(member, gameId)).isTrue();
        assertThat(runs(admin, gameId)).isTrue();
        assertThat(runs(otherMember, gameId)).isFalse();
        assertRefused(member, chooseWhoSeesIt(gameId, "PRIVATE"));
        assertThat(answersOf(gameId)).isEqualTo(answers);

        change(member, MemberTestFixtures.leave("groupId", groupId));
        assertThat(runs(member, gameId)).isFalse();

        change(admin, takeOut(gameId));

        assertThat(runs(member, gameId)).isTrue();
        assertThat(runs(admin, gameId)).isFalse();
        change(member, chooseWhoSeesIt(gameId, "PRIVATE"));
        assertThat(answersOf(gameId)).containsEntry(player.id(), "IN");
    }

    @Test
    void aMemberWhoCannotCome_losesTheGameWithTheGroup_andOneWhoIsInKeepsIt() {
        Account outsider = account("in-group-outsider");
        String gameId = pickupGame(member, "PUBLIC");
        change(outsider, sayIn(gameId));
        change(outsider, sayCannot(gameId));
        change(member, moveInto(gameId, groupId));
        change(admin, chooseWhoSeesIt(gameId, "PRIVATE"));
        change(otherMember, sayCannot(gameId));
        change(admin, sayIn(gameId));

        change(admin, takeOut(gameId));

        assertThat(canRead(otherMember, gameId, null)).isFalse();
        assertRefused(otherMember, sayIn(gameId));
        assertThat(canRead(admin, gameId, null)).isTrue();
        assertThat(answersOf(gameId))
                .containsExactlyInAnyOrderEntriesOf(Map.of(member.id(), "IN", admin.id(), "IN", outsider.id(), "OUT"));
    }

    @Test
    void aMemberInvitedInPerson_whoCannotCome_stillOpensTheGameWithoutTheGroup_andMayChangeTheirMind() {
        String gameId = pickupGame(member, "PRIVATE");
        change(member, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, otherMember.id()));
        change(member, moveInto(gameId, groupId));
        change(otherMember, sayCannot(gameId));

        change(admin, takeOut(gameId));

        assertThat(canRead(otherMember, gameId, null)).isTrue();
        change(otherMember, sayIn(gameId));
        assertThat(answersOf(gameId)).containsEntry(otherMember.id(), "IN");
    }

    @Test
    void aGameNobodyOwns_isNotTakenOut_untilItHasAnOwner() {
        String gameId = pickupGame(member, "PUBLIC");
        change(member, moveInto(gameId, groupId));
        jdbcTemplate.update("DELETE FROM game_member WHERE game_id = ?", Long.valueOf(gameId));

        assertRefused(admin, takeOut(gameId));

        change(admin, "transferGameOwnership(input: { gameId: %s, userId: %d })".formatted(gameId, otherMember.id()));
        change(admin, takeOut(gameId));
        assertThat(runs(otherMember, gameId)).isTrue();
    }

    @Test
    void aWeeklyGame_andALeaguesGame_neverMove() {
        String weekly = groups.firstGameOwnedBy(admin.id(), groups.createSeriesOfOneGame(groupId));
        assertRefused(admin, takeOut(weekly));
        assertRefused(admin, moveInto(weekly, groups.createGroup("Another one")));
        assertThat(groupIdOf(weekly)).isEqualTo(Long.valueOf(groupId));

        LeagueTestFixtures leagues = new LeagueTestFixtures(admin.tester());
        String league = leagues.createLeague(leagues.createOrganization("Org"), "League", "PUBLIC");
        String season = leagues.createSeason(league);
        String ofTheLeague = leagues.scheduleGame(
                season, leagues.createTeam(season, "Home"), leagues.createTeam(season, "Away"), "PUBLIC");
        assertRefused(admin, moveInto(ofTheLeague, groupId));
        assertThat(groupIdOf(ofTheLeague)).isNull();
    }

    @Test
    void aCancelledGame_staysWhereItIs() {
        String gameId = pickupGame(member, "PUBLIC");
        change(member, "cancelGame(input: { gameId: %s })".formatted(gameId));

        assertRefused(member, moveInto(gameId, groupId));
    }

    @Test
    void aPlayedGame_movesToo_withItsLink() {
        String gameId = loggedForTheLink(member, TENNIS_SINGLES, me(), guest("Dave"));
        String link = linkOf(member, gameId);

        change(member, moveInto(gameId, groupId));

        assertThat(canRead(otherMember, gameId, null)).isTrue();
        assertThat(canRead(stranger, gameId, link)).isTrue();
        change(admin, takeOut(gameId));
        assertThat(canRead(otherMember, gameId, null)).isFalse();
        assertThat(canRead(stranger, gameId, link)).isTrue();
    }

    @Test
    void anOpenPage_showsTheMove_andEndsForWhoMayNotSeeTheGameAnyMore() {
        String gameId = pickupGame(member, "PROTECTED");
        try (GameEventFeed ofAStranger = GameEventFeed.listening(authenticatedWsTester(STRANGER_SUB), gameId, "");
                GameEventFeed ofAMember = GameEventFeed.listening(
                        authenticatedWsTester(MEMBER_SUB),
                        gameId,
                        "... on GameChangedEvent { game { belongsTo visibility } }")) {
            change(member, moveInto(gameId, groupId));

            assertThat(GameEventFeed.classificationOf(ofAStranger.failureAfterEvents()))
                    .isEqualTo("FORBIDDEN");
            assertThat(map(ofAMember.next().get("game")))
                    .containsEntry("belongsTo", "GROUP")
                    .containsEntry("visibility", "PRIVATE");
        }

        try (GameEventFeed ofAnotherMember =
                GameEventFeed.listening(authenticatedWsTester("in-group-other-member"), gameId, "")) {
            change(admin, takeOut(gameId));

            assertThat(GameEventFeed.classificationOf(ofAnotherMember.failureAfterEvents()))
                    .isEqualTo("FORBIDDEN");
        }
    }

    @Test
    void aMove_tellsNobody_andNobodyIsAskedTwice() {
        Instant twoDaysBefore = Instant.now().plus(IN_A_WEEK).minus(Duration.ofDays(2));
        String gameId = pickupGame(member, "PUBLIC");
        change(member, moveInto(gameId, groupId));
        assertThat(everythingTold()).isEmpty();

        gameReminders.askAndRemind(Long.valueOf(gameId), twoDaysBefore);
        List<Long> asked = toldWith("GAME_QUESTION");
        assertThat(asked).contains(otherMember.id()).doesNotContain(member.id(), stranger.id());

        change(admin, takeOut(gameId));
        change(member, moveInto(gameId, groupId));
        gameReminders.askAndRemind(Long.valueOf(gameId), twoDaysBefore);

        assertThat(toldWith("GAME_QUESTION")).isEqualTo(asked);

        change(admin, takeOut(gameId));
        gameReminders.askAndRemind(Long.valueOf(gameId), twoDaysBefore.plus(Duration.ofDays(1)));

        assertThat(toldWith("GAME_REMINDER")).containsExactly(member.id());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aGameWhoseOwnerIsInABlockWithAMember_staysInTheMembersLists_untilTheyLeaveTheGroup(boolean blockedByTheOwner) {
        String hall = venue("Beach Hall", 34.05, -118.24);
        String atTheHall = "visibility: PUBLIC, place: { venueId: %s }".formatted(hall);
        String notAnswered = planned(admin, atTheHall);
        String askedAgain = planned(admin, atTheHall);
        change(otherMember, sayIn(askedAgain));
        change(
                admin,
                "updateGame(input: { id: %s, localStart: \"%s\" })"
                        .formatted(askedAgain, LocalDate.now(ZoneOffset.UTC).plusDays(10) + "T18:00"));
        change(admin, sayIn(notAnswered));
        pickupGame(admin, "PUBLIC");
        new GroupTestFixtures(stranger.tester()).createGroup("Another one");

        if (blockedByTheOwner) {
            block(admin, otherMember);
            block(admin, stranger);
        } else {
            block(otherMember, admin);
            block(stranger, admin);
        }

        assertThat(listed(otherMember, "notAnsweredByMe: true")).containsExactlyInAnyOrder(notAnswered, askedAgain);
        assertThat(listed(otherMember, "myGames: true")).containsExactlyInAnyOrder(notAnswered, askedAgain);
        assertThat(listed(otherMember, "")).containsExactlyInAnyOrder(notAnswered, askedAgain);
        assertThat(sportsAt(hall, otherMember)).containsExactly("BASKETBALL");
        assertThat(listed(stranger, "")).isEmpty();
        assertThat(sportsAt(hall, stranger)).isEmpty();

        change(otherMember, MemberTestFixtures.leave("groupId", groupId));

        assertThat(canRead(otherMember, notAnswered, null)).isTrue();
        assertThat(listed(otherMember, "notAnsweredByMe: true")).isEmpty();
        assertThat(listed(otherMember, "myGames: true")).isEmpty();
        assertThat(listed(otherMember, "")).isEmpty();
        assertThat(sportsAt(hall, otherMember)).isEmpty();
    }

    @Test
    void aGameInAMembersList_showsOfAnOwnerInABlock_whatTheGameItselfShows() {
        String gameId = planned(admin, "");
        change(admin, sayIn(gameId));
        block(otherMember, admin);
        String selection = "id answers { withoutSide { id person { name user { id } } } } "
                + "members(first: 5) { edges { node { role user { id } } } }";

        Map<String, Object> row =
                rows(otherMember, "notAnsweredByMe: true", selection).getFirst();

        assertThat(row).isEqualTo(field(body(otherMember, RosterQueries.ofGame(gameId, selection)), "game"));
        assertThat(listOf(map(row.get("answers")).get("withoutSide")))
                .singleElement()
                .satisfies(athlete ->
                        assertThat(isNameless(map(athlete.get("person")))).isTrue());
    }

    private static List<String> listed(Account reader, String filter) {
        return rows(reader, filter, "id").stream()
                .map(game -> (String) game.get("id"))
                .toList();
    }

    private static List<Map<String, Object>> rows(Account reader, String filter, String selection) {
        Map<String, Object> games = field(
                body(
                        reader,
                        "{ games(input: { %s }, first: 10) { edges { node { %s } } } }".formatted(filter, selection)),
                "games");
        return listOf(games.get("edges")).stream()
                .map(edge -> map(edge.get("node")))
                .toList();
    }

    private static List<Object> sportsAt(String venueId, Account reader) {
        Map<String, Object> venue = field(body(reader, "{ venue(id: %s) { sports } }".formatted(venueId)), "venue");
        return List.copyOf((List<?>) venue.get("sports"));
    }

    @Test
    void theGamesOfAGroup_costTheSame_howeverManyItHas() {
        planned(member, "");
        added(member, GameVisibility.PRIVATE);
        long forTwo = statementsToListTheGroupsGames(2);

        planned(otherMember, "");
        added(otherMember, GameVisibility.PRIVATE);

        assertThat(statementsToListTheGroupsGames(4)).isEqualTo(forTwo);
    }

    private long statementsToListTheGroupsGames(int expected) {
        return StatementCounter.preparedStatements(() -> assertThat(idsInTheGroup(admin, "belongsTo group { name }"))
                        .hasSize(expected))
                .count();
    }

    private String planned(Account maker, String extra) {
        return createdGame(maker, plan(groupId, extra));
    }

    private static String plan(String groupId, String extra) {
        String open = createGame(BASKETBALL, "PUBLIC", IN_A_WEEK, null);
        return open.replace("visibility: PUBLIC, places: null", "groupId: %s, %s".formatted(groupId, extra));
    }

    private static String pickupGame(Account owner, String visibility) {
        return createdGame(owner, createGame(BASKETBALL, visibility, IN_A_WEEK, null));
    }

    private String added(Account logger, GameVisibility visibility) {
        return loggedGameId(add(logger, groupId, visibility));
    }

    private Map<String, Object> add(Account logger, String groupId, GameVisibility visibility) {
        return logGameRaw(logger, played(logger, groupId, visibility));
    }

    private String playedIn(String groupId) {
        return played(member, groupId, GameVisibility.PRIVATE);
    }

    private static String played(Account logger, String groupId, GameVisibility visibility) {
        return input(
                UUID.randomUUID(),
                visibility,
                TENNIS_SINGLES,
                yesterdayInChicago(),
                side(logger, me(), null),
                side(logger, guest("Dave"), null),
                "groupId: " + groupId);
    }

    private static String moveInto(String gameId, String groupId) {
        return "updateGame(input: { id: %s, groupId: %s })".formatted(gameId, groupId);
    }

    private static String takeOut(String gameId) {
        return moveInto(gameId, "null");
    }

    private static String chooseWhoSeesIt(String gameId, String visibility) {
        return "updateGame(input: { id: %s, visibility: %s })".formatted(gameId, visibility);
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private static boolean runs(Account person, String gameId) {
        Map<String, Object> data = map(body(person, "{ game(id: %s) { can(action: UPDATE) } }".formatted(gameId))
                .get("data"));
        return data != null
                && data.get("game") != null
                && (boolean) map(data.get("game")).get("can");
    }

    private boolean canRead(Account reader, String gameId, String token) {
        return gameFor(reader, gameId, token) != null;
    }

    private Map<String, Object> gameFor(Account reader, String gameId, String token) {
        Map<String, Object> data = map((reader == null ? graphQlTester : reader.tester())
                .document(
                        "query($token: String) { game(id: %s, token: $token) { belongsTo visibility group { name } } }"
                                .formatted(gameId))
                .variable("token", token)
                .execute()
                .returnResponse()
                .toMap()
                .get("data"));
        return data == null ? null : map(data.get("game"));
    }

    private String visibilityOf(Account reader, String gameId) {
        return (String) gameFor(reader, gameId, null).get("visibility");
    }

    private String groupNameOf(Account reader, String gameId) {
        return (String) map(gameFor(reader, gameId, null).get("group")).get("name");
    }

    private static String linkOf(Account reader, String gameId) {
        return (String) field(body(reader, "{ game(id: %s) { shareToken } }".formatted(gameId)), "game")
                .get("shareToken");
    }

    private static boolean sameLink(String one, String other) {
        return one == null ? other == null : one.equals(other);
    }

    private List<String> idsInTheGroup(Account reader) {
        return idsInTheGroup(reader, "");
    }

    private List<String> idsInTheGroup(Account reader, String selection) {
        Map<String, Object> group = field(
                body(
                        reader,
                        "{ group(id: %s) { games(first: 50) { edges { node { id %s } } } } }"
                                .formatted(groupId, selection)),
                "group");
        List<String> ids = new ArrayList<>();
        listOf(map(group.get("games")).get("edges"))
                .forEach(edge -> ids.add((String) map(edge.get("node")).get("id")));
        return ids;
    }

    private Long groupIdOf(String gameId) {
        return jdbcTemplate.queryForObject("SELECT group_id FROM game WHERE id = ?", Long.class, Long.valueOf(gameId));
    }

    private int gamesStored() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM game", Integer.class);
    }

    private List<String> everythingTold() {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForList("SELECT template FROM notification WHERE template LIKE 'GAME%'", String.class);
    }
}
