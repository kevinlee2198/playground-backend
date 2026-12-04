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

public interface ParticipantMetadataService {

    TeamParticipantMetadataEntity createTeamMetadata(TeamInstance teamInstance);

    IndividualParticipantMetadataEntity createIndividualMetadata(IndividualParticipant participant);

    Optional<TeamParticipantMetadataEntity> getTeamMetadata(Long teamInstanceId, SportType sportType);

    Optional<IndividualParticipantMetadataEntity> getIndividualMetadata(
            Long individualParticipantId, SportType sportType);

    Window<TeamParticipantMetadataEntity> getTeamMetadata(
            Collection<Long> teamInstanceIds, SportType sportType, Scrollable scrollable);

    Window<IndividualParticipantMetadataEntity> getIndividualMetadata(
            Collection<Long> individualParticipantIds, SportType sportType, Scrollable scrollable);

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

    IndividualParticipantMetadataEntity updateIndividualMetadata(
            Long individualParticipantId, SportType sportType, ParticipantMetadataInputGraphQLDto metadataInput);
}
