package com.wilton.playground.core.domain;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "game_reminder_sent")
public class GameReminderSent {

    @EmbeddedId
    private GameReminderSentId id;

    protected GameReminderSent() {}
}
