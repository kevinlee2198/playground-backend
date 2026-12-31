package com.wilton.playground.league.casual.service;

import java.util.List;

public interface SeriesGames {

    void makeAhead(Long seriesId);

    List<Long> findIdsOfRunningSeries();
}
