package com.wilton.playground.core.service;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.IndividualParticipantMetadataEntity;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.TeamParticipantMetadataEntity;

/**
 * Service for managing sport-specific participant metadata.
 */
public interface ParticipantMetadataService {

    /**
     * Create participant metadata when a team joins a game.
     *
     * @param teamInstance the team instance entity
     * @return the created team metadata entity
     */
    TeamParticipantMetadataEntity createTeamMetadata(TeamInstance teamInstance);

    /**
     * Create participant metadata when an individual joins a game.
     *
     * @param participant the individual participant entity
     * @return the created individual metadata entity
     */
    IndividualParticipantMetadataEntity createIndividualMetadata(IndividualParticipant participant);

    /**
     * Load team participant metadata for GraphQL resolution.
     *
     * @param teamInstanceId the team instance ID
     * @param sportType the sport type
     * @return the team metadata entity, or null if not found
     */
    TeamParticipantMetadataEntity getTeamMetadata(Long teamInstanceId, SportType sportType);

    /**
     * Load individual participant metadata for GraphQL resolution.
     *
     * @param individualParticipantId the individual participant ID
     * @param sportType the sport type
     * @return the individual metadata entity, or null if not found
     */
    IndividualParticipantMetadataEntity getIndividualMetadata(Long individualParticipantId, SportType sportType);
}
