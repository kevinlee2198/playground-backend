package com.wilton.playground.report.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "report_case")
public class ReportCase {

    @Id
    @Column(name = "id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind")
    private ReportKind kind;

    @Column(name = "responsible_id")
    private Long responsibleId;

    protected ReportCase() {}

    public Long getId() {
        return id;
    }

    public ReportKind getKind() {
        return kind;
    }

    public Long getResponsibleId() {
        return responsibleId;
    }
}
