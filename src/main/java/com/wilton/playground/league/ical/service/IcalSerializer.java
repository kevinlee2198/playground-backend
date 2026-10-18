package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.service.dto.IcalCalendar;
import com.wilton.playground.league.ical.service.dto.IcalEvent;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/**
 * Writes an {@link IcalCalendar} as RFC 5545 text: CRLF line endings, TEXT values escaped, content
 * lines folded at 75 octets, date-times in UTC.
 */
@Component
public class IcalSerializer {

    private static final String CRLF = "\r\n";
    private static final int MAX_LINE_OCTETS = 75;
    private static final DateTimeFormatter UTC_DATE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    public String serialize(IcalCalendar calendar, Instant dtstamp) {
        StringBuilder out = new StringBuilder();
        line(out, "BEGIN:VCALENDAR");
        line(out, "VERSION:2.0");
        line(out, "PRODID:-//Playground//Leagues//EN");
        line(out, "CALSCALE:GREGORIAN");
        line(out, "METHOD:PUBLISH");
        line(out, "X-WR-CALNAME:" + escape(calendar.name()));
        line(out, "X-WR-TIMEZONE:" + calendar.timezone());
        // Honoured by Apple / Outlook; Google refreshes on its own schedule.
        line(out, "REFRESH-INTERVAL;VALUE=DURATION:PT1H");
        line(out, "X-PUBLISHED-TTL:PT1H");
        for (IcalEvent event : calendar.events()) {
            line(out, "BEGIN:VEVENT");
            line(out, "UID:" + event.uid());
            line(out, "DTSTAMP:" + UTC_DATE_TIME.format(dtstamp));
            line(out, "DTSTART:" + UTC_DATE_TIME.format(event.start()));
            line(out, "DTEND:" + UTC_DATE_TIME.format(event.end()));
            line(out, "SUMMARY:" + escape(event.summary()));
            line(out, "DESCRIPTION:" + escape(event.description()));
            if (event.location() != null) {
                line(out, "LOCATION:" + escape(event.location()));
            }
            line(out, "URL:" + event.url());
            line(out, "STATUS:" + (event.cancelled() ? "CANCELLED" : "CONFIRMED"));
            line(out, "END:VEVENT");
        }
        line(out, "END:VCALENDAR");
        return out.toString();
    }

    /** RFC 5545 §3.3.11 TEXT escaping. A bare CR has no TEXT escape, so it is dropped. */
    static String escape(String text) {
        return text.replace("\r", "")
                .replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\n", "\\n");
    }

    /**
     * Appends one content line, folded so no physical line exceeds 75 octets (§3.1). A continuation
     * starts with a space, which counts toward its 75; a multi-byte character is never split.
     */
    private static void line(StringBuilder out, String content) {
        int used = 0;
        for (int i = 0; i < content.length(); ) {
            int codePoint = content.codePointAt(i);
            int octets = utf8Length(codePoint);
            if (used + octets > MAX_LINE_OCTETS) {
                out.append(CRLF).append(' ');
                used = 1;
            }
            out.appendCodePoint(codePoint);
            used += octets;
            i += Character.charCount(codePoint);
        }
        out.append(CRLF);
    }

    private static int utf8Length(int codePoint) {
        if (codePoint < 0x80) {
            return 1;
        }
        if (codePoint < 0x800) {
            return 2;
        }
        return codePoint < 0x10000 ? 3 : 4;
    }
}
