package com.wilton.playground.league.exception;

/**
 * Thrown when a batch mutation is invoked with more rows than the server-side per-call cap allows
 * (or with zero rows). Carries the submitted size and the maximum so the controller can surface a
 * typed {@code BatchCapExceededError}.
 */
public class BatchCapExceededException extends RuntimeException {

    private final int submittedCount;
    private final int maxCount;

    public BatchCapExceededException(int submittedCount, int maxCount) {
        super("Batch cap exceeded: submitted " + submittedCount + " rows (max " + maxCount + ")");
        this.submittedCount = submittedCount;
        this.maxCount = maxCount;
    }

    public int getSubmittedCount() {
        return submittedCount;
    }

    public int getMaxCount() {
        return maxCount;
    }
}
