package com.wilton.playground.game.statistic.service.impl;

import com.wilton.playground.game.service.GameService;
import com.wilton.playground.domain.statistic.StatisticEntityId;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.game.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.game.statistic.service.impl.BasketballBoxScoreServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

public class BasketballBoxScoreServiceImplTest {
    private AutoCloseable closeable;
    private BasketballBoxScoreServiceImpl basketballBoxScoreService;
    @Mock
    private BasketballBoxScoreRepository basketballBoxScoreRepository;
    @Mock
    private GameService gameService;
    @Mock
    private ConversionService conversionService;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        basketballBoxScoreService = new BasketballBoxScoreServiceImpl(basketballBoxScoreRepository, gameService, conversionService);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetAllBoxScores_empty() {
        basketballBoxScoreService.getBoxScores(Collections.emptyList(), Collections.emptyList(), Pageable.unpaged());
    }

    @Test
    public void testGetAllBoxScores() {
        BasketballBoxScore boxScore1 = new BasketballBoxScore();
        boxScore1.setId(new StatisticEntityId(5L, 6L));
        BasketballBoxScore boxScore2 = new BasketballBoxScore();
        boxScore2.setId(new StatisticEntityId(7L, 6L));
        when(basketballBoxScoreRepository.findAllByGame_IdInAndPlayer_IdIn(anyList(), anyList(), any()))
                .thenReturn(new PageImpl<>(List.of(boxScore1, boxScore2)));
        Page<BasketballBoxScore> boxScorePage = basketballBoxScoreService.getBoxScores(List.of(5L, 6L), Collections.singletonList(6L), Pageable.unpaged());
        assertEquals(2, boxScorePage.getTotalElements());
    }
}
