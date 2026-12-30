package com.wilton.playground.report.repository;

import com.wilton.playground.report.domain.ReportAction;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReportActionRepository extends JpaRepository<ReportAction, Long> {

    Window<ReportAction> findAllBy(ScrollPosition position, Limit limit, Sort sort);

    List<ReportAction> findByCaseIdInOrderByCreatedDateAscIdAsc(Collection<Long> caseIds);
}
