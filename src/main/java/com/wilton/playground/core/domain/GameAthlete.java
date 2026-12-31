package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "side_id")
    private GameSide side;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id")
    private Person person;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Column(name = "answer")
    @Enumerated(EnumType.STRING)
    private GameAnswer answer;

    @Column(name = "waiting_since")
    private Instant waitingSince;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brought_by_athlete_id", updatable = false)
    private GameAthlete broughtBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invited_by_id", updatable = false)
    private PlaygroundUser invitedBy;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "plays", insertable = false, updatable = false)
    private boolean plays;

    protected GameAthlete() {}

    public GameAthlete(GameSide side, Person person) {
        this(side.getGame(), person, null);
        this.side = side;
    }

    public GameAthlete(Game game, Person person, UUID requestId) {
        this.game = game;
        this.person = person;
        this.requestId = requestId;
    }

    public static GameAthlete guestOf(GameAthlete host, Person guest, UUID requestId) {
        GameAthlete athlete = new GameAthlete(host.game, guest, requestId);
        athlete.broughtBy = host;
        return athlete;
    }

    public static GameAthlete invited(Game game, Person person, PlaygroundUser inviter) {
        GameAthlete athlete = new GameAthlete(game, person, null);
        athlete.invitedBy = inviter;
        return athlete;
    }

    public void passTo(Person otherRowOfTheAccount) {
        this.person = otherRowOfTheAccount;
    }

    public void moveTo(GameSide otherSide) {
        this.side = otherSide;
    }

    public void leaveSide() {
        this.side = null;
    }

    public boolean isOn(Long sideId) {
        return side != null && sideId.equals(side.getId());
    }

    public boolean isAsked() {
        return answer == null && !plays;
    }

    public void sayIn() {
        this.answer = GameAnswer.IN;
        this.waitingSince = null;
    }

    public void sayOut() {
        this.answer = GameAnswer.OUT;
        this.waitingSince = null;
    }

    public void askAgain() {
        this.answer = null;
        this.waitingSince = null;
    }

    public void waitSince(Instant now) {
        this.answer = GameAnswer.WAITING;
        this.waitingSince = now;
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

    public GameAnswer getAnswer() {
        return answer;
    }

    public Instant getWaitingSince() {
        return waitingSince;
    }

    public Long getBroughtById() {
        return broughtBy == null ? null : broughtBy.getId();
    }

    public Long getInvitedById() {
        return invitedBy == null ? null : invitedBy.getId();
    }

    public boolean isPlays() {
        return plays;
    }
}
