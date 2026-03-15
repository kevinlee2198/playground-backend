package com.wilton.playground.statistic.listener.dto;

import java.util.List;

public record BasketballScoreChangeApplicationEvent(Long gameId, List<Long> boxScoreIds) {}
