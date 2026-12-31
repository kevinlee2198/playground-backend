package com.wilton.playground.core.service.dto.sport;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;

/** Also stored as JSON, as the game defaults of a league or a series: a renamed setting or sport loses what is stored. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "sport")
@JsonSubTypes({
    @JsonSubTypes.Type(value = BasketballGameMetadataRequest.class, name = "BASKETBALL"),
    @JsonSubTypes.Type(value = TennisGameMetadataRequest.class, name = "TENNIS"),
    @JsonSubTypes.Type(value = FootballGameMetadataRequest.class, name = "FOOTBALL"),
    @JsonSubTypes.Type(value = PickleballGameMetadataRequest.class, name = "PICKLEBALL"),
    @JsonSubTypes.Type(value = BaseballGameMetadataRequest.class, name = "BASEBALL"),
    @JsonSubTypes.Type(value = VolleyballGameMetadataRequest.class, name = "VOLLEYBALL"),
    @JsonSubTypes.Type(value = SoccerGameMetadataRequest.class, name = "SOCCER"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public sealed interface GameMetadataRequest
        permits BasketballGameMetadataRequest,
                TennisGameMetadataRequest,
                FootballGameMetadataRequest,
                PickleballGameMetadataRequest,
                BaseballGameMetadataRequest,
                VolleyballGameMetadataRequest,
                SoccerGameMetadataRequest {

    static GameMetadataRequest of(GameMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballGameMetadata m -> new BasketballGameMetadataRequest(m.getFormat(), m.getPeriods());
            case TennisGameMetadata m ->
                new TennisGameMetadataRequest(m.getFormat(), m.getBestOf(), m.getTiebreakFinalSet());
            case FootballGameMetadata m -> new FootballGameMetadataRequest(m.getFormat(), m.getPeriods());
            case PickleballGameMetadata m ->
                new PickleballGameMetadataRequest(
                        m.getFormat(), m.getBestOf(), m.getPointsPerGame(), m.getWinByTwo(), m.getScoringType());
            case BaseballGameMetadata m -> new BaseballGameMetadataRequest(m.getInnings());
            case VolleyballGameMetadata m ->
                new VolleyballGameMetadataRequest(
                        m.getFormat(), m.getBestOf(), m.getPointsPerSet(), m.getPointsPerFinalSet(), m.getWinByTwo());
            case SoccerGameMetadata m ->
                new SoccerGameMetadataRequest(m.getFormat(), m.getPeriods(), m.getMinutesPerPeriod());
        };
    }

    SportType sportType();

    /** Null for a sport that is played in one format only. */
    Enum<?> format();

    @JsonIgnore
    ParticipationType getParticipationType();

    @JsonIgnore
    Integer getMaxTeamSize();
}
