package com.gridscope.model;

public record JobRequest(
    String name,
    String image,
    String command,
    PriorityClass priority
) {
    public JobRequest {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("JobRequest.name must not be null or blank");
        }
        if (image == null || image.isBlank()) {
            throw new IllegalArgumentException("JobRequest.image must not be null or blank");
        }
        if (command == null || command.isBlank()) {
            throw new IllegalArgumentException("JobRequest.command must not be null or blank");
        }
        if (priority == null) {
            throw new IllegalArgumentException("JobRequest.priority must not be null");
        }
    }
}
