package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * Somebody who plays, with or without an account. The row without a {@code source} is the account's own, made with it;
 * every other row began as a name somebody typed in.
 */
@Entity
@Table(name = "person")
public class Person extends AbstractAuditingEntity<Long> {

    public static final int MAX_NAME_LENGTH = 50;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "person_seq_gen")
    @SequenceGenerator(name = "person_seq_gen", sequenceName = "person_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "name")
    private String name;

    @Column(name = "added_by_user_id")
    private Long addedByUserId;

    @Column(name = "source")
    @Enumerated(value = EnumType.STRING)
    private PersonSource source;

    protected Person() {}

    public static Person ofAccount(Long userId) {
        Person person = new Person();
        person.userId = userId;
        return person;
    }

    public static Person guest(String name, Long addedByUserId) {
        return typedIn(name, addedByUserId, PersonSource.ORGANIZER);
    }

    public static Person member(String name, Long addedByUserId) {
        return typedIn(name, addedByUserId, PersonSource.MEMBER);
    }

    private static Person typedIn(String name, Long addedByUserId, PersonSource source) {
        Person person = new Person();
        person.name = name;
        person.addedByUserId = addedByUserId;
        person.source = source;
        return person;
    }

    /** Whether both are the same row, or belong to the same account: an account can have taken a typed name. */
    public boolean isSameAs(Person other) {
        return id != null && id.equals(other.getId()) || userId != null && userId.equals(other.getUserId());
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getAddedByUserId() {
        return addedByUserId;
    }

    public PersonSource getSource() {
        return source;
    }
}
