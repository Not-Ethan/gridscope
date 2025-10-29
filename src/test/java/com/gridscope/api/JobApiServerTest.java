package com.gridscope.api;

import com.gridscope.dispatcher.JobDispatcher;
import com.gridscope.metrics.MetricsExporter;
import com.gridscope.model.JobStatus;
import com.gridscope.model.JobStatus.Phase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

public class JobApiServerTest {

    private JobDispatcher dispatcher;
    private MetricsExporter metricsExporter;
    private JobApiServer server;
    private int port;
    private HttpClient httpClient;

    @BeforeEach
    void setUp() throws Exception {
        dispatcher = Mockito.mock(JobDispatcher.class);
        metricsExporter = Mockito.mock(MetricsExporter.class);
        server = new JobApiServer(dispatcher, metricsExporter);

        port = findFreePort();
        server.start(port);

        httpClient = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    private int findFreePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }

    @Test
    void test_post_jobs_returns_202_with_pending_status() throws Exception {
        when(dispatcher.submit(any())).thenReturn(
                new JobStatus("smoke-test", Phase.PENDING, "Submitted", Instant.now(), null)
        );

        String body = """
                {"name":"smoke-test","image":"alpine:3.20","command":"echo ok","priority":"standard"}
                """;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/jobs"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(202, response.statusCode());
        assertTrue(response.body().contains("\"phase\":\"PENDING\""),
                "Response body should contain phase PENDING but was: " + response.body());
        assertTrue(response.body().contains("\"jobName\":\"smoke-test\""),
                "Response body should contain jobName smoke-test but was: " + response.body());
    }

    @Test
    void test_post_jobs_returns_400_for_missing_name() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/jobs"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("error"),
                "Response body should contain 'error' but was: " + response.body());
    }

    @Test
    void test_post_jobs_returns_400_for_invalid_priority() throws Exception {
        String body = """
                {"name":"smoke-test","image":"alpine:3.20","command":"echo ok","priority":"invalid"}
                """;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/jobs"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(400, response.statusCode());
    }

    @Test
    void test_get_job_returns_200_with_status() throws Exception {
        when(dispatcher.getStatus(eq("smoke-test"))).thenReturn(
                new JobStatus("smoke-test", Phase.RUNNING, "Running", Instant.now(), null)
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/jobs/smoke-test"))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"jobName\":\"smoke-test\""),
                "Response body should contain jobName smoke-test but was: " + response.body());
        assertTrue(response.body().contains("\"phase\":\"RUNNING\""),
                "Response body should contain phase RUNNING but was: " + response.body());
    }

    @Test
    void test_get_job_returns_404_for_unknown() throws Exception {
        when(dispatcher.getStatus(eq("nonexistent"))).thenReturn(null);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/jobs/nonexistent"))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(404, response.statusCode());
    }

    @Test
    void test_delete_job_returns_200_with_cancelled_status() throws Exception {
        when(dispatcher.cancel(eq("smoke-test"))).thenReturn(
                new JobStatus("smoke-test", Phase.CANCELLED, "Cancelled", Instant.now(), Instant.now())
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/jobs/smoke-test"))
                .DELETE()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"phase\":\"CANCELLED\""),
                "Response body should contain phase CANCELLED but was: " + response.body());
    }

    @Test
    void test_metrics_endpoint_returns_prometheus_text() throws Exception {
        when(metricsExporter.scrape()).thenReturn(
                "# HELP gridscope_queue_depth Number of PENDING jobs\n" +
                "# TYPE gridscope_queue_depth gauge\n" +
                "gridscope_queue_depth 0.0\n"
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/metrics"))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        String contentType = response.headers().firstValue("content-type").orElse("");
        assertTrue(contentType.contains("text/plain"),
                "Content-Type should be text/plain but was: " + contentType);
        assertTrue(response.body().contains("gridscope_queue_depth"),
                "Response body should contain gridscope_queue_depth but was: " + response.body());
    }
}
