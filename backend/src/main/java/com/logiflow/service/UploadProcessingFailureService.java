package com.logiflow.service;

import com.logiflow.entity.FileStatus;
import com.logiflow.entity.LogLevel;
import com.logiflow.entity.ProcessingLog;
import com.logiflow.entity.UploadJob;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.UploadJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class UploadProcessingFailureService {

    private static final Logger log = LoggerFactory.getLogger(UploadProcessingFailureService.class);

    private final UploadJobRepository uploadJobRepository;
    private final ProcessingLogRepository processingLogRepository;
    private final Clock clock;

    public UploadProcessingFailureService(
        UploadJobRepository uploadJobRepository,
        ProcessingLogRepository processingLogRepository,
        Clock clock
    ) {
        this.uploadJobRepository = uploadJobRepository;
        this.processingLogRepository = processingLogRepository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(Long uploadJobId, String safeDiagnosticMessage) {
        if (uploadJobId == null) {
            return;
        }
        try {
            uploadJobRepository.findWithPartnerByIdForUpdate(uploadJobId).ifPresent(job -> {
                if (job.getFileStatus() == FileStatus.QUEUED) {
                    job.setFileStatus(FileStatus.FAILED);
                    job.setCompletedAt(Instant.now(clock));
                    uploadJobRepository.save(job);
                    processingLogRepository.save(new ProcessingLog(
                        job,
                        LogLevel.ERROR,
                        safeDiagnosticMessage
                    ));
                }
            });
        } catch (RuntimeException ex) {
            log.warn("Unable to persist failure status for uploadJobId={}", uploadJobId, ex);
        }
    }
}
