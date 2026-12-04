package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.GameResultAudit;
import org.springframework.data.repository.Repository;

public interface GameResultAuditRepository extends Repository<GameResultAudit, Long> {

    GameResultAudit save(GameResultAudit audit);
}
