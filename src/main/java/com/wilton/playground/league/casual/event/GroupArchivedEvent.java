package com.wilton.playground.league.casual.event;

import java.util.List;

public record GroupArchivedEvent(Long groupId, List<Long> cascadedSeriesIds) {}
