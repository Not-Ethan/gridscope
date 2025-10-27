# GridScope — Technical Specification

## Tech Stack

| Layer | Choice |
|---|---|
| Language | Java 21 |
| Build | Maven 3.9 (shade plugin for fat JAR) |
| Kubernetes client | Fabric8 Kubernetes Client 6.x |
| Metrics | Micrometer + Prometheus registry |
| Tracing | OpenTelemetry Java SDK + OTLP exporter |
| HTTP API | Javalin 6.x (lightweight, no annotation magic) |
| CLI | picocli 4.x |
| Container runtime | Docker (multi-stage build) |
| Cluster tooling | Helm 3, kubectl |
| Observability backends | Prometheus, Grafana, Jaeger |

---

## Features

1. **Priority-Aware Job Dispatcher** — Submits Kubernetes Jobs with priority classes (`critical`, `standard`, `batch`). Checks cluster resource headroom via the Kubernetes API before scheduling; preempts lower-priority pods when constrained.

2. **Prometheus Metrics Exporter** — Micrometer-based exporter publishes `gridscope_job_duration_seconds`, `gridscope_queue_depth`, and `gridscope_pod_cpu_throttle_ratio`. A ServiceMonitor CRD wires metrics into the cluster Prometheus instance.

3. **Grafana Dashboard Provisioning** — Dashboards defined as JSON, stored in the repo, applied via Kubernetes ConfigMaps at deploy time. Covers job throughput, p50/p95/p99 latency, and node saturation.

4. **Distributed Tracing (OpenTelemetry)** — W3C TraceContext headers propagate through submit → schedule → execute → complete lifecycle phases. Spans export to a Jaeger collector in-cluster.

5. **Resource Quota Enforcement** — Kubernetes ResourceQuota and LimitRange objects are generated per job class at deploy time. Dispatcher validates quota headroom before submission.

---

## File/Folder Structure

```
gridscope/
├── src/
│   └── main/
│       └── java/
│           └── com/gridscope/
│               ├── Main.java                  # CLI entrypoint (picocli)
│               ├── api/
│               │   └── JobApiServer.java      # Javalin REST server (/jobs CRUD)
│               ├── dispatcher/
│               │   └── JobDispatcher.java     # Priority scheduling + quota check
│               ├── k8s/
│               │   └── KubernetesClient.java  # Fabric8 wrapper (Jobs, Pods, Quotas)
│               ├── metrics/
│               │   └── MetricsExporter.java   # Micrometer Prometheus registry
│               └── tracing/
│                   └── TracingConfig.java     # OpenTelemetry SDK setup
├── chart/
│   ├── Chart.yaml
│   ├── values.yaml
│   └── templates/
│       ├── deployment.yaml
│       ├── service.yaml
│       ├── servicemonitor.yaml
│       ├── resourcequota.yaml
│       ├── grafana-dashboards-cm.yaml
│       └── prometheus-rules.yaml
├── k8s/
│   ├── otel-collector.yaml
│   └── jaeger-all-in-one.yaml
├── dashboards/
│   └── gridscope-overview.json               # Grafana dashboard JSON model
├── docs/
│   └── decisions/
│       ├── 001-language-choice.md
│       ├── 002-scheduling-model.md
│       ├── 003-distributed-compute.md
│       └── 004-queue-backend.md
├── .github/
│   └── workflows/
│       └── ci.yml                            # Build, test, Docker push
├── Dockerfile
├── pom.xml
└── README.md
```

**Source file count: 6** (within Platform/DevOps limit of 6–10)

---

## Dependencies (pom.xml)

```xml
<!-- Kubernetes -->
io.fabric8:kubernetes-client:6.13.0

<!-- Metrics -->
io.micrometer:micrometer-registry-prometheus:1.13.0

<!-- Tracing -->
io.opentelemetry:opentelemetry-sdk:1.38.0
io.opentelemetry:opentelemetry-exporter-otlp:1.38.0

<!-- HTTP API -->
io.javalin:javalin:6.3.0

<!-- CLI -->
info.picocli:picocli:4.7.6

<!-- Logging -->
org.slf4j:slf4j-api:2.0.13
ch.qos.logback:logback-classic:1.5.6

<!-- Testing -->
org.junit.jupiter:junit-jupiter:5.11.0
org.mockito:mockito-core:5.12.0
```

---

## How to Run

### Prerequisites
- Java 21, Maven 3.9, Docker
- A running Kubernetes cluster (minikube or kind works)
- `kubectl` configured, Helm 3 installed

### Local build
```bash
mvn package -q
java -jar target/gridscope.jar --help
```

### Run in Docker
```bash
docker build -t gridscope:dev .
docker run --rm gridscope:dev --help
```

### Deploy to cluster
```bash
# Deploy tracing + collector
kubectl apply -f k8s/

# Deploy GridScope via Helm
helm install gridscope ./chart \
  --set image.tag=dev \
  --set prometheus.enabled=true

# Submit a test job
kubectl run job-submit --rm -it --image=gridscope:dev -- \
  submit --name smoke-test --priority standard --image alpine --cmd "echo ok"
```

### CI
Push to any branch triggers `.github/workflows/ci.yml`: Maven build → unit tests → Docker image build → push to registry (configure `REGISTRY_TOKEN` secret).
