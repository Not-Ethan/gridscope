package com.gridscope.tracing;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.exporter.otlp.trace.OtlpGrpcSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;

import java.util.concurrent.TimeUnit;

public class TracingConfig {

    private static final String INSTRUMENTATION_NAME = "com.gridscope";
    private static final String DEFAULT_OTLP_ENDPOINT = "http://localhost:4317";

    private static volatile Tracer tracer;
    private static volatile OpenTelemetrySdk openTelemetrySdk;

    /**
     * Initializes the OpenTelemetry SDK. Must be called once at startup.
     * Reads OTEL_EXPORTER_OTLP_ENDPOINT env var; falls back to DEFAULT_OTLP_ENDPOINT.
     * Idempotent — safe to call multiple times (re-initializes on each call).
     */
    public static synchronized void initialize() {
        String endpoint = System.getenv("OTEL_EXPORTER_OTLP_ENDPOINT");
        if (endpoint == null || endpoint.isBlank()) {
            endpoint = DEFAULT_OTLP_ENDPOINT;
        }

        OtlpGrpcSpanExporter exporter = OtlpGrpcSpanExporter.builder()
                .setEndpoint(endpoint)
                .setTimeout(5, TimeUnit.SECONDS)
                .build();

        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(BatchSpanProcessor.builder(exporter).build())
                .build();

        openTelemetrySdk = OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .setPropagators(ContextPropagators.create(
                        W3CTraceContextPropagator.getInstance()))
                .build();

        tracer = openTelemetrySdk.getTracer(INSTRUMENTATION_NAME);
    }

    /**
     * Returns the application Tracer. Call initialize() before calling this.
     */
    public static Tracer getTracer() {
        return tracer;
    }

    /**
     * Starts a span for a named lifecycle phase and job.
     *
     * @param phase   one of: "submit", "schedule", "execute", "complete"
     * @param jobName the job being traced
     * @return the started Span (caller must end it)
     */
    public static Span startPhaseSpan(String phase, String jobName) {
        return tracer.spanBuilder(phase)
                .setAttribute("job.name", jobName)
                .startSpan();
    }
}
