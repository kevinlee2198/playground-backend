package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.repository.sport.baseball.BaseballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.soccer.SoccerGameMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisGameMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballGameMetadataRepository;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.BeanUtils;

class ParticipationRuleTest {

    @Mock
    private BaseballGameMetadataRepository baseballGameMetadataRepository;

    @Mock
    private BasketballGameMetadataRepository basketballGameMetadataRepository;

    @Mock
    private TennisGameMetadataRepository tennisGameMetadataRepository;

    @Mock
    private FootballGameMetadataRepository footballGameMetadataRepository;

    @Mock
    private PickleballGameMetadataRepository pickleballGameMetadataRepository;

    @Mock
    private VolleyballGameMetadataRepository volleyballGameMetadataRepository;

    @Mock
    private SoccerGameMetadataRepository soccerGameMetadataRepository;

    private GameMetadataServiceImpl gameMetadataService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(baseballGameMetadataRepository.save(any(BaseballGameMetadata.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(basketballGameMetadataRepository.save(any(BasketballGameMetadata.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(tennisGameMetadataRepository.save(any(TennisGameMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
        when(footballGameMetadataRepository.save(any(FootballGameMetadata.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(pickleballGameMetadataRepository.save(any(PickleballGameMetadata.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(volleyballGameMetadataRepository.save(any(VolleyballGameMetadata.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(soccerGameMetadataRepository.save(any(SoccerGameMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
        gameMetadataService = new GameMetadataServiceImpl(
                baseballGameMetadataRepository,
                basketballGameMetadataRepository,
                tennisGameMetadataRepository,
                footballGameMetadataRepository,
                pickleballGameMetadataRepository,
                volleyballGameMetadataRepository,
                soccerGameMetadataRepository);
    }

    @Test
    void everyFormatOfEverySport_matchesItsMetadataEntity() {
        for (GameMetadataRequest request : everyFormatOfEverySport()) {
            GameMetadataEntity stored = gameMetadataService.createGameMetadata(new Game(), request);
            assertThat(ParticipationRule.of(request))
                    .as(request.toString())
                    .isEqualTo(new ParticipationRule(stored.getParticipationType(), stored.getMaxTeamSize()));
        }
    }

    @Test
    void onlySinglesIsPlayedWithoutTeams_andOnlyDoublesLimitsATeam() {
        for (GameMetadataRequest request : everyFormatOfEverySport()) {
            boolean singles = request.toString().contains("format=SINGLES");
            boolean doubles = request.toString().contains("format=DOUBLES");

            assertThat(ParticipationRule.of(request))
                    .as(request.toString())
                    .isEqualTo(new ParticipationRule(
                            singles ? ParticipationType.INDIVIDUAL : ParticipationType.TEAM, doubles ? 2 : null));
        }
    }

    private static List<GameMetadataRequest> everyFormatOfEverySport() {
        List<GameMetadataRequest> requests = new ArrayList<>();
        for (Class<?> sport : GameMetadataRequest.class.getPermittedSubclasses()) {
            RecordComponent[] settings = sport.getRecordComponents();
            Class<?> first = settings[0].getType();
            Object[] formats = first.isEnum() ? first.getEnumConstants() : new Object[1];
            for (Object format : formats) {
                Object[] values = new Object[settings.length];
                values[0] = format;
                requests.add((GameMetadataRequest)
                        BeanUtils.instantiateClass(BeanUtils.getResolvableConstructor(sport), values));
            }
        }
        return requests;
    }
}
