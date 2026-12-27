package com.wilton.playground.core.service.dto.sport;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;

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

    SportType sportType();

    @JsonIgnore
    ParticipationType getParticipationType();

    @JsonIgnore
    Integer getMaxTeamSize();
}
