package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.TeamInstance;

public sealed interface TeamParticipantMetadataEntity extends ParticipantMetadataEntity
        permits BaseballTeamMetadata,
                BasketballTeamMetadata,
                TennisTeamMetadata,
                FootballTeamMetadata,
                PickleballTeamMetadata,
                VolleyballTeamMetadata {

    TeamInstance getTeamInstance();
}
