package com.logiflow.service;

import com.logiflow.dto.CsvParseSummaryResponse;
import com.logiflow.dto.UploadJobResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.Partner;
import com.logiflow.entity.UploadJob;
import com.logiflow.exception.FileStorageException;
import com.logiflow.exception.InvalidUploadStateException;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.security.TenantAuthorizationService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

@Service
public class UploadService {

    private final TenantAuthorizationService tenantAuthorizationService;
    private final PartnerRepository partnerRepository;
    private final UploadJobRepository uploadJobRepository;
    private final CsvFileValidator csvFileValidator;
    private final LocalFileStorageService localFileStorageService;
    private final CsvParserService csvParserService;

    public UploadService(
        TenantAuthorizationService tenantAuthorizationService,
        PartnerRepository partnerRepository,
        UploadJobRepository uploadJobRepository,
        CsvFileValidator csvFileValidator,
        LocalFileStorageService localFileStorageService,
        CsvParserService csvParserService
    ) {
        this.tenantAuthorizationService = tenantAuthorizationService;
        this.partnerRepository = partnerRepository;
        this.uploadJobRepository = uploadJobRepository;
        this.csvFileValidator = csvFileValidator;
        this.localFileStorageService = localFileStorageService;
        this.csvParserService = csvParserService;
    }

    @Transactional
    public UploadJobResponse uploadCsv(MultipartFile file) {
        Long partnerId = tenantAuthorizationService.requirePartnerMember();

        Partner partner = partnerRepository.findById(partnerId)
            .orElseThrow(() -> new ResourceNotFoundException("Partner not found."));
        if (!Boolean.TRUE.equals(partner.getActive())) {
            throw new AccessDeniedException("Partner account is inactive.");
        }

        String safeOriginalFilename = csvFileValidator.validate(file);

        UploadJob job = new UploadJob(partner, safeOriginalFilename, FileStatus.QUEUED);
        UploadJob savedJob = uploadJobRepository.save(job);

        Path storedPath = localFileStorageService.storeCsv(partnerId, savedJob.getId(), file);
        registerRollbackCleanup(storedPath);

        try {
            uploadJobRepository.flush();
        } catch (RuntimeException ex) {
            localFileStorageService.deleteQuietly(storedPath);
            throw ex;
        }

        return UploadJobResponse.fromEntity(savedJob);
    }

    @Transactional
    public CsvParseSummaryResponse parseUpload(Long uploadJobId) {
        Long authenticatedPartnerId = tenantAuthorizationService.requirePartnerMember();

        UploadJob job = uploadJobRepository.findWithPartnerById(uploadJobId)
            .orElseThrow(() -> new ResourceNotFoundException("Upload job not found."));

        Long jobPartnerId = job.getPartner() != null ? job.getPartner().getId() : null;
        tenantAuthorizationService.requirePartnerAccess(jobPartnerId);

        if (job.getFileStatus() != FileStatus.QUEUED) {
            throw new InvalidUploadStateException(
                "Upload job cannot be parsed in its current status: " + job.getFileStatus()
            );
        }

        CsvParseResult result;
        try (InputStream csvStream = localFileStorageService.openCsvStream(authenticatedPartnerId, job.getId())) {
            result = csvParserService.parse(csvStream, row -> {});
        } catch (IOException ex) {
            throw new FileStorageException("Could not close stored CSV stream.", ex);
        }

        job.setTotalRecords(result.totalParsedRows());
        uploadJobRepository.save(job);

        String parsingStatus = result.malformedRows() > 0
            ? "PARSED_WITH_MALFORMED_ROWS"
            : "PARSED";

        return new CsvParseSummaryResponse(
            job.getId(),
            job.getOriginalFilename(),
            parsingStatus,
            result.detectedHeaders(),
            result.totalParsedRows(),
            result.malformedRows(),
            result.validationMessages()
        );
    }

    private void registerRollbackCleanup(Path storedPath) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        localFileStorageService.deleteQuietly(storedPath);
                    }
                }
            });
        }
    }
}
