package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.core.domain.TeamInstance;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Volleyball-specific team participant metadata.
 */
@Entity
@Table(name = "volleyball_team_metadata")
public final class VolleyballTeamMetadata extends AbstractAuditingEntity<Long>
        implements TeamParticipantMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "team_instance_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private TeamInstance teamInstance;

    @Column(name = "sets_won", nullable = false)
    private int setsWon = 0;

    @OneToMany(mappedBy = "volleyballTeamMetadata", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("setNumber ASC")
    private List<VolleyballSetScore> sets = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public TeamInstance getTeamInstance() {
        return teamInstance;
    }

    public void setTeamInstance(TeamInstance teamInstance) {
        this.teamInstance = teamInstance;
    }

    public int getSetsWon() {
        return setsWon;
    }

    public void setSetsWon(int setsWon) {
        this.setsWon = setsWon;
    }

    public List<VolleyballSetScore> getSets() {
        return sets;
    }

    public void setSets(List<VolleyballSetScore> sets) {
        this.sets = sets;
    }
}
