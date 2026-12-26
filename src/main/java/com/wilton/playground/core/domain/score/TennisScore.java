package com.wilton.playground.core.domain.score;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.hibernate.annotations.ListIndexBase;

@Entity
@Table(name = "tennis_score")
public non-sealed class TennisScore extends SideScore {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tennis_score_seq_gen")
    @SequenceGenerator(name = "tennis_score_seq_gen", sequenceName = "tennis_score_seq", allocationSize = 50)
    private Long id;

    @Column(name = "sets_won", nullable = false)
    private int setsWon;

    @ElementCollection
    @CollectionTable(name = "tennis_score_set", joinColumns = @JoinColumn(name = "tennis_score_id"))
    @OrderColumn(name = "set_number")
    @ListIndexBase(1)
    private List<TennisSet> sets = new ArrayList<>();

    protected TennisScore() {}

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public int total() {
        return setsWon;
    }

    public List<TennisSet> getSets() {
        return Collections.unmodifiableList(sets);
    }

    public void change(int setsWon, List<TennisSet> sets) {
        this.setsWon = setsWon;
        this.sets.clear();
        this.sets.addAll(sets);
    }
}
