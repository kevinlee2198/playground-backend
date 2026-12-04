package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.event.WaitlistPromotedEvent;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Component
class OccurrenceWaitlist {

    private final ApplicationEventPublisher eventPublisher;
    private final GroupMembershipRepository membershipRepository;

    @Autowired
    OccurrenceWaitlist(ApplicationEventPublisher eventPublisher, GroupMembershipRepository membershipRepository) {
        this.eventPublisher = eventPublisher;
        this.membershipRepository = membershipRepository;
    }

    static int partySize(OccurrenceRsvp rsvp) {
        return rsvp.getGuestName() == null ? 1 : 2;
    }

    static int yesCount(Collection<OccurrenceRsvp> rows, OccurrenceRsvp self) {
        int count = 0;
        for (OccurrenceRsvp row : rows) {
            if (row != self && row.getStatus() == RsvpStatus.YES) {
                count += partySize(row);
            }
        }
        return count;
    }

    RsvpStatus effectiveYes(GameSeries series, Collection<OccurrenceRsvp> rows, OccurrenceRsvp self) {
        Integer cap = series.getMaxParticipants();
        if (cap == null) {
            return RsvpStatus.YES;
        }
        return partySize(self) <= cap - yesCount(rows, self) ? RsvpStatus.YES : RsvpStatus.WAITLIST;
    }

    List<OccurrenceRsvp> promoteUpToCap(
            GameSeries series, LocalDate date, Collection<OccurrenceRsvp> rows, Long gameId, Instant now) {
        Integer cap = series.getMaxParticipants();
        int held = yesCount(rows, null);
        List<OccurrenceRsvp> promoted = new ArrayList<>();
        List<OccurrenceRsvp> queue = rows.stream()
                .filter(row -> row.getStatus() == RsvpStatus.WAITLIST)
                .sorted(Comparator.comparing(OccurrenceRsvp::getWaitlistedAt).thenComparing(OccurrenceRsvp::getId))
                .toList();
        for (OccurrenceRsvp row : queue) {
            int size = partySize(row);
            if (cap != null && held + size > cap) {
                continue;
            }
            if (membershipRepository
                    .findByGroupIdAndUserIdAndDepartedAtIsNull(series.getGroupId(), row.getUserId())
                    .isEmpty()) {
                continue;
            }
            row.changeStatus(RsvpStatus.YES, now);
            held += size;
            promoted.add(row);
            eventPublisher.publishEvent(new WaitlistPromotedEvent(series.getId(), date, row.getUserId(), gameId));
        }
        return promoted;
    }
}
