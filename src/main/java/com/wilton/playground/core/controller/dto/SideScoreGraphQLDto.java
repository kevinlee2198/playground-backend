package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.TennisSet;
import java.util.List;

public sealed interface SideScoreGraphQLDto {

    record Points(int points) implements SideScoreGraphQLDto {}

    record Sets(int setsWon, List<SetPoints> sets) implements SideScoreGraphQLDto {}

    record Tennis(int setsWon, List<TennisSet> sets) implements SideScoreGraphQLDto {}
}
