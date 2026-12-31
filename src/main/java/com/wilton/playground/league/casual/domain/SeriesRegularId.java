package com.wilton.playground.league.casual.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;

@Embeddable
public record SeriesRegularId(
        @Column(name = "series_id") Long seriesId,
        @Column(name = "person_id") Long personId) implements Serializable {}
