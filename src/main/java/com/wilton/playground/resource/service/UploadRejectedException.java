package com.wilton.playground.resource.service;

import com.wilton.playground.resource.domain.UploadRejectionReason;

/** The stored bytes of an upload failed verification. */
public class UploadRejectedException extends RuntimeException {

    private final UploadRejectionReason reason;

    public UploadRejectedException(UploadRejectionReason reason) {
        super(
                switch (reason) {
                    case NOT_UPLOADED -> "The file has not been uploaded yet.";
                    case CONTENT_MISMATCH -> "The uploaded file is not an allowed format for this upload.";
                });
        this.reason = reason;
    }

    public UploadRejectionReason getReason() {
        return reason;
    }
}
