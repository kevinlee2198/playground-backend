package com.wilton.playground.common.shared;

import java.time.Instant;
import java.util.stream.Stream;
import org.springframework.util.StringUtils;

/** One text of a reported thing. The author and the time are given for chat messages only; a picture has no text. */
public record ReportedLine(ReportPart part, String text, Long authorId, Instant writtenAt) {

    /** The line for a text, or none where nothing was written. */
    public static Stream<ReportedLine> of(ReportPart part, String text) {
        return StringUtils.hasText(text) ? Stream.of(new ReportedLine(part, text, null, null)) : Stream.empty();
    }
}
