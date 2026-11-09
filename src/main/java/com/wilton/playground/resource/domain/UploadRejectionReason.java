package com.wilton.playground.resource.domain;

/** Why a confirmed upload was refused. */
public enum UploadRejectionReason {
    /** No object is stored under the key yet. Nothing is deleted, so the same URL can still be used. */
    NOT_UPLOADED,
    /** The stored bytes are not an allowed format for the upload. The object has been deleted. */
    CONTENT_MISMATCH
}
