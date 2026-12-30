package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.service.dto.AnswerCount;
import com.wilton.playground.core.service.dto.AnswersOfGame;

public record GameAnswersGraphQLDto(AnswersOfGame answers) {

    public AnswerCount count() {
        return answers.count();
    }

    public int waitingCount() {
        return answers.waitingCount();
    }
}
