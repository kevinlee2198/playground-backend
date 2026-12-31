package com.wilton.playground.core.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.io.Serializable;

@Embeddable
public record GameReminderSentId(
        @Column(name = "game_id") Long gameId,

        @Enumerated(EnumType.STRING) @Column(name = "kind") GameReminderKind kind)
        implements Serializable {}
