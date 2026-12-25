package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.TennisSet;
import java.util.List;

public sealed interface SideScoreRequest {

    record Points(int points) implements SideScoreRequest {}

    record Sets(List<SetPoints> sets) implements SideScoreRequest {}

    record Tennis(List<TennisSet> sets) implements SideScoreRequest {}
}
