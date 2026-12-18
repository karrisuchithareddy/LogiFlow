package com.logiflow.service;

import com.logiflow.config.UploadProperties;
import com.logiflow.exception.FileStorageException;
import com.logiflow.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

@Service
public class LocalFileStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalFileStorageService.class);

    private final Path storageRoot;

    public LocalFileStorageService(UploadProperties uploadProperties) {
        String configuredDir = uploadProperties.getStorageDir();
        if (configuredDir == null || configuredDir.isBlank()) {
            throw new IllegalStateException("app.upload.storage-dir must be configured.");
        }
        this.storageRoot = Paths.get(configuredDir.trim()).toAbsolutePath().normalize();
    }

    public Path storeCsv(Long partnerId, Long uploadJobId, MultipartFile file) {
        if (partnerId == null || partnerId <= 0 || uploadJobId == null || uploadJobId <= 0) {
            throw new IllegalArgumentException("partnerId and uploadJobId must be positive.");
        }

        Path targetPath = resolveJobStoragePath(partnerId, uploadJobId);

        try {
            Files.createDirectories(targetPath.getParent());
        } catch (IOException ex) {
            throw new FileStorageException("Could not initialize upload storage directory.", ex);
        }

        try (InputStream inputStream = file.getInputStream();
             OutputStream outputStream = Files.newOutputStream(targetPath, StandardOpenOption.CREATE_NEW)) {
            inputStream.transferTo(outputStream);
            return targetPath;
        } catch (IOException ex) {
            deleteQuietly(targetPath);
            throw new FileStorageException("Could not store uploaded CSV file.", ex);
        }
    }

    public void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Path normalized = path.toAbsolutePath().normalize();
            if (normalized.startsWith(storageRoot)) {
                Files.deleteIfExists(normalized);
            }
        } catch (IOException ex) {
            log.warn("Failed to clean up uploaded file after error.");
        }
    }

    public InputStream openCsvStream(Long partnerId, Long uploadJobId) {
        if (partnerId == null || partnerId <= 0 || uploadJobId == null || uploadJobId <= 0) {
            throw new IllegalArgumentException("partnerId and uploadJobId must be positive.");
        }
        Path targetPath = resolveJobStoragePath(partnerId, uploadJobId);
        if (!Files.exists(targetPath) || !Files.isRegularFile(targetPath)) {
            throw new ResourceNotFoundException("Stored CSV file for this upload job was not found.");
        }
        try {
            return Files.newInputStream(targetPath, StandardOpenOption.READ);
        } catch (IOException ex) {
            throw new FileStorageException("Could not read stored CSV file.", ex);
        }
    }

    public Path resolveJobStoragePath(Long partnerId, Long uploadJobId) {
        String partnerDir = "partner_" + partnerId;
        String serverFilename = "job_" + uploadJobId + ".csv";
        Path resolved = storageRoot.resolve(partnerDir).resolve(serverFilename).normalize();
        if (!resolved.startsWith(storageRoot)) {
            throw new FileStorageException("Resolved storage path escapes configured upload root.");
        }
        return resolved;
    }
}
