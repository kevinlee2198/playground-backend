package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OtherDaysForASeriesIntegrationTest extends AbstractSeriesIntegrationTest {

    @Test
    void theOldOneEndsOnItsLastDay_andNobodyIsAlwaysInInTheNewOne() {
        Account ann = member("ann");
        String old = weekly("places: 4");
        does(ann, alwaysIn(old));

        String created = groups.createSeries(insteadOf(old, tomorrow));

        assertThat(lastDayOf(old)).isEqualTo(tomorrow.toString());
        assertThat(gamesOf(old)).extracting(game -> game.get("gameStatus")).containsExactly("SCHEDULED", "CANCELLED");
        assertThat(toldWith("GAMES_CHANGED")).containsExactly(ann.id());
        assertThat(datesOf(created)).containsExactly(tomorrow.plusDays(1), tomorrow.plusDays(8));
        assertThat(groups.comingGames(created))
                .allSatisfy(game -> assertThat(answersOf(game)).isEmpty());
    }

    @Test
    void theOldOnesPeople_hearInOneMessageThatItEnded_andWhichOneIsNew_alsoAcrossABlock() {
        Account ann = member("ann");
        Account ben = member("ben");
        String old = weekly("places: 4");
        does(ann, alwaysIn(old));
        does(ben, alwaysIn(old));
        block(ben, admin);

        String created = groups.createSeries(insteadOf(old, tomorrow));

        assertThat(List.of(ann, ben))
                .allSatisfy(person -> assertThat(messagesOf(person))
                        .singleElement()
                        .satisfies(message -> assertThat(message).containsEntry("newSeries", Map.of("id", created))));
        assertThat(toldWith("GAME_CANCELLED")).isEmpty();
    }

    @Test
    void whoLeftTheGroupSince_isNotShownTheNewOne() {
        Account ann = member("ann");
        String old = weekly("places: 4");
        does(ann, alwaysIn(old));
        groups.createSeries(insteadOf(old, tomorrow));
        awaitEventPublicationsDrained();

        does(ann, MemberTestFixtures.leave("groupId", groupId));

        assertThat(messagesOf(ann))
                .singleElement()
                .satisfies(message -> assertThat(message).containsEntry("newSeries", null));
    }

    @Test
    void theSameRequestAgain_returnsTheNewOne_andDoesNotEndTheOldOneAgain() {
        String old = weekly("places: 4");
        String call = insteadOf(old, tomorrow);
        String created = groups.createSeries(call);
        LocalDate later = tomorrow.plusWeeks(1);
        does(admin, endOn(later, old));

        assertThat(groups.createSeries(call)).isEqualTo(created);

        assertThat(lastDayOf(old)).isEqualTo(later.toString());
        assertThat(seriesOfTheGroup()).isEqualTo(2);
    }

    @Test
    void theSameRequestTwiceAtOnce_withAnotherLastDay_leavesNothingOfTheSecond() throws Exception {
        String old = weekly("places: 4");
        String first = insteadOf(old, tomorrow);
        String second = first.replace(replaces(old, tomorrow), replaces(old, tomorrow.plusWeeks(1)));

        List<String> created =
                whileTheSeriesIsBusy(old, () -> groups.createSeries(first), () -> groups.createSeries(second));

        assertThat(created.getFirst()).isEqualTo(created.getLast());
        assertThat(lastDayOf(old)).isEqualTo(tomorrow.toString());
        assertThat(seriesOfTheGroup()).isEqualTo(2);
    }

    @Test
    void whenTheNewOneMustBeFixed_theOldOneGoesOn() {
        String old = weekly("places: 4");

        assertThat(mutationTypename(admin, insteadOf(old, tomorrow, "lastDay: \"%s\"".formatted(tomorrow))))
                .isEqualTo("InputError");

        assertThat(lastDayOf(old)).isNull();
        assertThat(datesOf(old)).containsExactly(tomorrow, tomorrow.plusWeeks(1));
    }

    @Test
    void whenTheOldOneCannotEndThen_thereIsNoNewOne() {
        String old = weekly("places: 4");
        LocalDate yesterday = tomorrow.minusDays(2);

        assertThat(mutationTypename(admin, insteadOf(old, yesterday))).isEqualTo("InputError");
        jdbcTemplate.update(
                "UPDATE game_series SET first_day = ?, last_day = ? WHERE id = ?",
                yesterday.minusWeeks(1),
                yesterday,
                Long.valueOf(old));
        assertRefused(admin, insteadOf(old, tomorrow));

        assertThat(seriesOfTheGroup()).isOne();
    }

    @Test
    void aSeriesOfAnotherGroup_aHiddenOneAndAMissingOne_areRefusedAlike() {
        String ofAnotherGroup = groups.createGameSeries(groups.createGroup("Another Group"));
        GroupTestFixtures others =
                new GroupTestFixtures(account("series-stranger").tester());
        String hidden = others.createGameSeries(others.createGroup("Hidden Group"));
        Map<String, Object> missing = refusalWithoutReference(admin, insteadOf("999999999", tomorrow));

        assertThat(List.of(ofAnotherGroup, hidden)).allSatisfy(seriesId -> {
            assertThat(refusalWithoutReference(admin, insteadOf(seriesId, tomorrow)))
                    .isEqualTo(missing);
            assertThat(lastDayOf(seriesId)).isNull();
        });
        assertThat(seriesOfTheGroup()).isZero();
    }

    private String insteadOf(String seriesId, LocalDate lastDay) {
        return insteadOf(seriesId, lastDay, "places: 4");
    }

    private String insteadOf(String seriesId, LocalDate lastDay, String otherFields) {
        return GroupTestFixtures.weeklyFrom(
                groupId,
                tomorrow.plusDays(1).atTime(19, 0),
                "gameDefaults: %s, %s, %s".formatted(TENNIS_SINGLES, replaces(seriesId, lastDay), otherFields));
    }

    private static String replaces(String seriesId, LocalDate lastDay) {
        return "replaces: { seriesId: %s, lastDay: \"%s\" }".formatted(seriesId, lastDay);
    }

    private String lastDayOf(String seriesId) {
        return jdbcTemplate.queryForObject(
                "SELECT last_day FROM game_series WHERE id = ?", String.class, Long.valueOf(seriesId));
    }

    private int seriesOfTheGroup() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_series WHERE group_id = ?", Integer.class, Long.valueOf(groupId));
    }
}
