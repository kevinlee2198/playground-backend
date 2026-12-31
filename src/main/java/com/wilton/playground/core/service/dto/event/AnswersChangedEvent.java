package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.core.domain.GameAnswer;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AnswersChangedEvent(
        UUID eventId, Long changedById, GameAnswer answer, Map<Long, List<Long>> gameIdsByAccount) {

    public static AnswersChangedEvent movedUp(Map<Long, List<Long>> gameIdsByAccount) {
        return new AnswersChangedEvent(UUID.randomUUID(), null, GameAnswer.IN, gameIdsByAccount);
    }

    public static AnswersChangedEvent by(Long actorId, GameAnswer answer, Map<Long, List<Long>> gameIdsByAccount) {
        return new AnswersChangedEvent(UUID.randomUUID(), actorId, answer, gameIdsByAccount);
    }
}
