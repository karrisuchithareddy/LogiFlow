package com.logiflow.service;

import com.logiflow.dto.UploadProcessingResponse;
import com.logiflow.exception.CsvParsingException;
import com.logiflow.exception.InvalidUploadStateException;
import com.logiflow.exception.ResourceNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

@Service
public class UploadProcessingCoordinator {

    private final UploadProcessingService uploadProcessingService;
    private final UploadProcessingFailureService failureService;

    public UploadProcessingCoordinator(
        UploadProcessingService uploadProcessingService,
        UploadProcessingFailureService failureService
    ) {
        this.uploadProcessingService = uploadProcessingService;
        this.failureService = failureService;
    }

    public UploadProcessingResponse processUpload(Long uploadJobId) {
        try {
            return uploadProcessingService.processQueuedUpload(uploadJobId);
        } catch (AuthenticationException | AccessDeniedException | ResourceNotFoundException | InvalidUploadStateException ex) {
            throw ex;
        } catch (CsvParsingException ex) {
            failureService.recordFailure(uploadJobId, "Processing failed due to invalid CSV structure: " + ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            failureService.recordFailure(uploadJobId, "Processing failed due to an unexpected internal error.");
            throw ex;
        }
    }
}
