package com.logiflow.controller;

import com.logiflow.dto.CsvParseSummaryResponse;
import com.logiflow.dto.UploadJobResponse;
import com.logiflow.dto.UploadProcessingResponse;
import com.logiflow.service.UploadProcessingCoordinator;
import com.logiflow.service.UploadService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/uploads")
public class UploadController {

    private final UploadService uploadService;
    private final UploadProcessingCoordinator uploadProcessingCoordinator;

    public UploadController(
        UploadService uploadService,
        UploadProcessingCoordinator uploadProcessingCoordinator
    ) {
        this.uploadService = uploadService;
        this.uploadProcessingCoordinator = uploadProcessingCoordinator;
    }

    @PreAuthorize("hasAnyRole('PARTNER_ADMIN', 'PARTNER_USER')")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadJobResponse> uploadCsv(@RequestParam("file") MultipartFile file) {
        UploadJobResponse response = uploadService.uploadCsv(file);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PreAuthorize("hasAnyRole('PARTNER_ADMIN', 'PARTNER_USER')")
    @PostMapping("/{uploadJobId}/parse")
    public ResponseEntity<CsvParseSummaryResponse> parseUpload(@PathVariable Long uploadJobId) {
        return ResponseEntity.ok(uploadService.parseUpload(uploadJobId));
    }

    @PreAuthorize("hasAnyRole('PARTNER_ADMIN', 'PARTNER_USER')")
    @PostMapping("/{uploadJobId}/process")
    public ResponseEntity<UploadProcessingResponse> processUpload(@PathVariable Long uploadJobId) {
        return ResponseEntity.ok(uploadProcessingCoordinator.processUpload(uploadJobId));
    }
}
