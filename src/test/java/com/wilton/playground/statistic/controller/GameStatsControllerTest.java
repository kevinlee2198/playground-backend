package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.StatCategory;
import org.junit.jupiter.api.Test;

class GameStatsControllerTest {

    @Test
    void everyCategory_hasARowType() {
        assertThat(GameStatsController.ROW_TYPES).containsOnlyKeys(StatCategory.values());
    }
}
