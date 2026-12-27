package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadNotArrivedException;
import com.wilton.playground.resource.service.dto.StoredObject;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class UploadVerifier {
    private static final Logger log = LoggerFactory.getLogger(UploadVerifier.class);

    public record VerifiedUpload(FileFormat format, long size) {}

    private final S3StorageClient s3StorageClient;
    private final FormatSniffer formatSniffer;

    @Autowired
    UploadVerifier(S3StorageClient s3StorageClient, FormatSniffer formatSniffer) {
        this.s3StorageClient = s3StorageClient;
        this.formatSniffer = formatSniffer;
    }

    public VerifiedUpload verify(ResourceMetadata pending) {
        String key = pending.getKey();
        FileFormat declared = FileFormat.fromMime(pending.getMimeType())
                .orElseThrow(() -> new IllegalStateException("Pending upload has a non-canonical MIME type"));
        StoredObject stored = s3StorageClient.head(key).orElseThrow(UploadNotArrivedException::new);

        if (stored.size() != pending.getSize()) {
            log.error("upload_size_mismatch declared={} stored={}", pending.getSize(), stored.size());
            throw reject(pending, declared, null);
        }

        Optional<FileFormat> detected =
                formatSniffer.sniff(s3StorageClient.readPrefix(key, stored.eTag(), FormatSniffer.WINDOW_BYTES));
        if (detected.isPresent()
                && pending.getPurpose().allows(detected.get())
                && detected.get().category() == declared.category()) {
            return new VerifiedUpload(detected.get(), stored.size());
        }
        throw reject(pending, declared, detected.orElse(null));
    }

    private InputNotAcceptedException reject(ResourceMetadata pending, FileFormat declared, FileFormat detected) {
        try {
            s3StorageClient.deleteRejectedObject(pending.getKey());
        } catch (RuntimeException e) {
            log.warn("orphaned_object reason={}", e.getClass().getSimpleName());
        }
        log.warn(
                "upload_rejected purpose={} reason=CONTENT_MISMATCH declared={} detected={}",
                pending.getPurpose(),
                declared,
                Objects.requireNonNullElse(detected, "UNRECOGNIZED"));
        return new InputNotAcceptedException();
    }
}
