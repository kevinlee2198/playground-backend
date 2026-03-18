package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.GameInvitationStatus;
import com.wilton.playground.common.domain.AbstractAuditingEntity;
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
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

@Entity
@Table(
        name = "game_invitation",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "game_invitation_game_invitee_uq",
                        columnNames = {"game_id", "invitee_id"}))
public class GameInvitation extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_invitation_seq_gen")
    @SequenceGenerator(name = "game_invitation_seq_gen", sequenceName = "game_invitation_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inviter_id")
    private PlaygroundUser inviter;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invitee_id")
    private PlaygroundUser invitee;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private GameInvitationStatus status;

    @Column(name = "accepted_date")
    private Instant acceptedDate;

    @Override
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Game getGame() {
        return game;
    }

    public void setGame(Game game) {
        this.game = game;
    }

    public PlaygroundUser getInviter() {
        return inviter;
    }

    public void setInviter(PlaygroundUser inviter) {
        this.inviter = inviter;
    }

    public PlaygroundUser getInvitee() {
        return invitee;
    }

    public void setInvitee(PlaygroundUser invitee) {
        this.invitee = invitee;
    }

    public GameInvitationStatus getStatus() {
        return status;
    }

    public void setStatus(GameInvitationStatus status) {
        this.status = status;
    }

    public Instant getAcceptedDate() {
        return acceptedDate;
    }

    public void setAcceptedDate(Instant acceptedDate) {
        this.acceptedDate = acceptedDate;
    }
}
