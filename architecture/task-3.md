# Task 3: HTTP API + Metrics + Tracing

## System Overview

This task layers observability and a REST interface on top of the dispatcher. `JobApiServer.java` runs a Javalin HTTP server exposing `/jobs` CRUD endpoints and delegates job operations to `JobDispatcher`. `MetricsExporter.java` registers three custom Micrometer gauges and timers into a Prometheus registry, which is exposed at `/metrics` by the same server. `TracingConfig.java` initializes the OpenTelemetry SDK, configures an OTLP exporter targeting the in-cluster Jaeger collector, and provides a `Tracer` instance used to instrument the submit → schedule → execute → complete lifecycle. All three components use the shared domain models from Task 1.

## Files to Implement

### src/main/java/com/gridscope/api/JobApiServer.java

**Responsibilities:**
- Start a Javalin HTTP server on a configurable port (default 8080)
- Expose REST endpoints: `POST /jobs`, `GET /jobs/{name}`, `DELETE /jobs/{name}`
- Delegate all job operations to `JobDispatcher`
- Return `JobStatus` as JSON in all responses
- Return HTTP 400 for invalid requests, 404 for unknown jobs, 500 for unexpected errors
- Expose `/metrics` endpoint serving Prometheus text format from `MetricsExporter`

**Public Interface:**
```java
package com.gridscope.api;

import com.gridscope.dispatcher.JobDispatcher;
import com.gridscope.metrics.MetricsExporter;
import io.javalin.Javalin;

public class JobApiServer {

    public JobApiServer(JobDispatcher dispatcher, MetricsExporter metricsExporter);

    /**
     * Starts the Javalin server and registers all routes.
     * @param port TCP port to bind (typically 8080)
     * @return the running Javalin instance (for shutdown in tests)
     */
    public Javalin start(int port);

    /**
     * Stops the server. Idempotent.
     */
    public void stop();
}
```

**Route Contract:**

| Method | Path | Request Body | Success Response | Error Response |
|--------|------|-------------|-----------------|----------------|
| POST | /jobs | `{"name":"...", "image":"...", "command":"...", "priority":"standard"}` | 202 + `JobStatus` JSON | 400 `{"error":"..."}` |
| GET | /jobs/{name} | — | 200 + `JobStatus` JSON | 404 `{"error":"Job not found"}` |
| DELETE | /jobs/{name} | — | 200 + `JobStatus` JSON | 404 `{"error":"Job not found"}` |
| GET | /metrics | — | 200 Prometheus text | — |

**Dependencies:**
- `com.gridscope.dispatcher.JobDispatcher` (from task-2)
- `com.gridscope.metrics.MetricsExporter` (defined in this task)
- `com.gridscope.model.JobRequest`, `JobStatus` (from task-1)

**Example Usage:**
```java
JobApiServer server = new JobApiServer(dispatcher, metricsExporter);
Javalin app = server.start(8080);
// POST http://localhost:8080/jobs
// {"name":"smoke-test","image":"alpine","command":"echo ok","priority":"standard"}
// → 202 {"jobName":"smoke-test","phase":"PENDING",...}
server.stop();
```

---

### src/main/java/com/gridscope/metrics/MetricsExporter.java

**Responsibilities:**
- Create and configure a `PrometheusMeterRegistry` (Micrometer)
- Register a gauge: `gridscope_queue_depth` — number of PENDING jobs (updated via callback)
- Register a timer: `gridscope_job_duration_seconds` — records job execution time
- Register a gauge: `gridscope_pod_cpu_throttle_ratio` — ratio of throttled CPU (0.0–1.0)
- Expose `scrape()` method returning Prometheus text format
- Expose methods to record job completion events and update gauge values

**Public Interface:**
```java
package com.gridscope.metrics;

import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.time.Duration;

public class MetricsExporter {

    public MetricsExporter();

    /**
     * Returns the underlying Prometheus registry (for advanced wiring).
     */
    public PrometheusMeterRegistry getRegistry();

    /**
     * Scrapes metrics and returns Prometheus text-format string.
     */
    public String scrape();

    /**
     * Updates the queue depth gauge to the given value.
     * @param depth current number of PENDING jobs
     */
    public void setQueueDepth(int depth);

    /**
     * Records a completed job's duration.
     * @param duration wall-clock time from submit to complete
     */
    public void recordJobDuration(Duration duration);

    /**
     * Updates the CPU throttle ratio gauge.
     * @param ratio value in [0.0, 1.0]
     */
    public void setCpuThrottleRatio(double ratio);
}
```

**Dependencies:**
- `io.micrometer:micrometer-registry-prometheus` (external library)

**Example Usage:**
```java
MetricsExporter exporter = new MetricsExporter();
exporter.setQueueDepth(3);
exporter.recordJobDuration(Duration.ofSeconds(45));
exporter.setCpuThrottleRatio(0.12);
String prometheusText = exporter.scrape();
// contains: gridscope_queue_depth 3.0
```

---

### src/main/java/com/gridscope/tracing/TracingConfig.java

**Responsibilities:**
- Initialize OpenTelemetry SDK with an OTLP gRPC exporter (endpoint configurable via env var `OTEL_EXPORTER_OTLP_ENDPOINT`, default `http://localhost:4317`)
- Configure W3C TraceContext propagator
- Expose a `getTracer()` method returning the named `Tracer` instance for use across the application
- Provide static helper to start/end spans for each lifecycle phase: `submit`, `schedule`, `execute`, `complete`

**Public Interface:**
```java
package com.gridscope.tracing;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;

public class TracingConfig {

    private static final String INSTRUMENTATION_NAME = "com.gridscope";
    private static final String DEFAULT_OTLP_ENDPOINT = "http://localhost:4317";

    /**
     * Initializes the OpenTelemetry SDK. Must be called once at startup.
     * Reads OTEL_EXPORTER_OTLP_ENDPOINT env var; falls back to DEFAULT_OTLP_ENDPOINT.
     */
    public static void initialize();

    /**
     * Returns the application Tracer. Call initialize() before calling this.
     */
    public static Tracer getTracer();

    /**
     * Starts a span for a named lifecycle phase and job.
     * @param phase one of: "submit", "schedule", "execute", "complete"
     * @param jobName the job being traced
     * @return the started Span (caller must end it)
     */
    public static Span startPhaseSpan(String phase, String jobName);
}
```

**Dependencies:**
- `io.opentelemetry:opentelemetry-sdk` (external library)
- `io.opentelemetry:opentelemetry-exporter-otlp` (external library)

**Example Usage:**
```java
TracingConfig.initialize();
Tracer tracer = TracingConfig.getTracer();

Span span = TracingConfig.startPhaseSpan("submit", "smoke-test");
try (Scope scope = span.makeCurrent()) {
    dispatcher.submit(request);
} finally {
    span.end();
}
```

---

## Dependency Contracts (Read-Only)

### From task-1: com/gridscope/model/JobRequest.java

```java
public record JobRequest(String name, String image, String command, PriorityClass priority) {}
```

### From task-1: com/gridscope/model/JobStatus.java

```java
public record JobStatus(String jobName, Phase phase, String message, Instant submittedAt, Instant completedAt) {
    public enum Phase { PENDING, SCHEDULED, RUNNING, SUCCEEDED, FAILED, CANCELLED }
}
```

### From task-2: com/gridscope/dispatcher/JobDispatcher.java

```java
public class JobDispatcher {
    public JobStatus submit(JobRequest request);
    public JobStatus getStatus(String jobName);
    public JobStatus cancel(String jobName);
}
```

---

## Test Expectations

### Unit Tests

**`JobApiServerTest.java`** — `src/test/java/com/gridscope/api/JobApiServerTest.java`

Use Javalin's test utilities or `java.net.http.HttpClient` against a real server started on an ephemeral port.

- [ ] `test_post_jobs_returns_202_with_pending_status`: `POST /jobs` with valid JSON body → HTTP 202, response body contains `"phase":"PENDING"`, `"jobName":"smoke-test"`
- [ ] `test_post_jobs_returns_400_for_missing_name`: `POST /jobs` with `{}` → HTTP 400, response body contains `"error"`
- [ ] `test_post_jobs_returns_400_for_invalid_priority`: `POST /jobs` with `"priority":"invalid"` → HTTP 400
- [ ] `test_get_job_returns_200_with_status`: Given dispatcher returns a `JobStatus`, `GET /jobs/smoke-test` → HTTP 200, JSON matches job status
- [ ] `test_get_job_returns_404_for_unknown`: Given dispatcher returns null/throws for unknown job, `GET /jobs/nonexistent` → HTTP 404
- [ ] `test_delete_job_returns_200_with_cancelled_status`: `DELETE /jobs/smoke-test` → HTTP 200, `"phase":"CANCELLED"`
- [ ] `test_metrics_endpoint_returns_prometheus_text`: `GET /metrics` → HTTP 200, `Content-Type: text/plain`, body contains `gridscope_queue_depth`

**`MetricsExporterTest.java`** — `src/test/java/com/gridscope/metrics/MetricsExporterTest.java`

- [ ] `test_scrape_contains_queue_depth_metric`: After `setQueueDepth(5)`, `scrape()` contains `gridscope_queue_depth 5.0`
- [ ] `test_scrape_contains_job_duration_metric`: After `recordJobDuration(Duration.ofSeconds(30))`, `scrape()` contains `gridscope_job_duration_seconds`
- [ ] `test_scrape_contains_cpu_throttle_ratio_metric`: After `setCpuThrottleRatio(0.25)`, `scrape()` contains `gridscope_pod_cpu_throttle_ratio 0.25`
- [ ] `test_scrape_returns_nonempty_string`: Fresh `MetricsExporter().scrape()` returns non-null, non-empty string
- [ ] `test_queue_depth_updates_on_multiple_calls`: `setQueueDepth(3)` then `setQueueDepth(7)` → `scrape()` reflects `7.0`, not `3.0`
- [ ] `test_record_job_duration_increments_count`: Two calls to `recordJobDuration(...)` result in count metric of 2 in Prometheus output

**`TracingConfigTest.java`** — `src/test/java/com/gridscope/tracing/TracingConfigTest.java`

- [ ] `test_initialize_does_not_throw`: `TracingConfig.initialize()` completes without exception (OTLP endpoint does not need to be reachable)
- [ ] `test_getTracer_returns_non_null`: After `initialize()`, `getTracer()` returns a non-null `Tracer` instance
- [ ] `test_startPhaseSpan_returns_non_null_span`: `startPhaseSpan("submit", "smoke-test")` returns non-null `Span`
- [ ] `test_startPhaseSpan_span_has_job_attribute`: The returned span has attribute `job.name = "smoke-test"` (inspect via `SpanContext` or use `InMemorySpanExporter`)
- [ ] `test_startPhaseSpan_valid_phases`: Each of `"submit"`, `"schedule"`, `"execute"`, `"complete"` creates a span without exception

### Test Data Requirements

- Mock `JobDispatcher` using Mockito for `JobApiServerTest`
- Mock `MetricsExporter` for server-level tests that don't need metric detail
- POST body JSON: `{"name":"smoke-test","image":"alpine:3.20","command":"echo ok","priority":"standard"}`
- Mock dispatcher `submit()` returns: `new JobStatus("smoke-test", Phase.PENDING, "Submitted", Instant.now(), null)`
- Mock dispatcher `cancel()` returns: `new JobStatus("smoke-test", Phase.CANCELLED, "Cancelled", Instant.now(), Instant.now())`
- Use OpenTelemetry `InMemorySpanExporter` in tracing tests to assert span properties

### Mocking Requirements

- Mock `JobDispatcher` for `JobApiServerTest` — use Mockito
- Mock `KubernetesClient` for dispatcher calls in integration scenario (not needed in unit tests)
- Do NOT mock `MetricsExporter` in `MetricsExporterTest` — test the real implementation
- For tracing tests, configure SDK with `InMemorySpanExporter` instead of OTLP to avoid network calls
- Start the Javalin server on a random free port in `@BeforeEach`, stop it in `@AfterEach`
