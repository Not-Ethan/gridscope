package com.gridscope.api;

import com.gridscope.dispatcher.JobDispatcher;
import com.gridscope.metrics.MetricsExporter;
import com.gridscope.model.JobRequest;
import com.gridscope.model.JobStatus;
import com.gridscope.model.PriorityClass;
import io.javalin.Javalin;
import io.javalin.http.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

public class JobApiServer {

    private static final Logger log = LoggerFactory.getLogger(JobApiServer.class);

    private final JobDispatcher dispatcher;
    private final MetricsExporter metricsExporter;
    private Javalin app;

    public JobApiServer(JobDispatcher dispatcher, MetricsExporter metricsExporter) {
        this.dispatcher = dispatcher;
        this.metricsExporter = metricsExporter;
    }

    /**
     * Starts the Javalin server and registers all routes.
     *
     * @param port TCP port to bind (typically 8080)
     * @return the running Javalin instance (for shutdown in tests)
     */
    public Javalin start(int port) {
        app = Javalin.create(config -> {
            config.showJavalinBanner = false;
        }).start(port);

        app.post("/jobs", this::handleSubmit);
        app.get("/jobs/{name}", this::handleGetStatus);
        app.delete("/jobs/{name}", this::handleCancel);
        app.get("/metrics", this::handleMetrics);

        return app;
    }

    /**
     * Stops the server. Idempotent.
     */
    public void stop() {
        if (app != null) {
            app.stop();
            app = null;
        }
    }

    private void handleSubmit(Context ctx) {
        try {
            Map<?, ?> body;
            try {
                body = ctx.bodyAsClass(Map.class);
            } catch (Exception e) {
                ctx.status(400).json(Map.of("error", "Invalid JSON body"));
                return;
            }

            String name = getString(body, "name");
            String image = getString(body, "image");
            String command = getString(body, "command");
            String priorityStr = getString(body, "priority");

            if (name == null || name.isBlank()) {
                ctx.status(400).json(Map.of("error", "name is required"));
                return;
            }
            if (image == null || image.isBlank()) {
                ctx.status(400).json(Map.of("error", "image is required"));
                return;
            }
            if (command == null || command.isBlank()) {
                ctx.status(400).json(Map.of("error", "command is required"));
                return;
            }
            if (priorityStr == null || priorityStr.isBlank()) {
                ctx.status(400).json(Map.of("error", "priority is required"));
                return;
            }

            PriorityClass priority;
            try {
                priority = PriorityClass.fromString(priorityStr);
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("error", "invalid priority: " + priorityStr));
                return;
            }

            JobRequest request = new JobRequest(name, image, command, priority);
            JobStatus status = dispatcher.submit(request);

            ctx.status(202).json(toMap(status));
        } catch (Exception e) {
            log.error("Unexpected error in POST /jobs", e);
            ctx.status(500).json(Map.of("error", "Internal server error: " + e.getMessage()));
        }
    }

    private void handleGetStatus(Context ctx) {
        String name = ctx.pathParam("name");
        try {
            JobStatus status = dispatcher.getStatus(name);
            if (status == null) {
                ctx.status(404).json(Map.of("error", "Job not found"));
                return;
            }
            ctx.status(200).json(toMap(status));
        } catch (Exception e) {
            log.warn("Job not found or error fetching status for: {}", name, e);
            ctx.status(404).json(Map.of("error", "Job not found"));
        }
    }

    private void handleCancel(Context ctx) {
        String name = ctx.pathParam("name");
        try {
            JobStatus status = dispatcher.cancel(name);
            if (status == null) {
                ctx.status(404).json(Map.of("error", "Job not found"));
                return;
            }
            ctx.status(200).json(toMap(status));
        } catch (Exception e) {
            log.warn("Job not found or error cancelling: {}", name, e);
            ctx.status(404).json(Map.of("error", "Job not found"));
        }
    }

    private void handleMetrics(Context ctx) {
        ctx.status(200)
                .contentType("text/plain; version=0.0.4; charset=utf-8")
                .result(metricsExporter.scrape());
    }

    private String getString(Map<?, ?> map, String key) {
        Object value = map.get(key);
        return value instanceof String s ? s : null;
    }

    private Map<String, Object> toMap(JobStatus status) {
        Map<String, Object> map = new HashMap<>();
        map.put("jobName", status.jobName());
        map.put("phase", status.phase().name());
        map.put("message", status.message());
        map.put("submittedAt", status.submittedAt() != null ? status.submittedAt().toString() : null);
        map.put("completedAt", status.completedAt() != null ? status.completedAt().toString() : null);
        return map;
    }
}
