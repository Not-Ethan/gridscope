package com.gridscope.model;

import java.time.Instant;

public record JobStatus(
    String jobName,
    Phase phase,
    String message,
    Instant submittedAt,
    Instant completedAt
) {
    public enum Phase {
        PENDING, SCHEDULED, RUNNING, SUCCEEDED, FAILED, CANCELLED
    }
}
