package com.gridscope;

import com.gridscope.model.JobRequest;
import com.gridscope.model.JobStatus;
import com.gridscope.model.PriorityClass;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class MainTest {

    // ---- PriorityClass tests ----

    @Test
    void test_fromString_critical_case_insensitive() {
        assertEquals(PriorityClass.CRITICAL, PriorityClass.fromString("critical"));
        assertEquals(PriorityClass.CRITICAL, PriorityClass.fromString("CRITICAL"));
    }

    @Test
    void test_fromString_standard() {
        assertEquals(PriorityClass.STANDARD, PriorityClass.fromString("standard"));
    }

    @Test
    void test_fromString_batch() {
        assertEquals(PriorityClass.BATCH, PriorityClass.fromString("batch"));
    }

    @Test
    void test_fromString_unknown_throws() {
        assertThrows(IllegalArgumentException.class, () -> PriorityClass.fromString("unknown"));
    }

    @Test
    void test_fromString_null_throws() {
        assertThrows(IllegalArgumentException.class, () -> PriorityClass.fromString(null));
    }

    // ---- JobRequest tests ----

    @Test
    void test_valid_construction() {
        assertDoesNotThrow(() -> new JobRequest("job-1", "alpine", "echo ok", PriorityClass.STANDARD));
    }

    @Test
    void test_null_name_throws() {
        assertThrows(IllegalArgumentException.class,
            () -> new JobRequest(null, "alpine", "echo ok", PriorityClass.STANDARD));
    }

    @Test
    void test_blank_image_throws() {
        assertThrows(IllegalArgumentException.class,
            () -> new JobRequest("job-1", "", "echo ok", PriorityClass.STANDARD));
    }

    @Test
    void test_null_command_throws() {
        assertThrows(IllegalArgumentException.class,
            () -> new JobRequest("job-1", "alpine", null, PriorityClass.STANDARD));
    }

    @Test
    void test_null_priority_throws() {
        assertThrows(IllegalArgumentException.class,
            () -> new JobRequest("job-1", "alpine", "echo ok", null));
    }

    // ---- JobStatus tests ----

    @Test
    void test_job_status_construction() {
        Instant now = Instant.now();
        JobStatus status = new JobStatus("smoke-test", JobStatus.Phase.RUNNING, "Pod started", now, null);
        assertEquals("smoke-test", status.jobName());
        assertEquals(JobStatus.Phase.RUNNING, status.phase());
        assertEquals("Pod started", status.message());
        assertEquals(now, status.submittedAt());
        assertNull(status.completedAt());
    }

    @Test
    void test_job_status_all_phases_exist() {
        assertNotNull(JobStatus.Phase.PENDING);
        assertNotNull(JobStatus.Phase.SCHEDULED);
        assertNotNull(JobStatus.Phase.RUNNING);
        assertNotNull(JobStatus.Phase.SUCCEEDED);
        assertNotNull(JobStatus.Phase.FAILED);
        assertNotNull(JobStatus.Phase.CANCELLED);
    }

    // ---- CLI (Main) tests ----

    @Test
    void test_submit_command_requires_name() {
        CommandLine cmd = new CommandLine(new Main());
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        cmd.setErr(new PrintWriter(err, true));
        int exitCode = cmd.execute("submit", "--image", "alpine", "--cmd", "echo ok");
        assertNotEquals(0, exitCode);
    }

    @Test
    void test_submit_command_requires_image() {
        CommandLine cmd = new CommandLine(new Main());
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        cmd.setErr(new PrintWriter(err, true));
        int exitCode = cmd.execute("submit", "--name", "job-1", "--cmd", "echo ok");
        assertNotEquals(0, exitCode);
    }

    @Test
    void test_submit_command_requires_cmd() {
        CommandLine cmd = new CommandLine(new Main());
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        cmd.setErr(new PrintWriter(err, true));
        int exitCode = cmd.execute("submit", "--name", "job-1", "--image", "alpine");
        assertNotEquals(0, exitCode);
    }

    @Test
    void test_submit_command_default_priority_is_standard() {
        CommandLine cmd = new CommandLine(new Main());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cmd.setOut(new PrintWriter(out, true));
        int exitCode = cmd.execute("submit", "--name", "job-1", "--image", "alpine", "--cmd", "echo ok");
        assertEquals(0, exitCode);
        String output = out.toString();
        assertTrue(output.contains("STANDARD"), "Default priority should be STANDARD, got: " + output);
    }

    @Test
    void test_help_flag_exits_zero() {
        CommandLine cmd = new CommandLine(new Main());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cmd.setOut(new PrintWriter(out, true));
        int exitCode = cmd.execute("--help");
        assertEquals(0, exitCode);
    }
}
