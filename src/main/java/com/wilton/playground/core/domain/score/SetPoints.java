package com.wilton.playground.core.domain.score;

import jakarta.persistence.Embeddable;

@Embeddable
public record SetPoints(int points) {}
