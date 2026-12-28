package com.wilton.playground.league.competition.service;

import java.time.Instant;
import java.util.List;

public interface LeagueGameReminderService {

    List<Long> findDueGameIds(Instant now);

    boolean remind(Long gameId, Instant now);

    void forgetReminder(Long gameId);
}
