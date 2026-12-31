package com.wilton.playground.league.casual.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import com.wilton.playground.user.domain.Person;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

@Entity
@Table(name = "series_regular")
public class SeriesRegular extends AbstractTimestampEntity<SeriesRegularId> {

    @EmbeddedId
    private SeriesRegularId id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id", insertable = false, updatable = false)
    private Person person;

    @NotNull
    @Column(name = "since", updatable = false)
    private Instant since;

    protected SeriesRegular() {}

    public SeriesRegular(Long seriesId, Person person, Instant since) {
        this.id = new SeriesRegularId(seriesId, person.getId());
        this.person = person;
        this.since = since;
    }

    @Override
    public SeriesRegularId getId() {
        return id;
    }

    public Person getPerson() {
        return person;
    }
}
