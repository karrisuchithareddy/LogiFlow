package com.logiflow.service;

import com.logiflow.dto.UploadProcessingResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.LogLevel;
import com.logiflow.entity.Partner;
import com.logiflow.entity.ProcessingLog;
import com.logiflow.entity.Shipment;
import com.logiflow.entity.UploadJob;
import com.logiflow.entity.ValidationError;
import com.logiflow.exception.FileStorageException;
import com.logiflow.exception.InvalidUploadStateException;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.ValidationErrorRepository;
import com.logiflow.security.TenantAuthorizationService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class UploadProcessingService {

    private static final int MAX_ERROR_REASON_LENGTH = 500;

    private final TenantAuthorizationService tenantAuthorizationService;
    private final PartnerRepository partnerRepository;
    private final UploadJobRepository uploadJobRepository;
    private final ShipmentRepository shipmentRepository;
    private final ShipmentPersistenceService shipmentPersistenceService;
    private final ValidationErrorRepository validationErrorRepository;
    private final ProcessingLogRepository processingLogRepository;
    private final LocalFileStorageService localFileStorageService;
    private final CsvParserService csvParserService;
    private final ShipmentRowValidator shipmentRowValidator;
    private final Clock clock;

    public UploadProcessingService(
        TenantAuthorizationService tenantAuthorizationService,
        PartnerRepository partnerRepository,
        UploadJobRepository uploadJobRepository,
        ShipmentRepository shipmentRepository,
        ShipmentPersistenceService shipmentPersistenceService,
        ValidationErrorRepository validationErrorRepository,
        ProcessingLogRepository processingLogRepository,
        LocalFileStorageService localFileStorageService,
        CsvParserService csvParserService,
        ShipmentRowValidator shipmentRowValidator,
        Clock clock
    ) {
        this.tenantAuthorizationService = tenantAuthorizationService;
        this.partnerRepository = partnerRepository;
        this.uploadJobRepository = uploadJobRepository;
        this.shipmentRepository = shipmentRepository;
        this.shipmentPersistenceService = shipmentPersistenceService;
        this.validationErrorRepository = validationErrorRepository;
        this.processingLogRepository = processingLogRepository;
        this.localFileStorageService = localFileStorageService;
        this.csvParserService = csvParserService;
        this.shipmentRowValidator = shipmentRowValidator;
        this.clock = clock;
    }

    @Transactional
    public UploadProcessingResponse processQueuedUpload(Long uploadJobId) {
        Long authenticatedPartnerId = tenantAuthorizationService.requirePartnerMember();

        Partner partner = partnerRepository.findByIdForUpdate(authenticatedPartnerId)
            .orElseThrow(() -> new ResourceNotFoundException("Partner not found."));
        if (!Boolean.TRUE.equals(partner.getActive())) {
            throw new AccessDeniedException("Partner account is inactive.");
        }

        UploadJob job = uploadJobRepository.findWithPartnerByIdForUpdate(uploadJobId)
            .orElseThrow(() -> new ResourceNotFoundException("Upload job not found."));

        Long jobPartnerId = job.getPartner() != null ? job.getPartner().getId() : null;
        tenantAuthorizationService.requirePartnerAccess(jobPartnerId);

        if (job.getFileStatus() != FileStatus.QUEUED) {
            throw new InvalidUploadStateException(
                "Upload job cannot be processed in its current status: " + job.getFileStatus()
            );
        }

        processingLogRepository.save(new ProcessingLog(
            job,
            LogLevel.INFO,
            "Processing started for upload job " + job.getId() + " (" + job.getOriginalFilename() + ")."
        ));

        Set<String> seenInCsv = new HashSet<>();
        AtomicInteger validCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);
        AtomicInteger duplicateCount = new AtomicInteger(0);

        try (InputStream csvStream = localFileStorageService.openCsvStream(authenticatedPartnerId, job.getId())) {
            csvParserService.parse(
                csvStream,
                row -> handleParsedRow(
                    partner,
                    job,
                    row,
                    seenInCsv,
                    validCount,
                    rejectedCount,
                    duplicateCount
                ),
                malformed -> handleMalformedRow(job, malformed, rejectedCount)
            );
        } catch (IOException ex) {
            throw new FileStorageException("Could not close stored CSV stream.", ex);
        }

        int valid = validCount.get();
        int rejected = rejectedCount.get();
        int duplicates = duplicateCount.get();
        int total = valid + rejected;

        FileStatus finalStatus = rejected > 0
            ? FileStatus.COMPLETED_WITH_ERRORS
            : FileStatus.COMPLETED;

        processingLogRepository.save(new ProcessingLog(
            job,
            LogLevel.INFO,
            "Parsed " + total + " data row(s) from upload job " + job.getId() + "."
        ));
        processingLogRepository.save(new ProcessingLog(
            job,
            rejected > 0 ? LogLevel.WARN : LogLevel.INFO,
            "Validation summary: valid=" + valid + ", rejected=" + rejected + ", duplicates=" + duplicates + "."
        ));

        job.setTotalRecords(total);
        job.setValidRecords(valid);
        job.setRejectedRecords(rejected);
        job.setDuplicateRecords(duplicates);
        job.setFileStatus(finalStatus);
        job.setCompletedAt(Instant.now(clock));
        uploadJobRepository.saveAndFlush(job);

        processingLogRepository.save(new ProcessingLog(
            job,
            finalStatus == FileStatus.COMPLETED ? LogLevel.INFO : LogLevel.WARN,
            "Processing completed with status " + finalStatus + "."
        ));

        String responseMessage = finalStatus == FileStatus.COMPLETED
            ? "Upload processed successfully."
            : "Upload processed with validation or duplicate errors.";

        return new UploadProcessingResponse(
            job.getId(),
            finalStatus,
            total,
            valid,
            rejected,
            duplicates,
            responseMessage
        );
    }

    private void handleMalformedRow(
        UploadJob job,
        MalformedCsvRow malformed,
        AtomicInteger rejectedCount
    ) {
        rejectedCount.incrementAndGet();
        validationErrorRepository.save(new ValidationError(
            job,
            (int) malformed.rowNumber(),
            malformed.shipmentId(),
            truncateReason(malformed.reason())
        ));
    }

    private void handleParsedRow(
        Partner partner,
        UploadJob job,
        ParsedCsvRow row,
        Set<String> seenInCsv,
        AtomicInteger validCount,
        AtomicInteger rejectedCount,
        AtomicInteger duplicateCount
    ) {
        ShipmentRowValidationResult validation = shipmentRowValidator.validate(row);
        if (!validation.valid()) {
            rejectedCount.incrementAndGet();
            validationErrorRepository.save(new ValidationError(
                job,
                (int) row.rowNumber(),
                validation.shipmentId(),
                validation.combinedErrorMessage()
            ));
            return;
        }

        String shipmentId = validation.shipmentId();
        if (!seenInCsv.add(shipmentId)) {
            recordDuplicate(job, (int) row.rowNumber(), shipmentId,
                "Duplicate shipment_id within uploaded CSV.", rejectedCount, duplicateCount);
            return;
        }

        if (shipmentRepository.existsByPartnerIdAndShipmentId(partner.getId(), shipmentId)) {
            recordDuplicate(job, (int) row.rowNumber(), shipmentId,
                "Duplicate shipment_id already exists for this partner.", rejectedCount, duplicateCount);
            return;
        }

        Shipment shipment = new Shipment(
            partner,
            job,
            shipmentId,
            validation.origin(),
            validation.destination(),
            validation.weight(),
            validation.shipmentDate(),
            validation.status()
        );

        try {
            shipmentPersistenceService.insertShipment(shipment);
            validCount.incrementAndGet();
        } catch (DataIntegrityViolationException ex) {
            recordDuplicate(job, (int) row.rowNumber(), shipmentId,
                "Duplicate shipment_id conflicts with an existing shipment for this partner.",
                rejectedCount, duplicateCount);
        }
    }

    private void recordDuplicate(
        UploadJob job,
        int rowNumber,
        String shipmentId,
        String reason,
        AtomicInteger rejectedCount,
        AtomicInteger duplicateCount
    ) {
        rejectedCount.incrementAndGet();
        duplicateCount.incrementAndGet();
        validationErrorRepository.save(new ValidationError(
            job,
            rowNumber,
            shipmentId,
            truncateReason(reason)
        ));
    }

    private String truncateReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return "Validation error.";
        }
        return reason.length() > MAX_ERROR_REASON_LENGTH
            ? reason.substring(0, MAX_ERROR_REASON_LENGTH - 3) + "..."
            : reason;
    }
}
