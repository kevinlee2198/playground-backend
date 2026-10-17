package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.OccurrenceNotificationSentRepository;
import com.wilton.playground.league.casual.repository.OccurrenceRsvpRepository;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Materialized;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Unmaterialized;
import com.wilton.playground.league.shared.service.NotificationRecipients;
import com.wilton.playground.league.shared.service.ReminderWindows;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OccurrenceNotificationServiceImpl implements OccurrenceNotificationService {

    private static final Logger log = LoggerFactory.getLogger(OccurrenceNotificationServiceImpl.class);

    private final GameSeriesRepository gameSeriesRepository;
    private final GroupRepository groupRepository;
    private final GameRepository gameRepository;
    private final OccurrenceRsvpRepository occurrenceRsvpRepository;
    private final OccurrenceNotificationSentRepository sentRepository;
    private final SeriesOccurrenceCalculator occurrenceCalculator;
    private final NotificationRecipients recipients;
    private final NotificationPublisher notificationPublisher;

    @Autowired
    public OccurrenceNotificationServiceImpl(
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            GameRepository gameRepository,
            OccurrenceRsvpRepository occurrenceRsvpRepository,
            OccurrenceNotificationSentRepository sentRepository,
            SeriesOccurrenceCalculator occurrenceCalculator,
            NotificationRecipients recipients,
            NotificationPublisher notificationPublisher) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.groupRepository = groupRepository;
        this.gameRepository = gameRepository;
        this.occurrenceRsvpRepository = occurrenceRsvpRepository;
        this.sentRepository = sentRepository;
        this.occurrenceCalculator = occurrenceCalculator;
        this.recipients = recipients;
        this.notificationPublisher = notificationPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OccurrenceNotificationUnit> findDueUpcoming(Instant now) {
        return findDue(now.plus(ReminderWindows.REMINDER_LEAD), now.plus(ReminderWindows.UPCOMING_LEAD));
    }

    @Override
    @Transactional(readOnly = true)
    public List<OccurrenceNotificationUnit> findDueReminders(Instant now) {
        return findDue(now, now.plus(ReminderWindows.REMINDER_LEAD));
    }

    @Override
    @Transactional
    public boolean sendUpcoming(OccurrenceNotificationUnit unit, Instant now) {
        return send(unit, now, NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING);
    }

    @Override
    @Transactional
    public boolean sendReminder(OccurrenceNotificationUnit unit, Instant now) {
        return send(unit, now, NotificationTemplate.GAME_SERIES_OCCURRENCE_REMINDER);
    }

    /** Units starting in {@code (after, atOrBefore]}: unmaterialized dates of ACTIVE series, then games. */
    private List<OccurrenceNotificationUnit> findDue(Instant after, Instant atOrBefore) {
        List<OccurrenceNotificationUnit> units = new ArrayList<>();
        Map<Long, String> timezoneByGroupId = new HashMap<>();
        for (GameSeries series : gameSeriesRepository.findByStatus(GameSeriesStatus.ACTIVE)) {
            String timezone = timezoneByGroupId.computeIfAbsent(series.getGroupId(), this::timezoneOf);
            if (timezone == null) {
                continue;
            }
            try {
                for (LocalDate date : dueUnmaterializedDates(series, timezone, after, atOrBefore)) {
                    units.add(new Unmaterialized(series.getId(), date));
                }
            } catch (RuntimeException e) {
                // One broken series (e.g. an rrule that no longer validates) must not block the rest.
                log.warn("Skipping series {} this run: {}", series.getId(), e.getMessage());
            }
        }
        for (Game game :
                gameRepository
                        .findBySourceSeriesIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                                GameStatus.SCHEDULED, after, atOrBefore)) {
            units.add(new Materialized(game.getId()));
        }
        return units;
    }

    private List<LocalDate> dueUnmaterializedDates(
            GameSeries series, String timezone, Instant after, Instant atOrBefore) {
        ZoneId zone = ZoneId.of(timezone);
        List<LocalDate> dates = occurrenceCalculator
                .occurrenceDates(
                        series, timezone, LocalDate.ofInstant(after, zone), LocalDate.ofInstant(atOrBefore, zone))
                .stream()
                .filter(date -> !series.isSkipped(date))
                .filter(date -> {
                    Instant start = occurrenceCalculator.startInstant(series, timezone, date);
                    return start.isAfter(after) && !start.isAfter(atOrBefore);
                })
                .toList();
        if (dates.isEmpty()) {
            return dates;
        }
        // Materialized dates are found through their game instead (its start may have moved).
        Set<LocalDate> materialized =
                gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(series.getId(), dates).stream()
                        .map(Game::getSourceOccurrenceDate)
                        .collect(Collectors.toSet());
        return dates.stream().filter(date -> !materialized.contains(date)).toList();
    }

    private boolean send(OccurrenceNotificationUnit unit, Instant now, NotificationTemplate template) {
        DueOccurrence due =
                switch (unit) {
                    case Unmaterialized u -> resolve(u);
                    case Materialized m -> resolve(m);
                };
        if (due == null || !inWindow(template, due.start(), now)) {
            return false;
        }
        if (sentRepository.claim(due.seriesId(), due.occurrenceDate(), template.name()) == 0) {
            return false;
        }
        Set<Long> recipientIds = recipientsOf(due, template);
        log.debug(
                "{} for series {} on {}: {} recipient(s)",
                template,
                due.seriesId(),
                due.occurrenceDate(),
                recipientIds.size());
        if (!recipientIds.isEmpty()) {
            Map<String, Object> tokens = new HashMap<>();
            tokens.put("seriesId", due.seriesId());
            tokens.put("occurrenceDate", due.occurrenceDate().toString());
            if (due.gameId() != null) {
                tokens.put("gameId", due.gameId());
            }
            notificationPublisher.publish(recipientIds.stream()
                    .map(recipientId -> CreateNotificationRequest.builder()
                            .template(template)
                            .recipientId(recipientId)
                            .tokenMap(tokens)
                            .build())
                    .toList());
        }
        return true;
    }

    /** Re-checked inside the send transaction: the series may have ended, skipped or materialized the date. */
    private DueOccurrence resolve(Unmaterialized unit) {
        GameSeries series = gameSeriesRepository.findById(unit.seriesId()).orElse(null);
        LocalDate date = unit.occurrenceDate();
        if (series == null || series.getStatus() != GameSeriesStatus.ACTIVE || series.isSkipped(date)) {
            return null;
        }
        if (gameRepository
                .findBySourceSeriesIdAndSourceOccurrenceDate(series.getId(), date)
                .isPresent()) {
            return null;
        }
        String timezone = timezoneOf(series.getGroupId());
        if (timezone == null || !occurrenceCalculator.isOccurrence(series, timezone, date)) {
            return null;
        }
        return new DueOccurrence(
                series.getId(),
                series.getGroupId(),
                date,
                occurrenceCalculator.startInstant(series, timezone, date),
                null);
    }

    /** Re-checked inside the send transaction: the game may have been cancelled, started or moved. */
    private DueOccurrence resolve(Materialized unit) {
        Game game = gameRepository.findById(unit.gameId()).orElse(null);
        if (game == null || game.getSourceSeriesId() == null || game.getGameStatus() != GameStatus.SCHEDULED) {
            return null;
        }
        Long groupId =
                gameSeriesRepository.findGroupIdById(game.getSourceSeriesId()).orElse(null);
        if (groupId == null) {
            return null;
        }
        return new DueOccurrence(
                game.getSourceSeriesId(), groupId, game.getSourceOccurrenceDate(), game.getStartDate(), game.getId());
    }

    private static boolean inWindow(NotificationTemplate template, Instant start, Instant now) {
        return template == NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING
                ? ReminderWindows.inUpcomingWindow(start, now)
                : ReminderWindows.inReminderWindow(start, now);
    }

    /**
     * After materialization: the attendees (YES responders and the game's roster) — nobody else can
     * join. Before: #12 goes to every member who hasn't said NO; #13 to YES, MAYBE and members who
     * haven't answered. WAITLIST gets #12 (they may still get in) but never #13 (it implies a spot).
     */
    private Set<Long> recipientsOf(DueOccurrence due, NotificationTemplate template) {
        Set<Long> members = recipients.groupMembers(due.groupId());
        List<OccurrenceRsvp> liveRsvps =
                occurrenceRsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(
                        Set.of(due.seriesId()), Set.of(due.occurrenceDate()));

        if (due.gameId() != null) {
            Set<Long> attendees = usersAnswering(liveRsvps, Set.of(RsvpStatus.YES));
            attendees.retainAll(members);
            attendees.addAll(recipients.gameRosters(due.gameId()));
            return attendees;
        }
        Set<Long> result;
        if (template == NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING) {
            result = new HashSet<>(members);
            result.removeAll(usersAnswering(liveRsvps, Set.of(RsvpStatus.NO)));
        } else {
            Set<Long> answered = usersAnswering(liveRsvps, Set.of(RsvpStatus.values()));
            result = usersAnswering(liveRsvps, Set.of(RsvpStatus.YES, RsvpStatus.MAYBE));
            for (Long member : members) {
                if (!answered.contains(member)) {
                    result.add(member);
                }
            }
            result.retainAll(members);
        }
        return result;
    }

    private static Set<Long> usersAnswering(List<OccurrenceRsvp> rsvps, Set<RsvpStatus> statuses) {
        Set<Long> userIds = new HashSet<>();
        for (OccurrenceRsvp rsvp : rsvps) {
            if (statuses.contains(rsvp.getStatus())) {
                userIds.add(rsvp.getUserId());
            }
        }
        return userIds;
    }

    private String timezoneOf(Long groupId) {
        return groupRepository.findById(groupId).map(Group::getTimezone).orElse(null);
    }

    /** One occurrence resolved for sending; {@code gameId} is null before materialization. */
    private record DueOccurrence(Long seriesId, Long groupId, LocalDate occurrenceDate, Instant start, Long gameId) {}
}
