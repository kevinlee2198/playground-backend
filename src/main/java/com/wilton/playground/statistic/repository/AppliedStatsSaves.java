package com.wilton.playground.statistic.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AppliedStatsSaves {

    private static final String FIND =
            "select game_id, saver_id, category, refused from stats_save_request where id = :id";
    private static final String INSERT = "insert into stats_save_request (id, game_id, saver_id, category, refused)"
            + " values (:id, :gameId, :saverId, :category, cast(:refused as text[])) on conflict (id) do nothing";
    private static final String FORGET_OLDEST = "delete from stats_save_request where id = any (array("
            + "select id from stats_save_request where created_at < now() - interval '7 days'"
            + " order by created_at limit 100 for update skip locked))";

    private final EntityManager entityManager;

    @Autowired
    public AppliedStatsSaves(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public record AppliedStatsSave(Long gameId, Long saverId, String category, List<String> refused) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AppliedStatsSave> find(UUID requestId) {
        Stream<?> found =
                entityManager
                        .createNativeQuery(FIND, Tuple.class)
                        .setParameter("id", requestId)
                        .getResultList()
                        .stream();
        return found.map(Tuple.class::cast)
                .map(row -> new AppliedStatsSave(
                        row.get("game_id", Long.class),
                        row.get("saver_id", Long.class),
                        row.get("category", String.class),
                        List.of(row.get("refused", String[].class))))
                .findFirst();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean flushAndWaitToAdd(UUID requestId, AppliedStatsSave save) {
        entityManager.flush();
        int added = entityManager
                .createNativeQuery(INSERT)
                .setParameter("id", requestId)
                .setParameter("gameId", save.gameId())
                .setParameter("saverId", save.saverId())
                .setParameter("category", save.category())
                .setParameter("refused", save.refused().toArray(String[]::new))
                .executeUpdate();
        return added == 1;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void forgetOldest() {
        entityManager.createNativeQuery(FORGET_OLDEST).executeUpdate();
    }
}
