package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.repository.GameLockSql;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.service.MembershipService;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.transaction.PlatformTransactionManager;

class GameGroupMoveRaceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REFUSED = "RefusedError";
    private static final String ADMIN_SUB = "move-race-admin";
    private static final String MEMBER_SUB = "move-race-member";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GroupService groupService;

    @Autowired
    private GameService gameService;

    @Autowired
    private GameLifecycleService gameLifecycleService;

    @Autowired
    private MembershipService membershipService;

    private Account admin;
    private Account member;
    private Account otherMember;
    private Long groupId;

    private enum Entry {
        PLAN,
        ADD,
        MOVE_IN
    }

    @BeforeEach
    void aGroup() {
        admin = account(ADMIN_SUB);
        member = account(MEMBER_SUB);
        otherMember = account("move-race-other-member");
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        String id = groups.createGroup("Race Group");
        groups.addMember(id, member.tester(), member.id());
        groups.addMember(id, otherMember.tester(), otherMember.id());
        groupId = Long.valueOf(id);
    }

    @ParameterizedTest
    @EnumSource
    void aGameComesWhileItsGroupIsBeingClosed_waits_andIsRefused(Entry entry) throws Exception {
        String call = callOf(entry);
        int before = gamesStored();

        String answer = behind(
                () -> groupService.archiveGroup(groupId, asAdmin()),
                GROUP_SHARE_LOCK,
                () -> mutationTypename(member, call));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(gamesStored()).isEqualTo(before);
        assertThat(gamesOfTheGroup()).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void aGameComesWhileItsMakerIsLeaving_waits_andIsRefused(Entry entry) throws Exception {
        String call = callOf(entry);

        String answer = behind(
                () -> membershipService.leave(CommunityKind.GROUP, groupId, asMember()),
                GROUP_SHARE_LOCK,
                () -> mutationTypename(member, call));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(gamesOfTheGroup()).isZero();
    }

    private String callOf(Entry entry) {
        return switch (entry) {
            case PLAN ->
                createGame(BASKETBALL, "PRIVATE", Duration.ofDays(3), null)
                        .replace("places: null", "groupId: " + groupId);
            case ADD ->
                "logGame(input: %s)"
                        .formatted(input(
                                UUID.randomUUID(),
                                TENNIS_SINGLES,
                                yesterdayInChicago(),
                                side(member, me(), null),
                                side(member, guest("Dave"), null),
                                "groupId: " + groupId));
            case MOVE_IN -> "updateGame(input: { id: %s, groupId: %d })".formatted(comingGameOfTheMember(), groupId);
        };
    }

    @Test
    void aGroupIsClosedWhileAGameMovesIn_waits_andCallsTheGameOffToo() throws Exception {
        String gameId = comingGameOfTheMember();

        String answer = behind(
                () -> gameService.updateGame(moveTo(gameId, groupId), asMember()),
                GROUP_UPDATE,
                () -> mutationTypename(admin, "archiveGroup(groupId: %d)".formatted(groupId)));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT game_status FROM game WHERE id = ?", String.class, Long.valueOf(gameId)))
                .isEqualTo("CANCELLED");
    }

    @Test
    void anAnswerThatWaitedForAMove_isRefused_andWorksTheNextTime() throws Exception {
        String gameId = comingGameOfTheMember();

        String answer = behind(
                () -> gameService.updateGame(moveTo(gameId, groupId), asMember()),
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(otherMember, sayIn(gameId)));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(mutationTypename(otherMember, sayIn(gameId))).isEqualTo("AnswerGameResponse");
    }

    @Test
    void aScoreThatWaitedForAMove_isRefused_andWorksTheNextTime() throws Exception {
        Sides sides = plannedTeams(member, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        String score = saveGameScore(sides, "{ points: 21 }", "{ points: 15 }");

        String answer = behind(
                () -> gameService.updateGame(moveTo(sides.gameId(), groupId), asMember()),
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(member, score));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(mutationTypename(member, score)).isEqualTo("SaveGameScoreResponse");
    }

    @Test
    void anAnswerThatWaitedForAGameToLeaveItsGroup_isJudgedByWhatTheGameIsNow() throws Exception {
        String gameId = comingGameOfTheMember();
        gameService.updateGame(moveTo(gameId, groupId), asMember());
        assertThat(mutationTypename(admin, "updateGame(input: { id: %s, visibility: PRIVATE })".formatted(gameId)))
                .isEqualTo("UpdateGameResponse");

        String answer = behind(
                () -> gameService.updateGame(moveTo(gameId, null), asAdmin()),
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(otherMember, sayIn(gameId)));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(answersOf(gameId)).doesNotContainKey(otherMember.id());
    }

    @Test
    void aMoveThatWaitedForTheGameToBeCalledOff_isRefused() throws Exception {
        String gameId = comingGameOfTheMember();

        String answer = behind(
                () -> gameLifecycleService.cancelGame(Long.valueOf(gameId), null, asMember()),
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(
                        member, "updateGame(input: { id: %s, groupId: %d })".formatted(gameId, groupId)));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(gamesOfTheGroup()).isZero();
    }

    private String behind(Runnable first, String waitSite, Callable<String> second) throws Exception {
        return waiterBehind(transactionManager, jdbcTemplate, "first", first, waitSite, second);
    }

    private String comingGameOfTheMember() {
        return comingGame(member, BASKETBALL, "PUBLIC", Duration.ofDays(3), null);
    }

    private static UpdateGameRequest moveTo(String gameId, Long groupId) {
        UpdateGameRequest request = new UpdateGameRequest();
        request.setId(Long.valueOf(gameId));
        request.setGroupId(ArgumentValue.ofNullable(groupId));
        return request;
    }

    private PlaygroundPrincipal asAdmin() {
        return principal(new Caller(admin.tester(), admin.id(), ADMIN_SUB));
    }

    private PlaygroundPrincipal asMember() {
        return principal(new Caller(member.tester(), member.id(), MEMBER_SUB));
    }

    private int gamesStored() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM game", Integer.class);
    }

    private int gamesOfTheGroup() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM game WHERE group_id = ?", Integer.class, groupId);
    }
}
