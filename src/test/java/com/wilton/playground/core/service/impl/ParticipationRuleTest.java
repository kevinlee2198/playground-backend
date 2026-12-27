package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.SoccerFormat;
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.repository.sport.baseball.BaseballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.soccer.SoccerGameMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisGameMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballGameMetadataRepository;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.SoccerGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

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
        List<GameMetadataRequest> requests = new ArrayList<>();
        for (TennisFormat format : TennisFormat.values()) {
            requests.add(new TennisGameMetadataRequest(format, null, null));
        }
        for (PickleballFormat format : PickleballFormat.values()) {
            requests.add(new PickleballGameMetadataRequest(format, null, null, null, null));
        }
        for (BasketballFormat format : BasketballFormat.values()) {
            requests.add(new BasketballGameMetadataRequest(format, null));
        }
        for (FootballFormat format : FootballFormat.values()) {
            requests.add(new FootballGameMetadataRequest(format, null));
        }
        for (VolleyballFormat format : VolleyballFormat.values()) {
            requests.add(new VolleyballGameMetadataRequest(format, null, null, null, null));
        }
        for (SoccerFormat format : SoccerFormat.values()) {
            requests.add(new SoccerGameMetadataRequest(format, null, null));
        }
        requests.add(new BaseballGameMetadataRequest(null));

        assertThat(requests)
                .hasSize(TennisFormat.values().length
                        + PickleballFormat.values().length
                        + BasketballFormat.values().length
                        + FootballFormat.values().length
                        + VolleyballFormat.values().length
                        + SoccerFormat.values().length
                        + 1);
        for (GameMetadataRequest request : requests) {
            GameMetadataEntity stored = gameMetadataService.createGameMetadata(new Game(), request);
            assertThat(ParticipationRule.of(request))
                    .as(request.toString())
                    .isEqualTo(new ParticipationRule(stored.getParticipationType(), stored.getMaxTeamSize()));
        }
    }
}
