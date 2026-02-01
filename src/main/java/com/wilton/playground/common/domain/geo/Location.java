package com.wilton.playground.common.domain.geo;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(
        name = "location",
        uniqueConstraints = {@UniqueConstraint(columnNames = {"street", "city", "state", "postal_code", "country"})})
public class Location extends AbstractTimestampEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "location_seq_gen")
    @SequenceGenerator(name = "location_seq_gen", sequenceName = "location_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @Column(name = "name")
    private String name;

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "street", column = @Column(name = "street")),
        @AttributeOverride(name = "city", column = @Column(name = "city")),
        @AttributeOverride(name = "state", column = @Column(name = "state")),
        @AttributeOverride(name = "postalCode", column = @Column(name = "postal_code")),
        @AttributeOverride(name = "country", column = @Column(name = "country"))
    })
    private Address address;

    // todo - uncomment when db is stable enough to use add-ons
    //    @Column(columnDefinition = "geography(Point, 4326)")
    //    private Point geo;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Address getAddress() {
        return address;
    }

    public void setAddress(Address address) {
        this.address = address;
    }

    //    public Point getGeo() {
    //        return geo;
    //    }
    //
    //    public void setGeo(Point geo) {
    //        this.geo = geo;
    //    }
}
