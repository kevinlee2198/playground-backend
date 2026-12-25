package com.wilton.playground.core.domain.score;

import jakarta.persistence.Embeddable;

@Embeddable
public record TennisSet(int games, Integer tiebreakPoints) {}
