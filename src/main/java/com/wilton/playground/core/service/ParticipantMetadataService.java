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

    IndividualParticipantMetadataEntity updateIndividualMetadata(
            Long individualParticipantId, SportType sportType, ParticipantMetadataInputGraphQLDto metadataInput);
}
