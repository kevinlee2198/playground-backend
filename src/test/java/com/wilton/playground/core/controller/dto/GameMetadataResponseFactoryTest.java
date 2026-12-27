package com.wilton.playground.core.controller.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.SoccerFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.SoccerGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GameMetadataResponseFactoryTest {

    private final GameMetadataResponseFactory factory = new GameMetadataResponseFactory();

    @ParameterizedTest
    @EnumSource
    void everySetting_isAnsweredUnderItsOwnName(SportType sport) {
        GameMetadataRequest settings =
                switch (sport) {
                    case BASEBALL -> new BaseballGameMetadataRequest(9);
                    case BASKETBALL -> new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4);
                    case FOOTBALL -> new FootballGameMetadataRequest(FootballFormat.FLAG_FOOTBALL, 2);
                    case TENNIS -> new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true);
                    case PICKLEBALL ->
                        new PickleballGameMetadataRequest(
                                PickleballFormat.DOUBLES, 3, 11, true, PickleballScoringType.RALLY);
                    case VOLLEYBALL -> new VolleyballGameMetadataRequest(VolleyballFormat.BEACH, 3, 21, 15, true);
                    case SOCCER -> new SoccerGameMetadataRequest(SoccerFormat.SEVEN_ON_SEVEN, 2, 25);
                };

        assertThat(factory.create(settings)).usingRecursiveComparison().isEqualTo(settings);
    }

    @Test
    void tennisRulesNobodyChose_areNull() {
        assertThat(factory.create(new TennisGameMetadataRequest(TennisFormat.SINGLES, null, null)))
                .hasFieldOrPropertyWithValue("format", TennisFormat.SINGLES)
                .hasFieldOrPropertyWithValue("bestOf", null)
                .hasFieldOrPropertyWithValue("tiebreakFinalSet", null);
    }
}
