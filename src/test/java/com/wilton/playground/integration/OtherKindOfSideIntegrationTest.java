package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.refreshSide;
import static com.wilton.playground.integration.RosterTestFixtures.NO_PLACE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OtherKindOfSideIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Test
    void theRefresh_answersASinglesSideLikeAMissingSide_andChangesNothing() {
        Account owner = account("other-kind-owner");
        Account stranger = account("other-kind-stranger");
        Long side = plannedSingles(owner, "tennis").first();
        List<Map<String, Object>> before = rosters.savedSidesAthletesAndScores();

        for (Account caller : List.of(owner, stranger)) {
            assertThat(refusalWithoutReference(caller, refreshSide(side)))
                    .containsEntry("__typename", "RefusedError")
                    .isEqualTo(refusalWithoutReference(caller, refreshSide(NO_PLACE)));
        }

        assertThat(rosters.savedSidesAthletesAndScores()).isEqualTo(before);
    }
}
