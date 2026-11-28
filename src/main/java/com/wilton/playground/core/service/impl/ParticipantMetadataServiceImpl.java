package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameScoreInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisSetScoreInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballSetScoreInputGraphQLDto;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BaseballTeamMetadata;
import com.wilton.playground.core.domain.sport.BasketballIndividualMetadata;
import com.wilton.playground.core.domain.sport.BasketballTeamMetadata;
import com.wilton.playground.core.domain.sport.FootballTeamMetadata;
import com.wilton.playground.core.domain.sport.IndividualParticipantMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameScore;
import com.wilton.playground.core.domain.sport.PickleballIndividualMetadata;
import com.wilton.playground.core.domain.sport.PickleballTeamMetadata;
import com.wilton.playground.core.domain.sport.TeamParticipantMetadataEntity;
import com.wilton.playground.core.domain.sport.TennisIndividualMetadata;
import com.wilton.playground.core.domain.sport.TennisSetScore;
import com.wilton.playground.core.domain.sport.TennisTeamMetadata;
import com.wilton.playground.core.domain.sport.VolleyballSetScore;
import com.wilton.playground.core.domain.sport.VolleyballTeamMetadata;
import com.wilton.playground.core.repository.sport.baseball.BaseballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballIndividualMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballIndividualMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisIndividualMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballTeamMetadataRepository;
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

    private final BaseballTeamMetadataRepository baseballTeamMetadataRepository;
    private final BasketballTeamMetadataRepository basketballTeamMetadataRepository;
    private final BasketballIndividualMetadataRepository basketballIndividualMetadataRepository;
    private final TennisTeamMetadataRepository tennisTeamMetadataRepository;
    private final TennisIndividualMetadataRepository tennisIndividualMetadataRepository;
    private final FootballTeamMetadataRepository footballTeamMetadataRepository;
    private final PickleballTeamMetadataRepository pickleballTeamMetadataRepository;
    private final PickleballIndividualMetadataRepository pickleballIndividualMetadataRepository;
    private final VolleyballTeamMetadataRepository volleyballTeamMetadataRepository;

    @Autowired
    public ParticipantMetadataServiceImpl(
            BaseballTeamMetadataRepository baseballTeamMetadataRepository,
            BasketballTeamMetadataRepository basketballTeamMetadataRepository,
            BasketballIndividualMetadataRepository basketballIndividualMetadataRepository,
            TennisTeamMetadataRepository tennisTeamMetadataRepository,
            TennisIndividualMetadataRepository tennisIndividualMetadataRepository,
            FootballTeamMetadataRepository footballTeamMetadataRepository,
            PickleballTeamMetadataRepository pickleballTeamMetadataRepository,
            PickleballIndividualMetadataRepository pickleballIndividualMetadataRepository,
            VolleyballTeamMetadataRepository volleyballTeamMetadataRepository) {
        this.baseballTeamMetadataRepository = baseballTeamMetadataRepository;
        this.basketballTeamMetadataRepository = basketballTeamMetadataRepository;
        this.basketballIndividualMetadataRepository = basketballIndividualMetadataRepository;
        this.tennisTeamMetadataRepository = tennisTeamMetadataRepository;
        this.tennisIndividualMetadataRepository = tennisIndividualMetadataRepository;
        this.footballTeamMetadataRepository = footballTeamMetadataRepository;
        this.pickleballTeamMetadataRepository = pickleballTeamMetadataRepository;
        this.pickleballIndividualMetadataRepository = pickleballIndividualMetadataRepository;
        this.volleyballTeamMetadataRepository = volleyballTeamMetadataRepository;
    }

    @Override
    @Transactional
    public TeamParticipantMetadataEntity createTeamMetadata(TeamInstance teamInstance) {
        SportType sportType = teamInstance.getGame().getSportType();
        return switch (sportType) {
            case BASEBALL -> {
                BaseballTeamMetadata metadata = new BaseballTeamMetadata();
                metadata.setTeamInstance(teamInstance);
                yield baseballTeamMetadataRepository.save(metadata);
            }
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
            case PICKLEBALL -> {
                PickleballTeamMetadata metadata = new PickleballTeamMetadata();
                metadata.setTeamInstance(teamInstance);
                yield pickleballTeamMetadataRepository.save(metadata);
            }
            case VOLLEYBALL -> {
                VolleyballTeamMetadata metadata = new VolleyballTeamMetadata();
                metadata.setTeamInstance(teamInstance);
                yield volleyballTeamMetadataRepository.save(metadata);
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
            case PICKLEBALL -> {
                PickleballIndividualMetadata metadata = new PickleballIndividualMetadata();
                metadata.setIndividualParticipant(participant);
                yield pickleballIndividualMetadataRepository.save(metadata);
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
            case BASEBALL ->
                baseballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .map(m -> m);
            case BASKETBALL ->
                basketballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .map(m -> m);
            case TENNIS ->
                tennisTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .map(m -> m);
            case FOOTBALL ->
                footballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .map(m -> m);
            case PICKLEBALL ->
                pickleballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .map(m -> m);
            case VOLLEYBALL ->
                volleyballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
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
                        .findByIndividualParticipant_Id(individualParticipantId)
                        .map(m -> m);
            case TENNIS ->
                tennisIndividualMetadataRepository
                        .findByIndividualParticipant_Id(individualParticipantId)
                        .map(m -> m);
            case PICKLEBALL ->
                pickleballIndividualMetadataRepository
                        .findByIndividualParticipant_Id(individualParticipantId)
                        .map(m -> m);
            default -> Optional.empty();
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Window<TeamParticipantMetadataEntity> getTeamMetadata(
            Collection<Long> teamInstanceIds, SportType sportType, Scrollable scrollable) {
        return switch (sportType) {
            case BASEBALL ->
                baseballTeamMetadataRepository
                        .findByIdIn(teamInstanceIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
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
            case PICKLEBALL ->
                pickleballTeamMetadataRepository
                        .findByIdIn(teamInstanceIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case VOLLEYBALL ->
                volleyballTeamMetadataRepository
                        .findByIdIn(teamInstanceIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            default -> Window.from(List.of(), i -> ScrollPosition.keyset());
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
            case PICKLEBALL ->
                pickleballIndividualMetadataRepository
                        .findByIdIn(
                                individualParticipantIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            default -> Window.from(List.of(), i -> ScrollPosition.keyset());
        };
    }

    @Override
    @Transactional
    public TeamParticipantMetadataEntity updateTeamMetadata(
            Long teamInstanceId, SportType sportType, ParticipantMetadataInputGraphQLDto metadataInput) {
        return switch (sportType) {
            case BASEBALL -> {
                if (metadataInput.baseball() == null) {
                    throw new IllegalArgumentException(
                            "Baseball metadata expected for sport type BASEBALL but got: " + metadataInput);
                }
                BaseballTeamMetadata metadata = baseballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "baseball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setScore(metadataInput.baseball().score());
                yield baseballTeamMetadataRepository.save(metadata);
            }
            case BASKETBALL -> {
                if (metadataInput.basketball() == null) {
                    throw new IllegalArgumentException(
                            "Basketball metadata expected for sport type BASKETBALL but got: " + metadataInput);
                }
                BasketballTeamMetadata metadata = basketballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "basketball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setScore(metadataInput.basketball().score());
                yield basketballTeamMetadataRepository.save(metadata);
            }
            case TENNIS -> {
                if (metadataInput.tennis() == null) {
                    throw new IllegalArgumentException(
                            "Tennis metadata expected for sport type TENNIS but got: " + metadataInput);
                }
                TennisTeamMetadata metadata = tennisTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "tennis-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setSetsWon(metadataInput.tennis().setsWon());

                // Replace sets: clear existing and add new ones
                metadata.getSets().clear();
                int setNumber = 1;
                for (TennisSetScoreInputGraphQLDto setInput :
                        metadataInput.tennis().sets()) {
                    TennisSetScore setScore = new TennisSetScore();
                    setScore.setSetNumber(setNumber++);
                    setScore.setGamesWon(setInput.gamesWon());
                    setScore.setTiebreakPoints(setInput.tiebreakPoints());
                    setScore.setTennisTeamMetadata(metadata);
                    metadata.getSets().add(setScore);
                }
                yield tennisTeamMetadataRepository.save(metadata);
            }
            case FOOTBALL -> {
                if (metadataInput.football() == null) {
                    throw new IllegalArgumentException(
                            "Football metadata expected for sport type FOOTBALL but got: " + metadataInput);
                }
                FootballTeamMetadata metadata = footballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "football-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setScore(metadataInput.football().score());
                yield footballTeamMetadataRepository.save(metadata);
            }
            case PICKLEBALL -> {
                if (metadataInput.pickleball() == null) {
                    throw new IllegalArgumentException(
                            "Pickleball metadata expected for sport type PICKLEBALL but got: " + metadataInput);
                }
                PickleballTeamMetadata metadata = pickleballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "pickleball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setGamesWon(metadataInput.pickleball().gamesWon());

                // Replace games: clear existing and add new ones
                metadata.getGames().clear();
                int gameNumber = 1;
                for (PickleballGameScoreInputGraphQLDto gameInput :
                        metadataInput.pickleball().games()) {
                    PickleballGameScore gameScore = new PickleballGameScore();
                    gameScore.setGameNumber(gameNumber++);
                    gameScore.setPointsScored(gameInput.pointsScored());
                    gameScore.setPickleballTeamMetadata(metadata);
                    metadata.getGames().add(gameScore);
                }
                yield pickleballTeamMetadataRepository.save(metadata);
            }
            case VOLLEYBALL -> {
                if (metadataInput.volleyball() == null) {
                    throw new IllegalArgumentException(
                            "Volleyball metadata expected for sport type VOLLEYBALL but got: " + metadataInput);
                }
                VolleyballTeamMetadata metadata = volleyballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "volleyball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setSetsWon(metadataInput.volleyball().setsWon());

                // Replace sets: clear existing and add new ones
                metadata.getSets().clear();
                int setNumber = 1;
                for (VolleyballSetScoreInputGraphQLDto setInput :
                        metadataInput.volleyball().sets()) {
                    VolleyballSetScore setScore = new VolleyballSetScore();
                    setScore.setSetNumber(setNumber++);
                    setScore.setPointsScored(setInput.pointsScored());
                    setScore.setVolleyballTeamMetadata(metadata);
                    metadata.getSets().add(setScore);
                }
                yield volleyballTeamMetadataRepository.save(metadata);
            }
            default ->
                throw new UnsupportedOperationException(
                        "Team metadata update not supported for sport type: " + sportType);
        };
    }

    @Override
    @Transactional
    public TeamParticipantMetadataEntity updateTeamAggregateScore(Long teamInstanceId, SportType sportType, int value) {
        return switch (sportType) {
            case BASKETBALL -> {
                BasketballTeamMetadata metadata = basketballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "basketball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setScore(value);
                yield basketballTeamMetadataRepository.save(metadata);
            }
            case FOOTBALL -> {
                FootballTeamMetadata metadata = footballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "football-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setScore(value);
                yield footballTeamMetadataRepository.save(metadata);
            }
            case BASEBALL -> {
                BaseballTeamMetadata metadata = baseballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "baseball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setScore(value);
                yield baseballTeamMetadataRepository.save(metadata);
            }
            case TENNIS -> {
                TennisTeamMetadata metadata = tennisTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "tennis-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setSetsWon(value);
                yield tennisTeamMetadataRepository.save(metadata);
            }
            case VOLLEYBALL -> {
                VolleyballTeamMetadata metadata = volleyballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "volleyball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setSetsWon(value);
                yield volleyballTeamMetadataRepository.save(metadata);
            }
            case PICKLEBALL -> {
                PickleballTeamMetadata metadata = pickleballTeamMetadataRepository
                        .findByTeamInstance_Id(teamInstanceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "pickleball-team-metadata", "teamInstanceId", teamInstanceId));
                metadata.setGamesWon(value);
                yield pickleballTeamMetadataRepository.save(metadata);
            }
            default ->
                throw new IllegalArgumentException(
                        "No team aggregate score field defined for sport type: " + sportType);
        };
    }

    @Override
    @Transactional
    public IndividualParticipantMetadataEntity updateIndividualMetadata(
            Long individualParticipantId, SportType sportType, ParticipantMetadataInputGraphQLDto metadataInput) {
        return switch (sportType) {
            case BASKETBALL -> {
                if (metadataInput.basketball() == null) {
                    throw new IllegalArgumentException(
                            "Basketball metadata expected for sport type BASKETBALL but got: " + metadataInput);
                }
                BasketballIndividualMetadata metadata = basketballIndividualMetadataRepository
                        .findByIndividualParticipant_Id(individualParticipantId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "basketball-individual-metadata", "individualParticipantId", individualParticipantId));
                metadata.setScore(metadataInput.basketball().score());
                yield basketballIndividualMetadataRepository.save(metadata);
            }
            case TENNIS -> {
                if (metadataInput.tennis() == null) {
                    throw new IllegalArgumentException(
                            "Tennis metadata expected for sport type TENNIS but got: " + metadataInput);
                }
                TennisIndividualMetadata metadata = tennisIndividualMetadataRepository
                        .findByIndividualParticipant_Id(individualParticipantId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "tennis-individual-metadata", "individualParticipantId", individualParticipantId));
                metadata.setSetsWon(metadataInput.tennis().setsWon());

                // Replace sets: clear existing and add new ones
                metadata.getSets().clear();
                int setNumber = 1;
                for (TennisSetScoreInputGraphQLDto setInput :
                        metadataInput.tennis().sets()) {
                    TennisSetScore setScore = new TennisSetScore();
                    setScore.setSetNumber(setNumber++);
                    setScore.setGamesWon(setInput.gamesWon());
                    setScore.setTiebreakPoints(setInput.tiebreakPoints());
                    setScore.setTennisIndividualMetadata(metadata);
                    metadata.getSets().add(setScore);
                }
                yield tennisIndividualMetadataRepository.save(metadata);
            }
            case PICKLEBALL -> {
                if (metadataInput.pickleball() == null) {
                    throw new IllegalArgumentException(
                            "Pickleball metadata expected for sport type PICKLEBALL but got: " + metadataInput);
                }
                PickleballIndividualMetadata metadata = pickleballIndividualMetadataRepository
                        .findByIndividualParticipant_Id(individualParticipantId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "pickleball-individual-metadata", "individualParticipantId", individualParticipantId));
                metadata.setGamesWon(metadataInput.pickleball().gamesWon());

                // Replace games: clear existing and add new ones
                metadata.getGames().clear();
                int gameNumber = 1;
                for (PickleballGameScoreInputGraphQLDto gameInput :
                        metadataInput.pickleball().games()) {
                    PickleballGameScore gameScore = new PickleballGameScore();
                    gameScore.setGameNumber(gameNumber++);
                    gameScore.setPointsScored(gameInput.pointsScored());
                    gameScore.setPickleballIndividualMetadata(metadata);
                    metadata.getGames().add(gameScore);
                }
                yield pickleballIndividualMetadataRepository.save(metadata);
            }
            default ->
                throw new UnsupportedOperationException(
                        "Individual metadata update not supported for sport type: " + sportType);
        };
    }
}
