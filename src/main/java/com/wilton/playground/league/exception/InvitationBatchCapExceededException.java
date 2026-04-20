package com.wilton.playground.league.exception;

/**
 * Thrown when {@code sendInvitations} is called with more recipients than the server-side batch
 * cap (200) allows.
 */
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
