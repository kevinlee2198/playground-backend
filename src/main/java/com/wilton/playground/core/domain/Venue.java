package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import com.wilton.playground.common.domain.geo.Address;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.locationtech.jts.geom.Point;

@Entity
@Table(name = "venue")
public class Venue extends AbstractTimestampEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "venue_seq_gen")
    @SequenceGenerator(name = "venue_seq_gen", sequenceName = "venue_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @Column(name = "name")
    private String name;

    @Embedded
    private Address address;

    @Column(name = "geo", columnDefinition = "geography(Point, 4326)")
    private Point geo;

    protected Venue() {}

    public Venue(String name, Address address, Point geo) {
        this.name = name;
        this.address = address;
        this.geo = geo;
    }

    @Override
    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Address getAddress() {
        return address;
    }

    public Point getGeo() {
        return geo;
    }
}
