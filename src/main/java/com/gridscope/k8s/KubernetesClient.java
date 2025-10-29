package com.gridscope.k8s;

import com.gridscope.model.JobRequest;
import com.gridscope.model.JobStatus;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import io.fabric8.kubernetes.api.model.batch.v1.Job;
import io.fabric8.kubernetes.api.model.batch.v1.JobBuilder;

import java.util.List;

public class KubernetesClient {

    private static final String NAMESPACE = "gridscope";

    private final io.fabric8.kubernetes.client.KubernetesClient fabric8Client;

    public KubernetesClient(io.fabric8.kubernetes.client.KubernetesClient fabric8Client) {
        this.fabric8Client = fabric8Client;
    }

    /**
     * Creates a Kubernetes Job from the request.
     * Labels job with: app=gridscope, priority=<priorityClass>, job-name=<name>
     *
     * @throws KubernetesOperationException on API failure
     */
    public void createJob(JobRequest request) {
        try {
            Job job = new JobBuilder()
                    .withNewMetadata()
                        .withName(request.name())
                        .withNamespace(NAMESPACE)
                        .addToLabels("app", "gridscope")
                        .addToLabels("priority", request.priority().name().toLowerCase())
                        .addToLabels("job-name", request.name())
                    .endMetadata()
                    .withNewSpec()
                        .withNewTemplate()
                            .withNewSpec()
                                .withRestartPolicy("Never")
                                .addNewContainer()
                                    .withName(request.name())
                                    .withImage(request.image())
                                    .withCommand("/bin/sh", "-c", request.command())
                                .endContainer()
                            .endSpec()
                        .endTemplate()
                    .endSpec()
                    .build();

            fabric8Client.batch().v1().jobs()
                    .inNamespace(NAMESPACE)
                    .resource(job)
                    .create();
        } catch (io.fabric8.kubernetes.client.KubernetesClientException e) {
            throw new KubernetesOperationException("Failed to create job: " + request.name(), e);
        }
    }

    /**
     * Deletes the Kubernetes Job and its pods by job name.
     * No-op if job does not exist.
     *
     * @throws KubernetesOperationException on API failure
     */
    public void deleteJob(String jobName) {
        try {
            fabric8Client.batch().v1().jobs()
                    .inNamespace(NAMESPACE)
                    .withName(jobName)
                    .delete();
        } catch (io.fabric8.kubernetes.client.KubernetesClientException e) {
            throw new KubernetesOperationException("Failed to delete job: " + jobName, e);
        }
    }

    /**
     * Lists all pods in the gridscope namespace with label job-name=<jobName>.
     */
    public List<Pod> listPodsForJob(String jobName) {
        try {
            return fabric8Client.pods()
                    .inNamespace(NAMESPACE)
                    .withLabel("job-name", jobName)
                    .list()
                    .getItems();
        } catch (io.fabric8.kubernetes.client.KubernetesClientException e) {
            throw new KubernetesOperationException("Failed to list pods for job: " + jobName, e);
        }
    }

    /**
     * Reads the ResourceQuota named "gridscope-<priorityClass>" in the gridscope namespace.
     * Returns null if quota does not exist for that class.
     */
    public ResourceQuota getResourceQuota(String priorityClass) {
        try {
            return fabric8Client.resourceQuotas()
                    .inNamespace(NAMESPACE)
                    .withName("gridscope-" + priorityClass)
                    .get();
        } catch (io.fabric8.kubernetes.client.KubernetesClientException e) {
            throw new KubernetesOperationException("Failed to get resource quota for: " + priorityClass, e);
        }
    }

    /**
     * Retrieves current pod phase for a named job (derived from pod list).
     * Returns JobStatus.Phase.PENDING if no pods found.
     */
    public JobStatus.Phase getJobPhase(String jobName) {
        List<Pod> pods = listPodsForJob(jobName);
        if (pods.isEmpty()) {
            return JobStatus.Phase.PENDING;
        }

        Pod pod = pods.get(0);
        String phase = pod.getStatus() != null ? pod.getStatus().getPhase() : null;
        if (phase == null) {
            return JobStatus.Phase.PENDING;
        }

        return switch (phase) {
            case "Running"   -> JobStatus.Phase.RUNNING;
            case "Succeeded" -> JobStatus.Phase.SUCCEEDED;
            case "Failed"    -> JobStatus.Phase.FAILED;
            case "Pending"   -> JobStatus.Phase.PENDING;
            default          -> JobStatus.Phase.PENDING;
        };
    }
}
