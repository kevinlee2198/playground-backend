package com.wilton.playground.league.exception;

public class InvitationBatchCapExceededException extends RuntimeException {

    private final int submittedCount;
    private final int maxCount;

    public InvitationBatchCapExceededException(int submittedCount, int maxCount) {
        super("Batch cap exceeded: submitted " + submittedCount + " recipients (max " + maxCount + ")");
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
