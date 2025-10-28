package com.gridscope.model;

public enum PriorityClass {
    CRITICAL,
    STANDARD,
    BATCH;

    public static PriorityClass fromString(String value) {
        if (value == null) {
            throw new IllegalArgumentException("PriorityClass value must not be null");
        }
        return switch (value.toUpperCase()) {
            case "CRITICAL" -> CRITICAL;
            case "STANDARD" -> STANDARD;
            case "BATCH" -> BATCH;
            default -> throw new IllegalArgumentException("Unknown PriorityClass: " + value);
        };
    }
}
