package com.wilton.playground.report.repository;

import com.wilton.playground.report.domain.Report;
import com.wilton.playground.report.domain.ReportReason;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<Report, Long> {

    boolean existsByReporterIdAndRequestId(Long reporterId, UUID requestId);

    @Modifying
    @Query(value = """
            INSERT INTO report_case (kind, user_id, game_id, chat_message_id, game_media_id, responsible_id)
            VALUES (
                :kind,
                CASE WHEN :kind = 'PERSON' THEN :id END,
                CASE WHEN :kind = 'GAME' THEN :id END,
                CASE WHEN :kind = 'CHAT_MESSAGE' THEN :id END,
                CASE WHEN :kind = 'GAME_MEDIA' THEN :id END,
                CAST(:responsibleId AS BIGINT))
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    void openCase(@Param("kind") String kind, @Param("id") Long id, @Param("responsibleId") Long responsibleId);

    @Query(value = """
            SELECT id
            FROM report_case
            WHERE (:kind = 'PERSON' AND user_id = :id)
               OR (:kind = 'GAME' AND game_id = :id)
               OR (:kind = 'CHAT_MESSAGE' AND chat_message_id = :id)
               OR (:kind = 'GAME_MEDIA' AND game_media_id = :id)
            FOR NO KEY UPDATE
            """, nativeQuery = true)
    Long lockCase(@Param("kind") String kind, @Param("id") Long id);

    @Query("select coalesce(max(r.number), 0) + 1 from Report r where r.caseId = :caseId")
    int nextNumber(@Param("caseId") Long caseId);

    @Query("select r.fileKey from Report r where r.fileKey in :fileKeys")
    Set<String> findFileKeysIn(@Param("fileKeys") Collection<String> fileKeys);

    @EntityGraph(attributePaths = "lines")
    List<Report> findByCaseIdInOrderByNumberAsc(Collection<Long> caseIds);

    List<Report> findByCaseIdAndActionIdIsNullAndNumberLessThanEqual(Long caseId, int number);

    @Query("""
            select r.caseId as caseId, count(r) as reportCount, min(r.createdDate) as since,
                sum(case when r.reason in :urgent then 1 else 0 end) as urgentCount
            from Report r
            where r.caseId in :caseIds and r.actionId is null
            group by r.caseId
            """)
    List<WaitingReportsRow> findWaitingReports(
            @Param("caseIds") Collection<Long> caseIds, @Param("urgent") Collection<ReportReason> urgent);
}
