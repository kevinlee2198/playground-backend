package com.wilton.playground.report.service.impl;

import com.wilton.playground.report.repository.ReportRepository;
import com.wilton.playground.resource.service.HeldFiles;
import java.util.Collection;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class HeldFilesImpl implements HeldFiles {

    private final ReportRepository reportRepository;

    @Autowired
    HeldFilesImpl(ReportRepository reportRepository) {
        this.reportRepository = reportRepository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<String> heldAmong(Collection<String> fileKeys) {
        return reportRepository.findFileKeysIn(fileKeys);
    }
}
