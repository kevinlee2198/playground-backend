package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.exception.GroupNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class SeriesTimeZones {

    private final GroupRepository groupRepository;

    @Autowired
    SeriesTimeZones(GroupRepository groupRepository) {
        this.groupRepository = groupRepository;
    }

    String zoneOf(GameSeries series) {
        return groupRepository
                .findById(series.getGroupId())
                .orElseThrow(() -> new GroupNotFoundException(series.getGroupId()))
                .getTimezone();
    }
}
