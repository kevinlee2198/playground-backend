package com.wilton.playground.notification.controller.dto;

import com.wilton.playground.core.domain.GameAnswer;
import java.util.List;

public class YourAnswerChangedNotificationGraphQLDto extends NotificationGraphQLDto {
    private List<Long> gameIds;
    private GameAnswer answer;
    private Long changedById;

    public List<Long> getGameIds() {
        return gameIds;
    }

    public void setGameIds(List<Long> gameIds) {
        this.gameIds = gameIds;
    }

    public GameAnswer getAnswer() {
        return answer;
    }

    public void setAnswer(GameAnswer answer) {
        this.answer = answer;
    }

    public Long getChangedById() {
        return changedById;
    }

    public void setChangedById(Long changedById) {
        this.changedById = changedById;
    }
}
