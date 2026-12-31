package com.wilton.playground.core.service.impl;

import java.util.List;

record Settled(Long gameId, List<Long> movedUpIds, boolean hasAPlaceForWhoWaits) {

    static Settled withoutNews(Long gameId) {
        return new Settled(gameId, List.of(), false);
    }
}
