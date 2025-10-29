package com.gridscope.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class MetricsExporter {

    private final PrometheusMeterRegistry registry;
    private final AtomicInteger queueDepth = new AtomicInteger(0);
    private final AtomicReference<Double> cpuThrottleRatio = new AtomicReference<>(0.0);
    private final Timer jobDurationTimer;

    public MetricsExporter() {
        this.registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);

        Gauge.builder("gridscope_queue_depth", queueDepth, AtomicInteger::get)
                .description("Number of PENDING jobs in the scheduler queue")
                .register(registry);

        this.jobDurationTimer = Timer.builder("gridscope_job_duration")
                .description("Wall-clock time from job submit to completion")
                .register(registry);

        Gauge.builder("gridscope_pod_cpu_throttle_ratio", cpuThrottleRatio, AtomicReference::get)
                .description("Ratio of throttled CPU time across job pods (0.0–1.0)")
                .register(registry);
    }

    /**
     * Returns the underlying Prometheus registry (for advanced wiring).
     */
    public PrometheusMeterRegistry getRegistry() {
        return registry;
    }

    /**
     * Scrapes metrics and returns Prometheus text-format string.
     */
    public String scrape() {
        return registry.scrape();
    }

    /**
     * Updates the queue depth gauge to the given value.
     *
     * @param depth current number of PENDING jobs
     */
    public void setQueueDepth(int depth) {
        queueDepth.set(depth);
    }

    /**
     * Records a completed job's wall-clock duration.
     *
     * @param duration wall-clock time from submit to complete
     */
    public void recordJobDuration(Duration duration) {
        jobDurationTimer.record(duration);
    }

    /**
     * Updates the CPU throttle ratio gauge.
     *
     * @param ratio value in [0.0, 1.0]
     */
    public void setCpuThrottleRatio(double ratio) {
        cpuThrottleRatio.set(ratio);
    }
}
