# Task 2: Kubernetes Client + Job Dispatcher

## System Overview

This task implements the core scheduling engine of GridScope. `KubernetesClient.java` wraps the Fabric8 Kubernetes client and exposes a clean interface for Job CRUD, Pod listing, and ResourceQuota reads. `JobDispatcher.java` consumes `KubernetesClient` to enforce priority-based scheduling: it checks available cluster headroom, preempts lower-priority pods when resources are constrained, and emits structured JSON logs for every scheduling decision. Both classes use the shared domain models from Task 1.

## Files to Implement

### src/main/java/com/gridscope/k8s/KubernetesClient.java

**Responsibilities:**
- Wrap `io.fabric8.kubernetes.client.KubernetesClient` with a domain-focused interface
- Create Kubernetes Job objects from `JobRequest` (set labels, container spec, restart policy)
- Delete a Job by name (cascade delete pods)
- List pods in the `gridscope` namespace filtered by job-name label
- Read `ResourceQuota` status for a given namespace and job class label
- Translate Fabric8 exceptions into `KubernetesClientException` (re-throw with context)

**Public Interface:**
```java
package com.gridscope.k8s;

import com.gridscope.model.JobRequest;
import com.gridscope.model.JobStatus;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import java.util.List;

public class KubernetesClient {

    private static final String NAMESPACE = "gridscope";

    public KubernetesClient(io.fabric8.kubernetes.client.KubernetesClient fabric8Client);

    /**
     * Creates a Kubernetes Job from the request.
     * Labels job with: app=gridscope, priority=<priorityClass>, job-name=<name>
     * @throws KubernetesOperationException on API failure
     */
    public void createJob(JobRequest request);

    /**
     * Deletes the Kubernetes Job and its pods by job name.
     * No-op if job does not exist.
     * @throws KubernetesOperationException on API failure
     */
    public void deleteJob(String jobName);

    /**
     * Lists all pods in the gridscope namespace with label job-name=<jobName>.
     */
    public List<Pod> listPodsForJob(String jobName);

    /**
     * Reads the ResourceQuota named "gridscope-<priorityClass>" in the gridscope namespace.
     * Returns null if quota does not exist for that class.
     */
    public ResourceQuota getResourceQuota(String priorityClass);

    /**
     * Retrieves current pod phase for a named job (derived from pod list).
     * Returns JobStatus.Phase.PENDING if no pods found.
     */
    public JobStatus.Phase getJobPhase(String jobName);
}
```

**Dependencies:**
- `com.gridscope.model.JobRequest` (from task-1)
- `com.gridscope.model.JobStatus` (from task-1)
- `io.fabric8.kubernetes.client.*` (external library)

**Example Usage:**
```java
io.fabric8.kubernetes.client.KubernetesClient fabric8 = new KubernetesClientBuilder().build();
KubernetesClient client = new KubernetesClient(fabric8);
client.createJob(new JobRequest("my-job", "alpine", "echo ok", PriorityClass.STANDARD));
List<Pod> pods = client.listPodsForJob("my-job");
```

---

### src/main/java/com/gridscope/k8s/KubernetesOperationException.java

**Responsibilities:**
- Checked exception wrapping all Fabric8 API failures with a context message

**Public Interface:**
```java
package com.gridscope.k8s;

public class KubernetesOperationException extends RuntimeException {
    public KubernetesOperationException(String message, Throwable cause);
    public KubernetesOperationException(String message);
}
```

---

### src/main/java/com/gridscope/dispatcher/JobDispatcher.java

**Responsibilities:**
- Accept job submission requests and enforce priority-based scheduling
- Check cluster resource headroom via `KubernetesClient.getResourceQuota()` before scheduling
- Preempt BATCH-priority running pods when a CRITICAL job arrives and resources are constrained
- Emit structured JSON logs (SLF4J + logback) for every scheduling decision (accepted, rejected, preempted)
- Return `JobStatus` after submission attempt
- Reject submissions with a clear reason when quota headroom is insufficient

**Public Interface:**
```java
package com.gridscope.dispatcher;

import com.gridscope.k8s.KubernetesClient;
import com.gridscope.model.JobRequest;
import com.gridscope.model.JobStatus;

public class JobDispatcher {

    public JobDispatcher(KubernetesClient kubernetesClient);

    /**
     * Submits a job, enforcing priority and quota rules.
     *
     * Logic:
     *  1. Validate request (non-null fields — delegate to JobRequest constructor)
     *  2. Read ResourceQuota for the job's priority class
     *  3. If quota headroom is sufficient → createJob → return PENDING status
     *  4. If CRITICAL job and BATCH pods running → preempt BATCH pods → createJob
     *  5. If quota exceeded and no preemption possible → return FAILED status with rejection message
     *
     * @return JobStatus reflecting submission outcome (PENDING or FAILED)
     */
    public JobStatus submit(JobRequest request);

    /**
     * Returns the current status of a job by name.
     * Delegates to KubernetesClient.getJobPhase().
     */
    public JobStatus getStatus(String jobName);

    /**
     * Cancels a running job by deleting the Kubernetes Job object.
     * Returns CANCELLED status on success.
     */
    public JobStatus cancel(String jobName);
}
```

**Dependencies:**
- `com.gridscope.k8s.KubernetesClient` (defined in this task)
- `com.gridscope.model.JobRequest` (from task-1)
- `com.gridscope.model.JobStatus` (from task-1)
- `com.gridscope.model.PriorityClass` (from task-1)

**Example Usage:**
```java
KubernetesClient k8s = new KubernetesClient(fabric8Client);
JobDispatcher dispatcher = new JobDispatcher(k8s);
JobRequest req = new JobRequest("my-job", "alpine", "echo ok", PriorityClass.STANDARD);
JobStatus status = dispatcher.submit(req);
// status.phase() == JobStatus.Phase.PENDING on success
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

### From task-1: com/gridscope/model/PriorityClass.java

```java
public enum PriorityClass { CRITICAL, STANDARD, BATCH;
    public static PriorityClass fromString(String value);
}
```

---

## Test Expectations

### Unit Tests

**`KubernetesClientTest.java`** — `src/test/java/com/gridscope/k8s/KubernetesClientTest.java`

Mock `io.fabric8.kubernetes.client.KubernetesClient` using Mockito.

- [ ] `test_createJob_calls_fabric8_with_correct_labels`: After `createJob(request)`, verify the Fabric8 mock received a `Job` spec with labels `app=gridscope`, `priority=standard`, `job-name=smoke-test`
- [ ] `test_createJob_sets_container_image_and_command`: The created `Job` container spec uses `request.image()` and `request.command()`
- [ ] `test_deleteJob_calls_fabric8_delete`: After `deleteJob("smoke-test")`, verify Fabric8 `delete` was called with matching job name label
- [ ] `test_deleteJob_no_error_when_not_found`: When Fabric8 `delete` returns false/empty, `deleteJob` completes without throwing
- [ ] `test_listPodsForJob_returns_mock_pods`: Given mock returns 2 pods for label `job-name=smoke-test`, `listPodsForJob("smoke-test")` returns list of size 2
- [ ] `test_getJobPhase_running_when_pod_running`: Given 1 pod with phase "Running", `getJobPhase("smoke-test")` returns `JobStatus.Phase.RUNNING`
- [ ] `test_getJobPhase_pending_when_no_pods`: Given empty pod list, `getJobPhase("smoke-test")` returns `JobStatus.Phase.PENDING`
- [ ] `test_getJobPhase_succeeded_when_pod_succeeded`: Given pod with phase "Succeeded", returns `JobStatus.Phase.SUCCEEDED`
- [ ] `test_createJob_wraps_fabric8_exception`: When Fabric8 throws `io.fabric8.kubernetes.client.KubernetesClientException`, `createJob` throws `KubernetesOperationException`

**`JobDispatcherTest.java`** — `src/test/java/com/gridscope/dispatcher/JobDispatcherTest.java`

Mock `KubernetesClient` using Mockito.

- [ ] `test_submit_standard_job_within_quota_returns_pending`: Given quota headroom available, `submit(standardRequest)` calls `k8s.createJob()` and returns status with `phase=PENDING`
- [ ] `test_submit_returns_failed_when_quota_exhausted`: Given quota shows 0 hard/used at limit and no preemptible pods, `submit(standardRequest)` returns status with `phase=FAILED` and message containing "quota"
- [ ] `test_submit_critical_preempts_batch_pods`: Given CRITICAL request, quota exhausted, and batch pods running, verifies `k8s.deleteJob()` is called for each batch pod before `k8s.createJob()` is called
- [ ] `test_submit_critical_fails_if_only_standard_pods_running`: Given CRITICAL request and only STANDARD pods (not BATCH) running, `submit` returns FAILED (cannot preempt standard)
- [ ] `test_getStatus_delegates_to_k8s_getJobPhase`: `getStatus("smoke-test")` calls `k8s.getJobPhase("smoke-test")` and wraps result in `JobStatus`
- [ ] `test_cancel_calls_deleteJob_and_returns_cancelled`: `cancel("smoke-test")` calls `k8s.deleteJob("smoke-test")` and returns status with `phase=CANCELLED`
- [ ] `test_submit_logs_decision_json`: Verify SLF4J logger receives a structured message containing `jobName` and `decision` keys (use logback test appender or Mockito on Logger)

### Test Data Requirements

- `JobRequest standardReq = new JobRequest("smoke-test", "alpine:3.20", "echo ok", PriorityClass.STANDARD)`
- `JobRequest criticalReq = new JobRequest("critical-job", "alpine:3.20", "echo ok", PriorityClass.CRITICAL)`
- Mock `ResourceQuota` with `hard: cpu=4, memory=8Gi` and `used: cpu=3.9, memory=7.9Gi` (quota nearly full)
- Mock pod with `status.phase = "Running"` and label `priority=batch`

### Mocking Requirements

- Mock `io.fabric8.kubernetes.client.KubernetesClient` (Fabric8) for `KubernetesClientTest`
- Mock `com.gridscope.k8s.KubernetesClient` (GridScope wrapper) for `JobDispatcherTest`
- Use Mockito `@Mock` and `@InjectMocks` via `MockitoExtension` JUnit 5 extension
- Do NOT use a real Kubernetes cluster in unit tests
