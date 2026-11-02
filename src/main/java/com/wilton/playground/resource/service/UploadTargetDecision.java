package com.wilton.playground.resource.service;

/**
 * The answer to whether an upload may target an entity. Denials are values, not exceptions, so a guard
 * running inside {@code requestUpload}'s transaction never marks it rollback-only.
 */
public sealed interface UploadTargetDecision {
    record Allowed() implements UploadTargetDecision {}

    /** The target is missing or unreadable; the two are indistinguishable to the caller. */
    record NotFound() implements UploadTargetDecision {}

    /** The target is readable, but the action was refused. */
    record Denied() implements UploadTargetDecision {}

    /** The target is in a lifecycle state that does not accept uploads. */
    record Unavailable(String code) implements UploadTargetDecision {}
}
