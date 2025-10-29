package com.gridscope.dispatcher;

import com.gridscope.k8s.KubernetesClient;
import com.gridscope.model.JobRequest;
import com.gridscope.model.JobStatus;
import com.gridscope.model.PriorityClass;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import io.fabric8.kubernetes.api.model.ResourceQuotaStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class JobDispatcher {

    private static final Logger logger = LoggerFactory.getLogger(JobDispatcher.class);

    private final KubernetesClient k8s;
    // In-memory registry: job name → priority class (for preemption decisions)
    private final Map<String, PriorityClass> jobRegistry = new HashMap<>();

    public JobDispatcher(KubernetesClient kubernetesClient) {
        this.k8s = kubernetesClient;
    }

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
    public JobStatus submit(JobRequest request) {
        String priorityKey = request.priority().name().toLowerCase();
        ResourceQuota quota = k8s.getResourceQuota(priorityKey);

        if (hasQuotaHeadroom(quota)) {
            k8s.createJob(request);
            jobRegistry.put(request.name(), request.priority());
            logDecision(request.name(), "accepted");
            return new JobStatus(request.name(), JobStatus.Phase.PENDING, "submitted", Instant.now(), null);
        }

        // No headroom — try CRITICAL preemption of BATCH jobs
        if (request.priority() == PriorityClass.CRITICAL) {
            List<String> preemptibleJobs = jobRegistry.entrySet().stream()
                    .filter(e -> e.getValue() == PriorityClass.BATCH)
                    .map(Map.Entry::getKey)
                    .filter(name -> k8s.getJobPhase(name) == JobStatus.Phase.RUNNING)
                    .collect(Collectors.toList());

            if (!preemptibleJobs.isEmpty()) {
                for (String batchJobName : preemptibleJobs) {
                    k8s.deleteJob(batchJobName);
                    jobRegistry.remove(batchJobName);
                }
                logDecision(request.name(), "preempted-batch");
                k8s.createJob(request);
                jobRegistry.put(request.name(), request.priority());
                return new JobStatus(request.name(), JobStatus.Phase.PENDING, "submitted after preemption", Instant.now(), null);
            }
        }

        // Quota exceeded, no preemption possible
        String reason = "quota exceeded for priority " + priorityKey;
        logDecision(request.name(), "rejected");
        return new JobStatus(request.name(), JobStatus.Phase.FAILED, reason, Instant.now(), null);
    }

    /**
     * Returns the current status of a job by name.
     * Delegates to KubernetesClient.getJobPhase().
     */
    public JobStatus getStatus(String jobName) {
        JobStatus.Phase phase = k8s.getJobPhase(jobName);
        return new JobStatus(jobName, phase, null, null, null);
    }

    /**
     * Cancels a running job by deleting the Kubernetes Job object.
     * Returns CANCELLED status on success.
     */
    public JobStatus cancel(String jobName) {
        k8s.deleteJob(jobName);
        jobRegistry.remove(jobName);
        return new JobStatus(jobName, JobStatus.Phase.CANCELLED, "cancelled", Instant.now(), null);
    }

    private boolean hasQuotaHeadroom(ResourceQuota quota) {
        if (quota == null) {
            return true; // No quota = unlimited
        }
        ResourceQuotaStatus status = quota.getStatus();
        if (status == null || status.getHard() == null || status.getUsed() == null) {
            return true;
        }

        Map<String, Quantity> hard = status.getHard();
        Map<String, Quantity> used = status.getUsed();

        // Check CPU headroom (check both "cpu" and "requests.cpu" keys)
        Quantity hardCpu = hard.containsKey("requests.cpu") ? hard.get("requests.cpu") : hard.get("cpu");
        Quantity usedCpu = used.containsKey("requests.cpu") ? used.get("requests.cpu") : used.get("cpu");

        if (hardCpu != null && usedCpu != null) {
            BigDecimal hardVal = parseCpu(hardCpu);
            BigDecimal usedVal = parseCpu(usedCpu);
            if (usedVal.compareTo(hardVal) >= 0) {
                return false;
            }
        }

        return true;
    }

    private BigDecimal parseCpu(Quantity q) {
        if (q == null) return BigDecimal.ZERO;
        String amount = q.getAmount();
        if (amount == null || amount.isEmpty()) return BigDecimal.ZERO;
        String format = q.getFormat();
        if ("m".equals(format)) {
            return new BigDecimal(amount).divide(BigDecimal.valueOf(1000), 10, RoundingMode.HALF_UP);
        }
        try {
            return new BigDecimal(amount);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private void logDecision(String jobName, String decision) {
        logger.info("{\"jobName\": \"{}\", \"decision\": \"{}\"}", jobName, decision);
    }
}
