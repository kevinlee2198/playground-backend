package com.wilton.playground.report.domain;

import com.wilton.playground.common.shared.ReportPart;
import com.wilton.playground.common.shared.ReportedLine;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;

@Embeddable
public record ReportLine(
        @Enumerated(EnumType.STRING) @Column(name = "part") ReportPart part,
        @Column(name = "text") String text,
        @Column(name = "author_id") Long authorId,
        @Column(name = "written_at") Instant writtenAt) {

    static ReportLine of(ReportedLine line) {
        return new ReportLine(line.part(), line.text(), line.authorId(), line.writtenAt());
    }
}
