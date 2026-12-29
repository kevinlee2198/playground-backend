package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.service.CleanUpload;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadNotArrivedException;
import com.wilton.playground.resource.service.dto.StoredObject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;

@Component
class UploadVerifier {
    private static final Logger log = LoggerFactory.getLogger(UploadVerifier.class);

    private final S3StorageClient s3StorageClient;
    private final FormatSniffer formatSniffer;

    @Autowired
    UploadVerifier(S3StorageClient s3StorageClient, FormatSniffer formatSniffer) {
        this.s3StorageClient = s3StorageClient;
        this.formatSniffer = formatSniffer;
    }

    public CleanUpload clean(ResourceMetadata pending) {
        FileFormat declared = FileFormat.fromMime(pending.getMimeType())
                .orElseThrow(() -> new IllegalStateException("Pending upload has a non-canonical MIME type"));
        StoredObject sent = s3StorageClient.head(pending.incomingKey()).orElseThrow(UploadNotArrivedException::new);
        FileFormat format = verify(pending, declared, sent);
        long size = s3StorageClient
                .head(pending.getKey())
                .map(StoredObject::size)
                .orElseGet(() -> store(pending, declared, format, sent));
        return new CleanUpload(pending.getId(), format, size);
    }

    private long store(ResourceMetadata pending, FileFormat declared, FileFormat format, StoredObject sent) {
        return switch (format.category()) {
            case IMAGE -> storeCleanPhoto(pending, declared, format, sent);
            case VIDEO -> storeVideo(pending, sent);
        };
    }

    private FileFormat verify(ResourceMetadata pending, FileFormat declared, StoredObject sent) {
        if (sent.size() != pending.getSize()) {
            log.error("upload_size_mismatch declared={} stored={}", pending.getSize(), sent.size());
            throw reject(pending, "CONTENT_MISMATCH", declared, null);
        }

        Optional<FileFormat> detected = formatSniffer.sniff(
                s3StorageClient.readPrefix(pending.incomingKey(), sent.eTag(), FormatSniffer.WINDOW_BYTES));
        return detected.filter(pending.getPurpose()::allows)
                .filter(format -> format.category() == declared.category())
                .orElseThrow(() -> reject(pending, "CONTENT_MISMATCH", declared, detected.orElse(null)));
    }

    private long storeCleanPhoto(ResourceMetadata pending, FileFormat declared, FileFormat format, StoredObject sent) {
        try {
            Path folder = Files.createTempDirectory("photo");
            try {
                Path sentPhoto = folder.resolve("sent");
                Path cleanPhoto = folder.resolve("clean");
                s3StorageClient.download(pending.incomingKey(), sent.eTag(), sentPhoto);
                PhotoCleaner.clean(format, sentPhoto, cleanPhoto);
                s3StorageClient.store(pending.getKey(), format.mimeType(), cleanPhoto);
                return Files.size(cleanPhoto);
            } finally {
                FileSystemUtils.deleteRecursively(folder);
            }
        } catch (InputNotAcceptedException _) {
            throw reject(pending, "CANNOT_BE_CLEANED", declared, format);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private long storeVideo(ResourceMetadata pending, StoredObject sent) {
        s3StorageClient.copy(pending.incomingKey(), sent.eTag(), pending.getKey());
        return sent.size();
    }

    private InputNotAcceptedException reject(
            ResourceMetadata pending, String reason, FileFormat declared, FileFormat detected) {
        try {
            s3StorageClient.deleteRejectedObject(pending.incomingKey());
        } catch (RuntimeException e) {
            log.warn("orphaned_object reason={}", e.getClass().getSimpleName());
        }
        log.warn(
                "upload_rejected purpose={} reason={} declared={} detected={}",
                pending.getPurpose(),
                reason,
                declared,
                Objects.requireNonNullElse(detected, "UNRECOGNIZED"));
        return new InputNotAcceptedException();
    }
}
