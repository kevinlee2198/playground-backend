package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.ReportKind;

public record ReportSubjectInputGraphQLDto(Long userId, Long gameId, Long chatMessageId, Long gameMediaId) {

    public ReportKind kind() {
        if (userId != null) {
            return ReportKind.PERSON;
        }
        if (gameId != null) {
            return ReportKind.GAME;
        }
        return chatMessageId != null ? ReportKind.CHAT_MESSAGE : ReportKind.GAME_MEDIA;
    }

    public Long id() {
        return switch (kind()) {
            case PERSON -> userId;
            case GAME -> gameId;
            case CHAT_MESSAGE -> chatMessageId;
            case GAME_MEDIA -> gameMediaId;
        };
    }
}
