package com.wilton.playground.league.exception;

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
