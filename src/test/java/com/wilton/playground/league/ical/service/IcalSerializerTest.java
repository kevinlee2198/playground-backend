package com.wilton.playground.league.ical.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.ical.service.dto.IcalCalendar;
import com.wilton.playground.league.ical.service.dto.IcalEvent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class IcalSerializerTest {

    private static final Instant DTSTAMP = Instant.parse("2026-04-20T12:00:00.123Z");

    private final IcalSerializer serializer = new IcalSerializer();

    private static String crlf(String... lines) {
        return String.join("\r\n", lines) + "\r\n";
    }

    private static IcalEvent event(String summary, String location) {
        return new IcalEvent(
                "game-1@sports-playground.fyi",
                Instant.parse("2026-04-21T23:00:00Z"),
                Instant.parse("2026-04-22T00:30:00Z"),
                summary,
                "League",
                location,
                "http://x/game/1",
                false);
    }

    @Test
    void goldenTwoEventCalendar() {
        IcalCalendar calendar = new IcalCalendar(
                "Tuesday Hoops",
                "America/New_York",
                List.of(
                        new IcalEvent(
                                "game-1@sports-playground.fyi",
                                Instant.parse("2026-04-21T23:00:00Z"),
                                Instant.parse("2026-04-22T00:30:00Z"),
                                "Red vs Blue — Basketball",
                                "League · Spring\n\nOpen in Playground: http://x/game/1",
                                "Rec Center, Main St",
                                "http://x/game/1",
                                false),
                        new IcalEvent(
                                "series-3-2026-04-28@sports-playground.fyi",
                                Instant.parse("2026-04-28T23:00:00Z"),
                                Instant.parse("2026-04-29T00:30:00Z"),
                                "Cancelled: Tuesday Run — Basketball",
                                "Tuesday Hoops\n\nOpen in Playground: http://x/group/hoops",
                                null,
                                "http://x/group/hoops",
                                true)));

        assertThat(serializer.serialize(calendar, DTSTAMP))
                .isEqualTo(crlf(
                        "BEGIN:VCALENDAR",
                        "VERSION:2.0",
                        "PRODID:-//Playground//Leagues//EN",
                        "CALSCALE:GREGORIAN",
                        "METHOD:PUBLISH",
                        "X-WR-CALNAME:Tuesday Hoops",
                        "X-WR-TIMEZONE:America/New_York",
                        "REFRESH-INTERVAL;VALUE=DURATION:PT1H",
                        "X-PUBLISHED-TTL:PT1H",
                        "BEGIN:VEVENT",
                        "UID:game-1@sports-playground.fyi",
                        "DTSTAMP:20260420T120000Z",
                        "DTSTART:20260421T230000Z",
                        "DTEND:20260422T003000Z",
                        "SUMMARY:Red vs Blue — Basketball",
                        "DESCRIPTION:League · Spring\\n\\nOpen in Playground: http://x/game/1",
                        "LOCATION:Rec Center\\, Main St",
                        "URL:http://x/game/1",
                        "STATUS:CONFIRMED",
                        "END:VEVENT",
                        "BEGIN:VEVENT",
                        "UID:series-3-2026-04-28@sports-playground.fyi",
                        "DTSTAMP:20260420T120000Z",
                        "DTSTART:20260428T230000Z",
                        "DTEND:20260429T003000Z",
                        "SUMMARY:Cancelled: Tuesday Run — Basketball",
                        "DESCRIPTION:Tuesday Hoops\\n\\nOpen in Playground: http://x/group/hoops",
                        "URL:http://x/group/hoops",
                        "STATUS:CANCELLED",
                        "END:VEVENT",
                        "END:VCALENDAR"));
    }

    @Test
    void goldenEmptyCalendar() {
        assertThat(serializer.serialize(IcalCalendar.empty(), DTSTAMP))
                .isEqualTo(crlf(
                        "BEGIN:VCALENDAR",
                        "VERSION:2.0",
                        "PRODID:-//Playground//Leagues//EN",
                        "CALSCALE:GREGORIAN",
                        "METHOD:PUBLISH",
                        "X-WR-CALNAME:Playground",
                        "X-WR-TIMEZONE:UTC",
                        "REFRESH-INTERVAL;VALUE=DURATION:PT1H",
                        "X-PUBLISHED-TTL:PT1H",
                        "END:VCALENDAR"));
    }

    @Nested
    class Escaping {

        @Test
        void escapesTextSpecials_andDropsBareCarriageReturns() {
            assertThat(IcalSerializer.escape("a\\b;c,d\ne\r\nf")).isEqualTo("a\\\\b\\;c\\,d\\ne\\nf");
        }

        @Test
        void calendarNameIsEscaped() {
            IcalCalendar calendar = new IcalCalendar("Hoops; Tues, 7pm", "UTC", List.of());

            assertThat(serializer.serialize(calendar, DTSTAMP)).contains("\r\nX-WR-CALNAME:Hoops\\; Tues\\, 7pm\r\n");
        }

        @Test
        void urlAndUidAreNotEscaped() {
            IcalEvent event =
                    new IcalEvent("a,b@x", DTSTAMP, DTSTAMP.plusSeconds(60), "S", "D", null, "http://x/?a=1,2", false);
            IcalCalendar calendar = new IcalCalendar("C", "UTC", List.of(event));

            String output = serializer.serialize(calendar, DTSTAMP);

            assertThat(output).contains("\r\nUID:a,b@x\r\n").contains("\r\nURL:http://x/?a=1,2\r\n");
        }
    }

    @Nested
    class Folding {

        @Test
        void longLineFoldsAt75Octets_andUnfoldsToTheOriginal() {
            String summary = "x".repeat(100);
            IcalCalendar calendar = new IcalCalendar("C", "UTC", List.of(event(summary, null)));

            String output = serializer.serialize(calendar, DTSTAMP);

            assertThat(output.split("\r\n"))
                    .allSatisfy(line -> assertThat(line.getBytes(StandardCharsets.UTF_8).length)
                            .isLessThanOrEqualTo(75));
            assertThat(output.replace("\r\n ", "")).contains("\r\nSUMMARY:" + summary + "\r\n");
            assertThat(output).contains("\r\nSUMMARY:" + "x".repeat(67) + "\r\n " + "x".repeat(33) + "\r\n");
        }

        @Test
        void multiByteCharacterAtTheBoundaryMovesWholeToTheNextLine() {
            // "SUMMARY:" (8) + 66 = 74 octets; "é" is 2 octets and would end at 76.
            String summary = "a".repeat(66) + "é";
            IcalCalendar calendar = new IcalCalendar("C", "UTC", List.of(event(summary, null)));

            String output = serializer.serialize(calendar, DTSTAMP);

            assertThat(output).contains("\r\nSUMMARY:" + "a".repeat(66) + "\r\n é\r\n");
        }
    }
}
