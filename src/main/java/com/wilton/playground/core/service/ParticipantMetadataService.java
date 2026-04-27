package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.IndividualParticipantMetadataEntity;
import com.wilton.playground.core.domain.sport.TeamParticipantMetadataEntity;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Window;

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
     * @return the team metadata entity
     */
    Optional<TeamParticipantMetadataEntity> getTeamMetadata(Long teamInstanceId, SportType sportType);

    /**
     * Load individual participant metadata for GraphQL resolution.
     *
     * @param individualParticipantId the individual participant ID
     * @param sportType the sport type
     * @return the individual metadata entity
     */
    Optional<IndividualParticipantMetadataEntity> getIndividualMetadata(
            Long individualParticipantId, SportType sportType);

    /**
     * Load team participant metadata for a set of team instance IDs of the same sport type.
     *
     * @param teamInstanceIds the team instance IDs
     * @param sportType the sport type
     * @param scrollable scroll position, limit, and sort
     * @return window of team metadata entities
     */
    Window<TeamParticipantMetadataEntity> getTeamMetadata(
            Collection<Long> teamInstanceIds, SportType sportType, Scrollable scrollable);

    /**
     * Load individual participant metadata for a set of participant IDs of the same sport type.
     *
     * @param individualParticipantIds the individual participant IDs
     * @param sportType the sport type
     * @param scrollable scroll position, limit, and sort
     * @return window of individual metadata entities
     */
    Window<IndividualParticipantMetadataEntity> getIndividualMetadata(
            Collection<Long> individualParticipantIds, SportType sportType, Scrollable scrollable);

    /**
     * Update team participant metadata.
     *
     * @param teamInstanceId the team instance ID
     * @param sportType the sport type
     * @param metadataInput the metadata input
     * @return the updated team metadata entity
     */
    TeamParticipantMetadataEntity updateTeamMetadata(
            Long teamInstanceId, SportType sportType, ParticipantMetadataInputGraphQLDto metadataInput);

    /**
     * Sets only the aggregate score field on the team's metadata — the field {@code
     * GameOutcomeService} reads to determine the winner. For BASKETBALL/FOOTBALL/BASEBALL that's
     * {@code score}; for TENNIS/VOLLEYBALL that's {@code setsWon}; for PICKLEBALL that's {@code
     * gamesWon}. Per-set / per-game breakdowns are left unchanged so detailed scores entered via
     * {@link #updateTeamMetadata} are not blown away. Used by atomic report-with-score flows that
     * only need to lock in the aggregate for winner derivation.
     *
     * @throws IllegalArgumentException if the sport has no team-aggregate score field (e.g.
     *     SOFTBALL, SWIM are not yet implemented)
     */
    TeamParticipantMetadataEntity updateTeamAggregateScore(Long teamInstanceId, SportType sportType, int value);

    /**
     * Update individual participant metadata.
     *
     * @param individualParticipantId the individual participant ID
     * @param sportType the sport type
     * @param metadataInput the metadata input
     * @return the updated individual metadata entity
     */
    IndividualParticipantMetadataEntity updateIndividualMetadata(
            Long individualParticipantId, SportType sportType, ParticipantMetadataInputGraphQLDto metadataInput);
}
