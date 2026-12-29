package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CommunityInputIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String INPUT = "InputError";
    private static final String NO_LETTERS = "!!!";

    private Account admin;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void anAdmin() {
        admin = account("input-admin");
        leagues = new LeagueTestFixtures(admin.tester());
    }

    @Test
    void aNameWithoutALetterOrDigit_isAnswered_asSomethingToCorrect() {
        String organization = leagues.createOrganization("Metro");

        assertThat(answer("""
                createLeague(input: {
                  requestId: "%s", organizationId: %s, name: "%s", timezone: "America/New_York",
                  gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                })""".formatted(UUID.randomUUID(), organization, NO_LETTERS)))
                .isEqualTo(INPUT);
        assertThat(answer("createGroup(input: { requestId: \"%s\", name: \"%s\", timezone: \"America/New_York\" })"
                        .formatted(UUID.randomUUID(), NO_LETTERS)))
                .isEqualTo(INPUT);
        assertThat(answer("createOrganization(input: { requestId: \"%s\", name: \"%s\" })"
                        .formatted(UUID.randomUUID(), NO_LETTERS)))
                .isEqualTo(INPUT);
    }

    @Test
    void aSeasonThatEndsBeforeItStarts_isAnswered_asSomethingToCorrect() {
        String league = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        String season = leagues.createSeason(league);

        assertThat(answer(
                        "createSeason(input: { requestId: \"%s\", leagueId: %s, name: \"Fall\", startDate: \"2031-09-02\", endDate: \"2031-09-01\" })"
                                .formatted(UUID.randomUUID(), league)))
                .isEqualTo(INPUT);
        assertThat(answer("updateSeason(input: { seasonId: %s, startDate: \"2031-09-02\", endDate: \"2031-09-01\" })"
                        .formatted(season)))
                .isEqualTo(INPUT);
    }

    @Test
    void anUnknownTimezoneInAnEdit_isAnswered_asSomethingToCorrect() {
        String league = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        String group = new GroupTestFixtures(admin.tester()).createGroup("Pickup");

        assertThat(answer("updateLeague(input: { leagueId: %s, timezone: \"Mars/Olympus\" })".formatted(league)))
                .isEqualTo(INPUT);
        assertThat(answer("updateGroup(input: { groupId: %s, timezone: \"Mars/Olympus\" })".formatted(group)))
                .isEqualTo(INPUT);
    }

    private String answer(String call) {
        return (String) mutation(admin, call, "").get("__typename");
    }
}
