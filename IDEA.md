# GridScope

## Concept

GridScope is a Kubernetes-native distributed job orchestrator and observability pipeline designed for HPC image processing workloads. Built in Java, it exposes a CLI and REST API that submits containerized image analysis jobs to a private Kubernetes cluster, tracks their lifecycle, and exports granular Prometheus metrics (queue depth, pod resource utilization, job latency percentiles) that feed pre-provisioned Grafana dashboards. Rather than a generic job runner, GridScope implements priority-based scheduling with configurable resource quotas per job class, ensuring high-priority inspection workloads preempt lower-priority batch tasks without manual operator intervention.

## Why This Fits the Role

This project directly mirrors the intern's core responsibilities at KLA LS-SWIFT: containerizing and deploying distributed applications on a private Kubernetes cluster, and exporting metrics/tracing data into Prometheus and Grafana visualizations. The domain (image processing job scheduling on HPC infrastructure) maps precisely to KLA's patterned wafer inspection workloads. The Java + Linux + Docker + Kubernetes stack matches every required technical skill listed, and the observability pipeline (metrics, tracing) covers the explicit Prometheus/Grafana deliverable from the job description.

## Key Features

1. **Priority-Aware Job Dispatcher** — Jobs are submitted with a priority class (critical, standard, batch); the dispatcher evaluates cluster node pressure via the Kubernetes API before scheduling, preempting lower-priority pods when resources are constrained. Priority decisions are logged with structured JSON for post-hoc analysis.

2. **Custom Prometheus Metrics Exporter** — A Java Micrometer-based exporter runs as a sidecar in each job pod, publishing per-job metrics: `gridscope_job_duration_seconds`, `gridscope_queue_depth`, `gridscope_pod_cpu_throttle_ratio`. A ServiceMonitor CRD wires these into the cluster's Prometheus instance automatically on deploy.

3. **Grafana Dashboard-as-Code Provisioning** — Grafana dashboards are defined as JSON models version-controlled in the repo and applied via Kubernetes ConfigMaps at deploy time. Dashboards cover job throughput, p50/p95/p99 latency, and node saturation — no manual dashboard creation required.

4. **Distributed Tracing with OpenTelemetry** — Each job propagates a trace context (W3C TraceContext headers) through its lifecycle phases (submit → schedule → execute → complete). Spans are exported to a Jaeger collector deployed in the cluster, enabling end-to-end latency breakdown across distributed components.

5. **Resource Quota Enforcement per Job Class** — Kubernetes ResourceQuota and LimitRange objects are generated per job class at deploy time, preventing any single workload class from exhausting cluster capacity. The dispatcher validates quota headroom before submission and surfaces a clear rejection reason when limits are exceeded.

## Keyword Coverage Report

### Tier 1 — Core Architecture
| Keyword | Justification |
|---|---|
| Java | Primary implementation language for dispatcher, exporter, and CLI |
| Kubernetes | Core deployment target; Jobs, Pods, ServiceMonitors, ResourceQuotas all used |
| Docker | Every job runs in a container; multi-stage Dockerfile produces the job image |
| Prometheus | Metrics scrape target via Micrometer exporter + ServiceMonitor CRD |
| Grafana | Dashboards provisioned via ConfigMap-backed dashboard-as-code |
| Linux | All containers run on Linux; cgroup-aware resource accounting in the exporter |

### Tier 2 — Surface Integration
| Keyword | File / Artifact |
|---|---|
| OpenTelemetry / Jaeger | `otel-collector.yaml`, `jaeger-all-in-one.yaml` — tracing backend deployed alongside app |
| Helm | `chart/` directory packages all Kubernetes manifests for one-command deploy |
| GitHub Actions CI | `.github/workflows/ci.yml` — builds Docker image, runs unit tests, pushes to registry |
| Maven | `pom.xml` with shade plugin to produce fat JAR for container image |
| YAML / ConfigMap | `grafana-dashboards-cm.yaml`, `prometheus-rules.yaml` for config-as-code |

### Tier 3 — Documentation Only (ADRs)
| Keyword | ADR Topic |
|---|---|
| C/C++ | `docs/adr/001-language-choice.md` — considered C++ for performance-critical dispatcher loop; chose Java for ecosystem (Fabric8 Kubernetes client, Micrometer) and team maintainability |
| Serverless (Knative) | `docs/adr/002-scheduling-model.md` — evaluated Knative for event-driven job dispatch; rejected due to cold-start latency incompatibility with HPC SLA requirements |
| Apache Spark | `docs/adr/003-distributed-compute.md` — evaluated Spark for distributed image processing; rejected as over-engineered for the targeted job granularity; raw Kubernetes Jobs sufficient |
| Redis (queue backend) | `docs/adr/004-queue-backend.md` — considered Redis Streams for durable job queuing; deferred to Kubernetes Job objects as the source of truth to reduce operational complexity |

### Not Covered
| Keyword | Reason |
|---|---|
| C/C++ build scripts | Role lists this as "ability to understand" not build; covered in ADR instead of active code |
| Virtualization (VM-level) | Scope targets container-level isolation; VM hypervisor config out of scope for an intern project |
| Network stack internals | Implicitly exercised via Kubernetes CNI and service mesh but not explicitly implemented |
| GPU scheduling | Relevant to AI workloads at KLA but adds significant cluster dependency; excluded to keep project runnable on a standard kind/minikube cluster |
