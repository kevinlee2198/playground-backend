package com.wilton.playground.league.casual.service;

import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import java.time.Instant;
import java.util.List;

public interface OccurrenceNotificationService {

    List<OccurrenceNotificationUnit> findDueUpcoming(Instant now);

    List<OccurrenceNotificationUnit> findDueReminders(Instant now);

    boolean sendUpcoming(OccurrenceNotificationUnit unit, Instant now);

    boolean sendReminder(OccurrenceNotificationUnit unit, Instant now);

    void forgetReminder(Long gameId);
}
