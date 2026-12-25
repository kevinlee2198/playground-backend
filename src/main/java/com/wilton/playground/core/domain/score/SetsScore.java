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
@Table(name = "sets_score")
public non-sealed class SetsScore extends SideScore {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sets_score_seq_gen")
    @SequenceGenerator(name = "sets_score_seq_gen", sequenceName = "sets_score_seq", allocationSize = 50)
    private Long id;

    @Column(name = "sets_won", nullable = false)
    private int setsWon;

    @ElementCollection
    @CollectionTable(name = "sets_score_set", joinColumns = @JoinColumn(name = "sets_score_id"))
    @OrderColumn(name = "set_number")
    @ListIndexBase(1)
    private List<SetPoints> sets = new ArrayList<>();

    protected SetsScore() {}

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public int total() {
        return setsWon;
    }

    public List<SetPoints> getSets() {
        return Collections.unmodifiableList(sets);
    }

    public void change(int setsWon, List<SetPoints> sets) {
        this.setsWon = setsWon;
        this.sets.clear();
        this.sets.addAll(sets);
    }
}
