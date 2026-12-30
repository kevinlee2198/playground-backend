package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.user.domain.Person;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

@Entity
@Table(name = "game_athlete")
public class GameAthlete extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_athlete_seq_gen")
    @SequenceGenerator(name = "game_athlete_seq_gen", sequenceName = "game_athlete_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id", updatable = false)
    private Game game;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "side_id")
    private GameSide side;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id")
    private Person person;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "plays", insertable = false, updatable = false)
    private boolean plays;

    protected GameAthlete() {}

    public GameAthlete(GameSide side, Person person) {
        this(side, person, null);
    }

    public GameAthlete(GameSide side, Person person, UUID requestId) {
        this.game = side.getGame();
        this.side = side;
        this.person = person;
        this.requestId = requestId;
    }

    public void moveTo(GameSide otherSide) {
        this.side = otherSide;
    }

    public Long getId() {
        return id;
    }

    public Game getGame() {
        return game;
    }

    public GameSide getSide() {
        return side;
    }

    public Person getPerson() {
        return person;
    }

    public boolean isPlays() {
        return plays;
    }
}
