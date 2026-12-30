package com.wilton.playground.report.domain;

import com.wilton.playground.common.shared.ReportedThing;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "report")
public class Report {

    public static final int MAX_NOTE_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "report_seq_gen")
    @SequenceGenerator(name = "report_seq_gen", sequenceName = "report_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @Column(name = "case_id")
    private Long caseId;

    @Column(name = "number")
    private int number;

    @Column(name = "reporter_id")
    private Long reporterId;

    @Column(name = "request_id")
    private UUID requestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason")
    private ReportReason reason;

    @Column(name = "note")
    private String note;

    @Column(name = "file_key")
    private String fileKey;

    @Column(name = "file_type")
    private String fileType;

    @Column(name = "action_id")
    private Long actionId;

    @Column(name = "created_date")
    private Instant createdDate;

    @ElementCollection
    @CollectionTable(name = "report_line", joinColumns = @JoinColumn(name = "report_id"))
    @OrderColumn(name = "position")
    private List<ReportLine> lines = new ArrayList<>();

    protected Report() {}

    public Report(
            Long caseId,
            int number,
            Long reporterId,
            UUID requestId,
            ReportReason reason,
            String note,
            ReportedThing thing) {
        this.caseId = caseId;
        this.number = number;
        this.reporterId = reporterId;
        this.requestId = requestId;
        this.reason = reason;
        this.note = note;
        this.createdDate = Instant.now();
        thing.lines().stream().map(ReportLine::of).forEach(lines::add);
        if (thing.file() != null) {
            this.fileKey = thing.file().key();
            this.fileType = thing.file().mimeType();
        }
    }

    public Long getCaseId() {
        return caseId;
    }

    public int getNumber() {
        return number;
    }

    public Long getReporterId() {
        return reporterId;
    }

    public ReportReason getReason() {
        return reason;
    }

    public String getNote() {
        return note;
    }

    public String getFileKey() {
        return fileKey;
    }

    public String getFileType() {
        return fileType;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public List<ReportLine> getLines() {
        return List.copyOf(lines);
    }

    public void decidedBy(ReportAction action) {
        this.actionId = action.getId();
    }
}
