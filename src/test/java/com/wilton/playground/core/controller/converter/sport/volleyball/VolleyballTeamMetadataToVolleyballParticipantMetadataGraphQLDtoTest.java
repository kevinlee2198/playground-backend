package com.wilton.playground.core.controller.converter.sport.volleyball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.VolleyballSetScore;
import com.wilton.playground.core.domain.sport.VolleyballTeamMetadata;
import java.util.List;
import org.junit.jupiter.api.Test;

class VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDtoTest {

    private final VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto converter =
            new VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto();

    @Test
    void convert_mapsSetsWonAndSetScores() {
        VolleyballTeamMetadata entity = new VolleyballTeamMetadata();
        entity.setSetsWon(3);

        VolleyballSetScore set1 = new VolleyballSetScore();
        set1.setSetNumber(1);
        set1.setPointsScored(25);

        VolleyballSetScore set2 = new VolleyballSetScore();
        set2.setSetNumber(2);
        set2.setPointsScored(22);

        VolleyballSetScore set3 = new VolleyballSetScore();
        set3.setSetNumber(3);
        set3.setPointsScored(15);

        entity.setSets(List.of(set1, set2, set3));

        VolleyballParticipantMetadataGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(3, result.setsWon());
        assertEquals(3, result.sets().size());
        assertEquals(25, result.sets().get(0).pointsScored());
        assertEquals(22, result.sets().get(1).pointsScored());
        assertEquals(15, result.sets().get(2).pointsScored());
    }

    @Test
    void convert_zeroSetsWon_emptySetList() {
        VolleyballTeamMetadata entity = new VolleyballTeamMetadata();
        entity.setSetsWon(0);

        VolleyballParticipantMetadataGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(0, result.setsWon());
        assertNotNull(result.sets());
        assertEquals(0, result.sets().size());
    }
}
