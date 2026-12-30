package com.wilton.playground.report.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "report_action")
public class ReportAction {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "report_action_seq_gen")
    @SequenceGenerator(name = "report_action_seq_gen", sequenceName = "report_action_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @Column(name = "case_id")
    private Long caseId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision")
    private ReportDecision decision;

    @Column(name = "decided_by_id")
    private Long decidedById;

    @Column(name = "created_date")
    private Instant createdDate;

    protected ReportAction() {}

    public ReportAction(Long caseId, ReportDecision decision, Long decidedById) {
        this.caseId = caseId;
        this.decision = decision;
        this.decidedById = decidedById;
        this.createdDate = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getCaseId() {
        return caseId;
    }

    public ReportDecision getDecision() {
        return decision;
    }

    public Long getDecidedById() {
        return decidedById;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }
}
