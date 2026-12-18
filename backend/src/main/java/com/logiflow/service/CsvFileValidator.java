package com.logiflow.service;

import com.logiflow.config.UploadProperties;
import com.logiflow.exception.FileTooLargeException;
import com.logiflow.exception.InvalidFileUploadException;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Component
@EnableConfigurationProperties(UploadProperties.class)
public class CsvFileValidator {

    private static final int SAMPLE_BUFFER_BYTES = 4096;
    private static final int MAX_FILENAME_LENGTH = 255;

    private final UploadProperties uploadProperties;

    public CsvFileValidator(UploadProperties uploadProperties) {
        this.uploadProperties = uploadProperties;
    }

    public String validate(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() <= 0) {
            throw new InvalidFileUploadException("Uploaded CSV file must not be empty.");
        }

        if (file.getSize() > uploadProperties.getMaxFileSizeBytes()) {
            throw new FileTooLargeException("Uploaded file exceeds the maximum allowed size.");
        }

        String safeFilename = validateFilename(file.getOriginalFilename());
        validateCsvContentPrefix(file);
        return safeFilename;
    }

    private String validateFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new InvalidFileUploadException("Uploaded file must have a valid filename.");
        }

        String trimmed = originalFilename.trim();
        if (trimmed.length() > MAX_FILENAME_LENGTH) {
            throw new InvalidFileUploadException("Filename must not exceed 255 characters.");
        }

        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..")) {
            throw new InvalidFileUploadException("Filename contains unsafe path characters.");
        }

        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch == '\0' || ch < 0x20) {
                throw new InvalidFileUploadException("Filename contains invalid control characters.");
            }
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".csv") || trimmed.length() <= 4) {
            throw new InvalidFileUploadException("Only .csv files are supported.");
        }

        return trimmed;
    }

    private void validateCsvContentPrefix(MultipartFile file) {
        byte[] buffer = new byte[SAMPLE_BUFFER_BYTES];
        int totalRead = 0;
        boolean eof = false;

        try (InputStream inputStream = file.getInputStream()) {
            while (totalRead < buffer.length) {
                int read = inputStream.read(buffer, totalRead, buffer.length - totalRead);
                if (read == -1) {
                    eof = true;
                    break;
                }
                totalRead += read;
            }
        } catch (IOException ex) {
            throw new InvalidFileUploadException("Unable to read uploaded CSV file.");
        }

        if (totalRead == 0) {
            throw new InvalidFileUploadException("Uploaded CSV file must not be empty.");
        }

        if (hasKnownBinaryMagic(buffer, totalRead)) {
            throw new InvalidFileUploadException("Uploaded file content is not a valid CSV text file.");
        }

        for (int i = 0; i < totalRead; i++) {
            if (buffer[i] == 0) {
                throw new InvalidFileUploadException("Uploaded file content appears to be binary, not CSV.");
            }
        }

        String decoded = decodeSampleUtf8(buffer, totalRead, eof);
        boolean hasPrintableContent = false;
        for (int i = 0; i < decoded.length(); i++) {
            char ch = decoded.charAt(i);
            if (!Character.isWhitespace(ch) && ch != '\uFEFF') {
                hasPrintableContent = true;
                break;
            }
        }
        if (!hasPrintableContent) {
            throw new InvalidFileUploadException("Uploaded CSV file must contain text data.");
        }
    }

    private String decodeSampleUtf8(byte[] buffer, int length, boolean eof) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);

        ByteBuffer byteBuffer = ByteBuffer.wrap(buffer, 0, length);
        CharBuffer charBuffer = CharBuffer.allocate(length);
        var result = decoder.decode(byteBuffer, charBuffer, eof);
        if (result.isMalformed() || result.isUnmappable()) {
            throw new InvalidFileUploadException("Uploaded file must be valid UTF-8 CSV text.");
        }
        if (eof) {
            var flushResult = decoder.flush(charBuffer);
            if (flushResult.isError()) {
                throw new InvalidFileUploadException("Uploaded file must be valid UTF-8 CSV text.");
            }
        }
        charBuffer.flip();
        return charBuffer.toString();
    }

    private boolean hasKnownBinaryMagic(byte[] b, int len) {
        // ZIP / XLSX / DOCX: PK\x03\x04
        if (len >= 4 && b[0] == 0x50 && b[1] == 0x4B && b[2] == 0x03 && b[3] == 0x04) {
            return true;
        }
        // PDF: %PDF-
        if (len >= 5 && b[0] == 0x25 && b[1] == 0x50 && b[2] == 0x44 && b[3] == 0x46 && b[4] == 0x2D) {
            return true;
        }
        // PNG
        if (len >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) {
            return true;
        }
        // JPEG
        if (len >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return true;
        }
        // Windows PE (MZ) or ELF
        if (len >= 2 && b[0] == 0x4D && b[1] == 0x5A) {
            return true;
        }
        return len >= 4 && b[0] == 0x7F && b[1] == 0x45 && b[2] == 0x4C && b[3] == 0x46;
    }
}
