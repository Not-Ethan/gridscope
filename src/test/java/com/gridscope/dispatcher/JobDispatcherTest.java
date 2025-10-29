package com.gridscope.dispatcher;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.gridscope.k8s.KubernetesClient;
import com.gridscope.model.JobRequest;
import com.gridscope.model.JobStatus;
import com.gridscope.model.PriorityClass;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import io.fabric8.kubernetes.api.model.ResourceQuotaBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobDispatcherTest {

    @Mock
    private KubernetesClient k8s;

    private JobDispatcher dispatcher;
    private java.lang.AutoCloseable mocks;

    private static final JobRequest standardReq =
            new JobRequest("smoke-test", "alpine:3.20", "echo ok", PriorityClass.STANDARD);
    private static final JobRequest criticalReq =
            new JobRequest("critical-job", "alpine:3.20", "echo ok", PriorityClass.CRITICAL);

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        dispatcher = new JobDispatcher(k8s);
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    private ResourceQuota buildQuota(String hardCpu, String usedCpu) {
        return new ResourceQuotaBuilder()
                .withNewStatus()
                    .addToHard("cpu", new Quantity(hardCpu))
                    .addToUsed("cpu", new Quantity(usedCpu))
                .endStatus()
                .build();
    }

    @Test
    void test_submit_standard_job_within_quota_returns_pending() {
        when(k8s.getResourceQuota("standard")).thenReturn(buildQuota("4", "1"));

        JobStatus status = dispatcher.submit(standardReq);

        verify(k8s).createJob(standardReq);
        assertEquals(JobStatus.Phase.PENDING, status.phase());
        assertEquals("smoke-test", status.jobName());
    }

    @Test
    void test_submit_returns_failed_when_quota_exhausted() {
        // CPU used == hard: quota exhausted; no BATCH pods to preempt (STANDARD cannot preempt)
        when(k8s.getResourceQuota("standard")).thenReturn(buildQuota("4", "4"));

        JobStatus status = dispatcher.submit(standardReq);

        assertEquals(JobStatus.Phase.FAILED, status.phase());
        assertNotNull(status.message());
        assertTrue(status.message().toLowerCase().contains("quota"),
                "Expected message to contain 'quota', got: " + status.message());
        verify(k8s, never()).createJob(any());
    }

    @Test
    void test_submit_critical_preempts_batch_pods() {
        // First register a BATCH job by submitting it while quota is available
        JobRequest batchReq = new JobRequest("batch-job", "alpine:3.20", "echo batch", PriorityClass.BATCH);
        when(k8s.getResourceQuota("batch")).thenReturn(buildQuota("4", "1"));
        dispatcher.submit(batchReq);

        // Now CRITICAL arrives with quota exhausted, but batch job is running
        when(k8s.getResourceQuota("critical")).thenReturn(buildQuota("4", "4"));
        when(k8s.getJobPhase("batch-job")).thenReturn(JobStatus.Phase.RUNNING);

        JobStatus status = dispatcher.submit(criticalReq);

        // Batch job must be deleted before CRITICAL job is created
        verify(k8s).deleteJob("batch-job");
        verify(k8s).createJob(criticalReq);
        assertEquals(JobStatus.Phase.PENDING, status.phase());
    }

    @Test
    void test_submit_critical_fails_if_only_standard_pods_running() {
        // Register a STANDARD job (not BATCH, so not preemptible)
        when(k8s.getResourceQuota("standard")).thenReturn(buildQuota("4", "1"));
        dispatcher.submit(new JobRequest("standard-job", "alpine:3.20", "echo std", PriorityClass.STANDARD));

        // CRITICAL arrives with exhausted quota; only STANDARD pods are running
        when(k8s.getResourceQuota("critical")).thenReturn(buildQuota("4", "4"));
        when(k8s.getJobPhase("standard-job")).thenReturn(JobStatus.Phase.RUNNING);

        JobStatus status = dispatcher.submit(criticalReq);

        assertEquals(JobStatus.Phase.FAILED, status.phase(),
                "CRITICAL should fail when only STANDARD pods are running (cannot preempt standard)");
        verify(k8s, never()).deleteJob("standard-job");
    }

    @Test
    void test_getStatus_delegates_to_k8s_getJobPhase() {
        when(k8s.getJobPhase("smoke-test")).thenReturn(JobStatus.Phase.RUNNING);

        JobStatus status = dispatcher.getStatus("smoke-test");

        verify(k8s).getJobPhase("smoke-test");
        assertEquals(JobStatus.Phase.RUNNING, status.phase());
        assertEquals("smoke-test", status.jobName());
    }

    @Test
    void test_cancel_calls_deleteJob_and_returns_cancelled() {
        JobStatus status = dispatcher.cancel("smoke-test");

        verify(k8s).deleteJob("smoke-test");
        assertEquals(JobStatus.Phase.CANCELLED, status.phase());
        assertEquals("smoke-test", status.jobName());
    }

    @Test
    void test_submit_logs_decision_json() {
        ch.qos.logback.classic.Logger dispatcherLogger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(JobDispatcher.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        dispatcherLogger.addAppender(listAppender);

        try {
            when(k8s.getResourceQuota("standard")).thenReturn(buildQuota("4", "1"));
            dispatcher.submit(standardReq);

            List<ILoggingEvent> logs = listAppender.list;
            assertFalse(logs.isEmpty(), "Expected at least one log event after submit");

            boolean hasStructuredLog = logs.stream()
                    .anyMatch(e -> e.getFormattedMessage().contains("jobName")
                               && e.getFormattedMessage().contains("decision"));
            assertTrue(hasStructuredLog,
                    "Expected structured JSON log containing 'jobName' and 'decision' keys");
        } finally {
            dispatcherLogger.detachAppender(listAppender);
        }
    }
}
