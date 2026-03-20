package com.wilton.playground.core.controller.converter.sport.pickleball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.PickleballGameScore;
import com.wilton.playground.core.domain.sport.PickleballIndividualMetadata;
import java.util.List;
import org.junit.jupiter.api.Test;

class PickleballIndividualMetadataToPickleballParticipantMetadataGraphQLDtoTest {

    private final PickleballIndividualMetadataToPickleballParticipantMetadataGraphQLDto converter =
            new PickleballIndividualMetadataToPickleballParticipantMetadataGraphQLDto();

    @Test
    void convert_mapsGamesWonAndGameScores() {
        PickleballIndividualMetadata source = new PickleballIndividualMetadata();
        source.setGamesWon(2);

        PickleballGameScore score1 = new PickleballGameScore();
        score1.setPointsScored(11);
        score1.setGameNumber(1);

        PickleballGameScore score2 = new PickleballGameScore();
        score2.setPointsScored(8);
        score2.setGameNumber(2);

        PickleballGameScore score3 = new PickleballGameScore();
        score3.setPointsScored(11);
        score3.setGameNumber(3);

        source.setGames(List.of(score1, score2, score3));

        PickleballParticipantMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(2, result.gamesWon());
        assertEquals(3, result.games().size());
        assertEquals(11, result.games().get(0).pointsScored());
        assertEquals(8, result.games().get(1).pointsScored());
        assertEquals(11, result.games().get(2).pointsScored());
    }

    @Test
    void convert_emptyGameScoresList_mapsCorrectly() {
        PickleballIndividualMetadata source = new PickleballIndividualMetadata();
        source.setGamesWon(0);
        source.setGames(List.of());

        PickleballParticipantMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(0, result.gamesWon());
        assertTrue(result.games().isEmpty());
    }

    @Test
    void convert_singleGame_mapsCorrectly() {
        PickleballIndividualMetadata source = new PickleballIndividualMetadata();
        source.setGamesWon(1);

        PickleballGameScore score = new PickleballGameScore();
        score.setPointsScored(11);
        score.setGameNumber(1);

        source.setGames(List.of(score));

        PickleballParticipantMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(1, result.gamesWon());
        assertEquals(1, result.games().size());
        assertEquals(11, result.games().get(0).pointsScored());
    }
}
