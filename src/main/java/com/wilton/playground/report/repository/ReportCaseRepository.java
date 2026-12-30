package com.wilton.playground.report.repository;

import com.wilton.playground.report.domain.ReportCase;
import com.wilton.playground.report.domain.ReportReason;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportCaseRepository extends JpaRepository<ReportCase, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ReportCase> findWithLockById(Long id);

    @Query("""
            select c
            from ReportCase c
            join Report r on r.caseId = c.id
            where r.actionId is null
            group by c
            order by max(case when r.reason in :urgent then 1 else 0 end) desc, min(r.createdDate), c.id
            """)
    List<ReportCase> findWaiting(@Param("urgent") Collection<ReportReason> urgent, Limit limit);
}
