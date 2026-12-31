package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReportIntegrationTest extends AbstractReportIntegrationTest {

    private static final long GONE = 999_999_999L;

    private void assertRefusedLikeGone(Account account, String kind, Object id, String more) {
        assertThat(refusalWithoutReference(account, report(kind + ": " + id, more)))
                .isEqualTo(refusalWithoutReference(account, report(kind + ": " + GONE)))
                .containsEntry("__typename", "RefusedError");
        assertThat(reports()).isZero();
        assertThat(cases()).isZero();
    }

    @Nested
    class WhoMayReport {

        @Test
        void aPerson_byWhoSeesThem() {
            assertReported(reporter, report("userId: " + author.id()));

            assertThat(jdbcTemplate.queryForMap("select kind, user_id, responsible_id from report_case"))
                    .containsEntry("kind", "PERSON")
                    .containsEntry("user_id", author.id())
                    .containsEntry("responsible_id", author.id());
        }

        @Test
        void aPerson_inABlockWithTheReporter_isRefusedLikeGone() {
            block(author, reporter);

            assertRefusedLikeGone(reporter, "userId", author.id(), "");
        }

        @Test
        void oneself_isRefusedLikeGone() {
            assertRefusedLikeGone(reporter, "userId", reporter.id(), "");
        }

        @Test
        void aMessage_byWhoIsInTheChat_andNobodyElse() {
            String message = sendText(author, createChat("Friday", reporter), "Hi");

            assertRefusedLikeGone(account("report-stranger"), "chatMessageId", message, "");
            assertReported(reporter, report("chatMessageId: " + message));

            assertThat(jdbcTemplate.queryForMap("select kind, chat_message_id, responsible_id from report_case"))
                    .containsEntry("kind", "CHAT_MESSAGE")
                    .containsEntry("chat_message_id", Long.valueOf(message))
                    .containsEntry("responsible_id", author.id());
        }

        @Test
        void aMessage_ofSomebodyInABlockWithTheReporter() {
            String message = sendText(author, createChat("Friday", reporter), "Hi");
            block(reporter, author);

            assertReported(reporter, report("chatMessageId: " + message));
        }

        @Test
        void onesOwnMessage_isRefusedLikeGone() {
            String message = sendText(reporter, createChat("Friday", reporter), "Hi");

            assertRefusedLikeGone(reporter, "chatMessageId", message, "");
        }

        @Test
        void aDeletedMessage_isRefusedLikeGone() {
            String message = sendText(author, createChat("Friday", reporter), "Hi");
            deleteAsAuthor("deleteChatMessage", message);

            assertRefusedLikeGone(reporter, "chatMessageId", message, "");
        }

        @Test
        void aJoinedLine_isRefusedLikeGone() {
            String chat = createChat("Friday", reporter);
            Account joining = account("report-joining");
            makeMutualFollows(author.tester(), author.id(), joining.tester(), joining.id());
            mutation(
                    author,
                    "addChatRoomMembers(input: { chatRoomId: %s, userIds: [%d] })".formatted(chat, joining.id()),
                    "");
            Long joined = jdbcTemplate.queryForObject(
                    "select max(id) from chat_message where system_message_type = 'MEMBER_JOINED'", Long.class);

            assertRefusedLikeGone(reporter, "chatMessageId", joined, "");
        }

        @Test
        void aPublicGame_byAnybody_alsoItsOwner() {
            String game = startedGame(author, "basketball", "format: FIVE_ON_FIVE");

            assertReported(reporter, report("gameId: " + game));
            assertReported(author, report("gameId: " + game));

            assertThat(jdbcTemplate.queryForMap("select kind, game_id, responsible_id from report_case"))
                    .containsEntry("kind", "GAME")
                    .containsEntry("game_id", Long.valueOf(game))
                    .containsEntry("responsible_id", author.id());
        }

        @Test
        void aPrivateGame_andItsPicture_areRefusedLikeGone_alsoWithTheTokenItHadBefore() {
            String game = loggedGame();
            Upload picture = addPicture(author, game);
            String token = withToken(tokenOf(author, game));
            assertThat(mutationTypename(author, "updateGame(input: { id: %s, visibility: PRIVATE })".formatted(game)))
                    .isEqualTo("UpdateGameResponse");

            assertRefusedLikeGone(reporter, "gameId", game, token);
            assertRefusedLikeGone(reporter, "gameMediaId", picture.id(), token);
        }

        @Test
        void aLoggedGame_onlyWithTheTokenOfItsLink() {
            String game = loggedGame();

            assertRefusedLikeGone(reporter, "gameId", game, "");
            assertRefusedLikeGone(reporter, "gameId", game, withToken("not-the-token"));
            assertReported(reporter, report("gameId: " + game, withToken(tokenOf(author, game))));
        }

        @Test
        void aPictureInALoggedGame_onlyWithTheTokenOfItsLink() {
            String game = loggedGame();
            Upload picture = addPicture(author, game);

            assertRefusedLikeGone(reporter, "gameMediaId", picture.id(), "");
            assertReported(reporter, report("gameMediaId: " + picture.id(), withToken(tokenOf(author, game))));

            assertThat(jdbcTemplate.queryForMap("select kind, game_media_id, responsible_id from report_case"))
                    .containsEntry("kind", "GAME_MEDIA")
                    .containsEntry("game_media_id", Long.valueOf(picture.id()))
                    .containsEntry("responsible_id", author.id());
        }

        @Test
        void aPicture_ofSomebodyInABlockWithTheReporter_isRefusedLikeGone() {
            String game = loggedGame();
            Upload picture = addPicture(author, game);
            block(reporter, author);

            assertRefusedLikeGone(reporter, "gameMediaId", picture.id(), withToken(tokenOf(author, game)));
        }

        @Test
        void onesOwnPicture_isRefusedLikeGone() {
            Upload picture = addPicture(author, loggedGame());

            assertRefusedLikeGone(author, "gameMediaId", picture.id(), "");
        }
    }

    @Nested
    class TheCopy {

        @Test
        void keepsTheFirstText_afterAnEditAndADelete() {
            String message = sendText(author, createChat("Friday", reporter), "First words");
            assertReported(reporter, report("chatMessageId: " + message));

            mutation(
                    author,
                    "updateChatMessage(input: { textMessage: { id: %s, content: \"Other words\" } })"
                            .formatted(message),
                    "");
            deleteAsAuthor("deleteChatMessage", message);

            assertThat(lines())
                    .extracting(line -> line.get("part"), line -> line.get("text"), line -> line.get("author_id"))
                    .containsExactly(tuple("MESSAGE", "First words", author.id()), tuple("CHAT_NAME", "Friday", null));
        }

        @Test
        void ofAMessage_holdsTheFiveBefore_andNoFileOfAPictureAmongThem() {
            String chat = createChat("Friday", reporter);
            sendText(author, chat, "One");
            sendText(author, chat, "Two");
            sendPicture(author, chat, "Three");
            sendText(reporter, chat, "Four");
            sendText(author, chat, "Five");
            sendText(author, chat, "Six");
            String message = sendText(author, chat, "Seven");
            sendText(author, chat, "Eight");

            assertReported(reporter, report("chatMessageId: " + message));

            assertThat(lines())
                    .extracting(line -> line.get("part"), line -> line.get("text"), line -> line.get("author_id"))
                    .containsExactly(
                            tuple("MESSAGE", "Seven", author.id()),
                            tuple("EARLIER_MESSAGE", "Two", author.id()),
                            tuple("EARLIER_MESSAGE", null, author.id()),
                            tuple("EARLIER_MESSAGE", "Three", author.id()),
                            tuple("EARLIER_MESSAGE", "Four", reporter.id()),
                            tuple("EARLIER_MESSAGE", "Five", author.id()),
                            tuple("EARLIER_MESSAGE", "Six", author.id()),
                            tuple("CHAT_NAME", "Friday", null));
            assertThat(lines())
                    .filteredOn(line -> !"CHAT_NAME".equals(line.get("part")))
                    .allSatisfy(line -> assertThat(line.get("written_at")).isNotNull());
            assertThat(onlyFileKey()).isNull();
        }

        @Test
        void ofAMessageInTheChatOfAGroup_namesTheGroup() {
            GroupTestFixtures groups = new GroupTestFixtures(author.tester());
            String group = groups.createGroup("Sunday Runners");
            groups.addMember(group, reporter.tester(), reporter.id());
            awaitEventPublicationsDrained();
            String chat = jdbcTemplate.queryForObject(
                    "select id from chat_room where community_id = ?", String.class, Long.valueOf(group));

            assertReported(reporter, report("chatMessageId: " + sendText(author, chat, "Hi")));

            assertThat(lines())
                    .extracting(line -> line.get("part"), line -> line.get("text"))
                    .containsExactly(tuple("MESSAGE", "Hi"), tuple("CHAT_NAME", "Sunday Runners"));
        }

        @Test
        void ofAMessage_countsNoDeletedMessageAndNoJoinedLineAmongTheFive() {
            String chat = createChat("Friday", reporter);
            for (String text : List.of("One", "Two", "Three")) {
                sendText(author, chat, text);
            }
            deleteAsAuthor("deleteChatMessage", sendText(author, chat, "Slip"));
            Account joining = account("report-joining");
            makeMutualFollows(author.tester(), author.id(), joining.tester(), joining.id());
            assertThat(mutationTypename(
                            author,
                            "addChatRoomMembers(input: { chatRoomId: %s, userIds: [%d] })"
                                    .formatted(chat, joining.id())))
                    .isEqualTo("AddChatRoomMembersResponse");
            for (String text : List.of("Four", "Five")) {
                sendText(author, chat, text);
            }

            assertReported(reporter, report("chatMessageId: " + sendText(author, chat, "Six")));

            assertThat(lines())
                    .extracting(line -> line.get("text"))
                    .containsExactly("Six", "One", "Two", "Three", "Four", "Five", "Friday");
        }

        @Test
        void ofAPictureMessage_holdsItsCaptionAndFile() {
            Upload picture = sendPicture(author, createChat("Friday", reporter), "Look");

            assertReported(reporter, report("chatMessageId: " + picture.id()));

            assertThat(lines()).extracting(line -> line.get("text")).containsExactly(null, "Look", "Friday");
            assertThat(jdbcTemplate.queryForMap("select file_key, file_type from report"))
                    .containsEntry("file_key", picture.key())
                    .containsEntry("file_type", "image/png");
        }

        @Test
        void ofAGame_holdsWhatPeopleTypedIn_andItsPlaceOnlyIfTheReporterIsShownIt() {
            Account teammate = account("report-teammate");
            makeMutualFollows(author.tester(), author.id(), teammate.tester(), teammate.id());
            String game = loggedGameId(logGameRaw(
                    author,
                    input(
                            UUID.randomUUID(),
                            GameVisibility.LINK,
                            BASKETBALL,
                            yesterdayInChicago(),
                            side(author, named("Team Red", me(), player(teammate)), null),
                            side(author, named("Team Blue", guest("Casey")), null),
                            "description: \"Bring water\", place: { own: { name: \"A park\" } }")));

            assertReported(reporter, report("gameId: " + game, withToken(tokenOf(author, game))));
            assertReported(teammate, report("gameId: " + game));

            assertThat(lines())
                    .extracting(line -> line.get("part"), line -> line.get("text"))
                    .containsExactly(
                            tuple("DESCRIPTION", "Bring water"),
                            tuple("TEAM_NAME", "Team Red"),
                            tuple("TEAM_NAME", "Team Blue"),
                            tuple("GUEST_NAME", "Casey"),
                            tuple("DESCRIPTION", "Bring water"),
                            tuple("TEAM_NAME", "Team Red"),
                            tuple("TEAM_NAME", "Team Blue"),
                            tuple("GUEST_NAME", "Casey"),
                            tuple("PLACE_NAME", "A park"));
        }

        @Test
        void ofACancelledGame_holdsItsNote_alsoOnceTheGameIsOnAfterAll() {
            String game = comingGame(author, TENNIS_SINGLES, "PUBLIC", Duration.ofDays(3), 4);
            assertThat(mutationTypename(
                            author,
                            "cancelGame(input: { gameId: %s, note: \"The field is under water\" })".formatted(game)))
                    .isEqualTo("CancelGameResponse");

            assertReported(reporter, report("gameId: " + game));
            assertThat(mutationTypename(author, "resumeGame(input: { gameId: %s })".formatted(game)))
                    .isEqualTo("ResumeGameResponse");

            assertThat(lines())
                    .extracting(line -> line.get("part"), line -> line.get("text"))
                    .containsExactly(tuple("CANCEL_NOTE", "The field is under water"));
        }

        @Test
        void ofALinkInAGame_holdsItsAddress() {
            String game = loggedGame();
            assertThat(mutationTypename(
                            author,
                            "addGameMediaLink(input: { gameId: %s, url: \"https://www.youtube.com/watch?v=dQw4w9WgXcQ\" })"
                                    .formatted(game)))
                    .isEqualTo("AddGameMediaLinkResponse");
            Long link = jdbcTemplate.queryForObject("select id from game_media", Long.class);

            assertReported(reporter, report("gameMediaId: " + link, withToken(tokenOf(author, game))));

            assertThat(lines())
                    .filteredOn(line -> "ADDRESS".equals(line.get("part")))
                    .singleElement()
                    .satisfies(line -> assertThat((String) line.get("text")).contains("dQw4w9WgXcQ"));
            assertThat(onlyFileKey()).isNull();
        }

        @Test
        void ofAPerson_holdsNameBiographyAndPicture() {
            assertThat(mutationTypename(author, "updateUser(input: { displayName: \"Sam\", biography: \"I play\" })"))
                    .isEqualTo("UpdateUserResponse");
            Upload picture = setProfilePicture(author);

            assertReported(reporter, report("userId: " + author.id()));

            assertThat(lines())
                    .extracting(line -> line.get("part"), line -> line.get("text"))
                    .containsExactly(tuple("DISPLAY_NAME", "Sam"), tuple("BIOGRAPHY", "I play"));
            assertThat(onlyFileKey()).isEqualTo(picture.key());
        }

        @Test
        void ofAPrivateProfile_holdsItsBiography_onlyIfTheReporterFollowsThePerson() {
            assertThat(mutationTypename(author, "updateUser(input: { displayName: \"Sam\", biography: \"I play\" })"))
                    .isEqualTo("UpdateUserResponse");
            Account follower = account("report-follower");
            followUser(follower.tester(), author.id());
            assertThat(mutationTypename(author, "updateUserPreferences(input: { profileVisibility: PRIVATE })"))
                    .isEqualTo("UpdateUserPreferencesResponse");

            assertReported(reporter, report("userId: " + author.id()));
            assertReported(follower, report("userId: " + author.id()));

            assertThat(jdbcTemplate.queryForList(
                            "select part from report_line join report on report.id = report_id where reporter_id = ?"
                                    + " order by position",
                            String.class,
                            reporter.id()))
                    .containsExactly("DISPLAY_NAME");
            assertThat(jdbcTemplate.queryForList(
                            "select part from report_line join report on report.id = report_id where reporter_id = ?"
                                    + " order by position",
                            String.class,
                            follower.id()))
                    .containsExactly("DISPLAY_NAME", "BIOGRAPHY");
        }

        @Test
        void ofAPerson_holdsThePictureThatReplacedAnother() {
            setProfilePicture(author);
            Upload second = setProfilePicture(author);

            assertReported(reporter, report("userId: " + author.id()));

            assertThat(onlyFileKey()).isEqualTo(second.key());
        }

        @Test
        void isMadeAgainForEachReport_ofTheSameThing() {
            String message = sendText(author, createChat("Friday", reporter), "First words");
            assertReported(reporter, report("chatMessageId: " + message));
            mutation(
                    author,
                    "updateChatMessage(input: { textMessage: { id: %s, content: \"Other words\" } })"
                            .formatted(message),
                    "");

            assertReported(reporter, report("chatMessageId: " + message));

            assertThat(cases()).isEqualTo(1);
            assertThat(jdbcTemplate.queryForList("select number from report order by number", Integer.class))
                    .containsExactly(1, 2);
            assertThat(lines())
                    .filteredOn(line -> "MESSAGE".equals(line.get("part")))
                    .extracting(line -> line.get("text"))
                    .containsExactly("First words", "Other words");
        }
    }

    @Nested
    class TheForm {

        private String person() {
            return "userId: " + author.id();
        }

        @Test
        void theReasonAndTheNote_areKept() {
            assertReported(
                    reporter,
                    "report(input: { requestId: \"%s\", subject: { %s }, reason: DANGER, note: \"  Please look  \" })"
                            .formatted(UUID.randomUUID(), person()));

            assertThat(jdbcTemplate.queryForMap("select reason, note, reporter_id from report"))
                    .containsEntry("reason", "DANGER")
                    .containsEntry("note", "Please look")
                    .containsEntry("reporter_id", reporter.id());
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"\"", "\"   \"", "null"})
        void anEmptyNote_isSavedAsNone(String note) {
            assertReported(reporter, report(person(), ", note: " + note));

            assertThat(jdbcTemplate.queryForObject("select note from report", String.class))
                    .isNull();
        }

        @Test
        void aNoteOfAThousandCharacters_isTheLongest() {
            assertThat(mutationTypename(reporter, report(person(), ", note: \"%s\"".formatted("a".repeat(1001)))))
                    .isEqualTo("InputError");
            assertThat(reports()).isZero();

            assertReported(reporter, report(person(), ", note: \"%s\"".formatted("a".repeat(1000))));
        }

        @Test
        void theSameRequestTwice_isOneReport_alsoWhenTheThingIsGoneByThen() {
            String message = sendText(author, createChat("Friday", reporter), "Hi");
            String call = report(UUID.randomUUID(), "chatMessageId: " + message, "");
            assertReported(reporter, call);
            mutation(author, "deleteChatMessage(input: { id: %s })".formatted(message), "");

            assertReported(reporter, call);

            assertThat(reports()).isEqualTo(1);
        }

        @Test
        void twoPeople_mayUseTheSameRequestId() {
            UUID requestId = UUID.randomUUID();

            assertReported(reporter, report(requestId, person(), ""));
            assertReported(account("report-second"), report(requestId, person(), ""));

            assertThat(reports()).isEqualTo(2);
        }

        @Test
        void theTwentyFirstOfADay_isRefused_butARepeatIsAnswered_andARefusedOneDoesNotCount() {
            String first = report(person());
            assertReported(reporter, first);
            assertRefused(reporter, report("userId: " + GONE));
            for (int i = 2; i <= 20; i++) {
                assertReported(reporter, report(person()));
            }

            assertThat(mutationTypename(reporter, report(person()))).isEqualTo("RateLimitedError");
            assertReported(reporter, first);
            assertThat(reports()).isEqualTo(20);
        }
    }

    @Nested
    class WhatIsDeletedLater {

        private void assertCaseStaysWithoutItsThing(String column) {
            assertThat(jdbcTemplate.queryForList("select " + column + " from report_case", Long.class))
                    .containsExactly((Long) null);
            assertThat(reports()).isEqualTo(1);
        }

        @Test
        void aReportedGame_canBeDeleted_andTheCaseStays() {
            String game = loggedGame();
            assertReported(reporter, report("gameId: " + game, withToken(tokenOf(author, game))));

            deleteAsAuthor("deleteGame", game);

            assertCaseStaysWithoutItsThing("game_id");
        }

        @Test
        void aReportedPicture_canBeDeleted_andTheCaseStays() {
            String game = loggedGame();
            Upload picture = addPicture(author, game);
            assertReported(reporter, report("gameMediaId: " + picture.id(), withToken(tokenOf(author, game))));

            deleteAsAuthor("deleteGameMedia", picture.id());

            assertCaseStaysWithoutItsThing("game_media_id");
        }

        @Test
        void aReportedMessage_canBeDeleted_andTheCaseStays() {
            String message = sendText(author, createChat("Friday", reporter), "Hi");
            assertReported(reporter, report("chatMessageId: " + message));

            deleteAsAuthor("deleteChatMessage", message);

            assertThat(cases()).isEqualTo(1);
            assertThat(reports()).isEqualTo(1);
        }
    }
}
