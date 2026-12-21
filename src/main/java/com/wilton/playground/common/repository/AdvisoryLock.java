package com.wilton.playground.common.repository;

import jakarta.persistence.EntityManager;
import java.util.Collection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Locks things that may have no row yet by name: one transaction-level Postgres advisory lock per distinct name hash,
 * all taken in one statement in hash order, each held until the transaction ends. Requires READ COMMITTED: the read
 * after the lock must see the previous holder's commit. Names that share a hash share a lock, which only adds waiting.
 */
@Repository
public class AdvisoryLock {

    private static final String LOCK_ALL = "select count(pg_advisory_xact_lock(k)) from (select distinct"
            + " hashtextextended(x, 0) as k from unnest(cast(:names as text[])) x order by k) s";

    private final EntityManager entityManager;

    @Autowired
    public AdvisoryLock(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(Collection<String> names) {
        if (names.isEmpty()) {
            return;
        }
        entityManager
                .createNativeQuery(LOCK_ALL)
                .setParameter("names", names.toArray(String[]::new))
                .getSingleResult();
    }
}
