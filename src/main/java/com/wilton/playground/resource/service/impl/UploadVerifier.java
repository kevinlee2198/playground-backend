package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadRejectionReason;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadRejectedException;
import com.wilton.playground.resource.service.dto.StoredObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Checks the bytes S3 actually stored against what the pending row declared. Runs in the caller's transaction, so
 * every S3 call here happens under the caller's row lock and carries the short {@code CONFIRM} budget.
 */
@Component
public class UploadVerifier {
    private static final Logger log = LoggerFactory.getLogger(UploadVerifier.class);

    public record VerifiedUpload(FileFormat format, long size) {}

    private final S3StorageClient s3StorageClient;
    private final FormatSniffer formatSniffer;

    @Autowired
    public UploadVerifier(S3StorageClient s3StorageClient, FormatSniffer formatSniffer) {
        this.s3StorageClient = s3StorageClient;
        this.formatSniffer = formatSniffer;
    }

    /**
     * Returns the detected format and stored size when the object is acceptable. Throws
     * {@link UploadRejectedException} with {@code NOT_UPLOADED} (nothing deleted) or {@code CONTENT_MISMATCH} (the
     * object is deleted first). An S3 failure other than a missing object propagates as a server fault.
     */
    public VerifiedUpload verify(ResourceMetadata pending) {
        String key = pending.getKey();
        StoredObject stored = s3StorageClient
                .head(key)
                .orElseThrow(() -> new UploadRejectedException(UploadRejectionReason.NOT_UPLOADED));
        FileFormat declared = FileFormat.fromMime(pending.getMimeType())
                .orElseThrow(() -> new IllegalStateException("Pending upload has a non-canonical MIME type"));

        // The signed Content-Length makes this unreachable, so reaching it means something is badly wrong.
        if (stored.size() != pending.getSize()) {
            throw reject(pending, key);
        }

        FileFormat detected = formatSniffer
                .sniff(s3StorageClient.readPrefix(key, stored.eTag(), FormatSniffer.WINDOW_BYTES))
                .filter(format -> pending.getPurpose().allows(format))
                .filter(format -> format.category() == declared.category())
                .orElseThrow(() -> reject(pending, key));
        return new VerifiedUpload(detected, stored.size());
    }

    private UploadRejectedException reject(ResourceMetadata pending, String key) {
        try {
            s3StorageClient.deleteRejectedObject(key);
        } catch (RuntimeException e) {
            log.warn(
                    "orphaned_object resourceId={} reason={}",
                    pending.getId(),
                    e.getClass().getSimpleName());
        }
        log.warn("upload_rejected resourceId={} reason={}", pending.getId(), UploadRejectionReason.CONTENT_MISMATCH);
        return new UploadRejectedException(UploadRejectionReason.CONTENT_MISMATCH);
    }
}
