package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.BasketballIndividualMetadata;
import com.wilton.playground.core.domain.BasketballTeamMetadata;
import com.wilton.playground.core.domain.FootballIndividualMetadata;
import com.wilton.playground.core.domain.FootballTeamMetadata;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.IndividualParticipantMetadataEntity;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.TeamParticipantMetadataEntity;
import com.wilton.playground.core.domain.TennisIndividualMetadata;
import com.wilton.playground.core.domain.TennisTeamMetadata;
import com.wilton.playground.core.repository.BasketballIndividualMetadataRepository;
import com.wilton.playground.core.repository.BasketballTeamMetadataRepository;
import com.wilton.playground.core.repository.FootballIndividualMetadataRepository;
import com.wilton.playground.core.repository.FootballTeamMetadataRepository;
import com.wilton.playground.core.repository.TennisIndividualMetadataRepository;
import com.wilton.playground.core.repository.TennisTeamMetadataRepository;
import com.wilton.playground.core.service.ParticipantMetadataService;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ParticipantMetadataServiceImpl implements ParticipantMetadataService {

    private final BasketballTeamMetadataRepository basketballTeamMetadataRepository;
    private final BasketballIndividualMetadataRepository basketballIndividualMetadataRepository;
    private final TennisTeamMetadataRepository tennisTeamMetadataRepository;
    private final TennisIndividualMetadataRepository tennisIndividualMetadataRepository;
    private final FootballTeamMetadataRepository footballTeamMetadataRepository;
    private final FootballIndividualMetadataRepository footballIndividualMetadataRepository;

    @Autowired
    public ParticipantMetadataServiceImpl(
            BasketballTeamMetadataRepository basketballTeamMetadataRepository,
            BasketballIndividualMetadataRepository basketballIndividualMetadataRepository,
            TennisTeamMetadataRepository tennisTeamMetadataRepository,
            TennisIndividualMetadataRepository tennisIndividualMetadataRepository,
            FootballTeamMetadataRepository footballTeamMetadataRepository,
            FootballIndividualMetadataRepository footballIndividualMetadataRepository) {
        this.basketballTeamMetadataRepository = basketballTeamMetadataRepository;
        this.basketballIndividualMetadataRepository = basketballIndividualMetadataRepository;
        this.tennisTeamMetadataRepository = tennisTeamMetadataRepository;
        this.tennisIndividualMetadataRepository = tennisIndividualMetadataRepository;
        this.footballTeamMetadataRepository = footballTeamMetadataRepository;
        this.footballIndividualMetadataRepository = footballIndividualMetadataRepository;
    }

    @Override
    @Transactional
    public TeamParticipantMetadataEntity createTeamMetadata(TeamInstance teamInstance) {
        SportType sportType = teamInstance.getGame().getSportType();
        return switch (sportType) {
            case BASKETBALL -> {
                BasketballTeamMetadata metadata = new BasketballTeamMetadata();
                metadata.setTeamInstance(teamInstance);
                yield basketballTeamMetadataRepository.save(metadata);
            }
            case TENNIS -> {
                TennisTeamMetadata metadata = new TennisTeamMetadata();
                metadata.setTeamInstance(teamInstance);
                yield tennisTeamMetadataRepository.save(metadata);
            }
            case FOOTBALL -> {
                FootballTeamMetadata metadata = new FootballTeamMetadata();
                metadata.setTeamInstance(teamInstance);
                yield footballTeamMetadataRepository.save(metadata);
            }
            default ->
                throw new UnsupportedOperationException("Team metadata not supported for sport type: " + sportType);
        };
    }

    @Override
    @Transactional
    public IndividualParticipantMetadataEntity createIndividualMetadata(IndividualParticipant participant) {
        SportType sportType = participant.getGame().getSportType();
        return switch (sportType) {
            case BASKETBALL -> {
                BasketballIndividualMetadata metadata = new BasketballIndividualMetadata();
                metadata.setIndividualParticipant(participant);
                yield basketballIndividualMetadataRepository.save(metadata);
            }
            case TENNIS -> {
                TennisIndividualMetadata metadata = new TennisIndividualMetadata();
                metadata.setIndividualParticipant(participant);
                yield tennisIndividualMetadataRepository.save(metadata);
            }
            case FOOTBALL -> {
                FootballIndividualMetadata metadata = new FootballIndividualMetadata();
                metadata.setIndividualParticipant(participant);
                yield footballIndividualMetadataRepository.save(metadata);
            }
            default ->
                throw new UnsupportedOperationException(
                        "Individual metadata not supported for sport type: " + sportType);
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TeamParticipantMetadataEntity> getTeamMetadata(Long teamInstanceId, SportType sportType) {
        return switch (sportType) {
            case BASKETBALL ->
                basketballTeamMetadataRepository
                        .findByTeamInstanceId(teamInstanceId)
                        .map(m -> m);
            case TENNIS ->
                tennisTeamMetadataRepository
                        .findByTeamInstanceId(teamInstanceId)
                        .map(m -> m);
            case FOOTBALL ->
                footballTeamMetadataRepository
                        .findByTeamInstanceId(teamInstanceId)
                        .map(m -> m);
            default -> Optional.empty();
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IndividualParticipantMetadataEntity> getIndividualMetadata(
            Long individualParticipantId, SportType sportType) {
        return switch (sportType) {
            case BASKETBALL ->
                basketballIndividualMetadataRepository
                        .findByIndividualParticipantId(individualParticipantId)
                        .map(m -> m);
            case TENNIS ->
                tennisIndividualMetadataRepository
                        .findByIndividualParticipantId(individualParticipantId)
                        .map(m -> m);
            case FOOTBALL ->
                footballIndividualMetadataRepository
                        .findByIndividualParticipantId(individualParticipantId)
                        .map(m -> m);
            default -> Optional.empty();
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Window<TeamParticipantMetadataEntity> getTeamMetadata(
            Collection<Long> teamInstanceIds, SportType sportType, Scrollable scrollable) {
        return switch (sportType) {
            case BASKETBALL ->
                basketballTeamMetadataRepository
                        .findByIdIn(teamInstanceIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case TENNIS ->
                tennisTeamMetadataRepository
                        .findByIdIn(teamInstanceIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case FOOTBALL ->
                footballTeamMetadataRepository
                        .findByIdIn(teamInstanceIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            default -> Window.from(List.of(), i -> ScrollPosition.offset());
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Window<IndividualParticipantMetadataEntity> getIndividualMetadata(
            Collection<Long> individualParticipantIds, SportType sportType, Scrollable scrollable) {
        return switch (sportType) {
            case BASKETBALL ->
                basketballIndividualMetadataRepository
                        .findByIdIn(
                                individualParticipantIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case TENNIS ->
                tennisIndividualMetadataRepository
                        .findByIdIn(
                                individualParticipantIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case FOOTBALL ->
                footballIndividualMetadataRepository
                        .findByIdIn(
                                individualParticipantIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            default -> Window.from(List.of(), i -> ScrollPosition.offset());
        };
    }
}
