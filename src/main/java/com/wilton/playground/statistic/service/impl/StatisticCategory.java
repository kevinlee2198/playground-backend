package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.repository.StatisticRepository;

record StatisticCategory<T extends AbstractStatistic>(
        String resourceName, StatCategory statCategory, StatSheet<T> sheet, StatisticRepository<T> repository) {}
