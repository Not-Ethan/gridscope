# GridScope

A Kubernetes-native distributed job orchestrator designed for HPC image processing workloads. GridScope implements priority-based scheduling with resource quota enforcement, comprehensive observability through Prometheus metrics and OpenTelemetry tracing, and dashboard-as-code provisioning in Grafana.

## The Problem

High-performance computing (HPC) clusters running containerized workloads often struggle with fair resource allocation and visibility into job lifecycle. Generic job schedulers lack:

- **Priority-aware preemption**: No intelligent way to give critical inspection jobs precedence over batch tasks without manual intervention
- **Fine-grained observability**: Missing metrics on queue depth, job latency percentiles, and node saturation that operators need for debugging and capacity planning
- **Resource guarantees**: Difficulty enforcing per-job-class quotas to prevent single workloads from starving the entire cluster

GridScope solves these problems by layering priority-aware scheduling, quota enforcement, and comprehensive observability on top of Kubernetes, turning distributed job orchestration into a first-class operational concern.

## Tech Stack

| Component | Choice | Justification |
|-----------|--------|---|
| **Language** | Java 21 | Strong ecosystem (Fabric8 Kubernetes client, Micrometer metrics), type safety, and concurrency primitives |
| **Container Orchestration** | Kubernetes | Industry standard for production deployments; native Job and Pod abstractions perfect for task-based workloads |
| **Kubernetes Client** | Fabric8 6.x | Most feature-complete Java client; excellent CRD support and reactive programming capabilities |
| **Metrics** | Micrometer + Prometheus | Industry-standard observability stack; Micrometer abstracts registry implementations |
| **Tracing** | OpenTelemetry Java SDK + OTLP | Vendor-neutral distributed tracing; W3C TraceContext propagation across job lifecycle |
| **HTTP API** | Javalin 6.x | Lightweight, zero-magic REST framework; clear request routing without Spring's annotation overhead |
| **CLI** | picocli 4.x | Fluent subcommand support and automatic help generation; native image-friendly |
| **Package Management** | Helm 3 | Declarative, composable Kubernetes deployments; ConfigMaps for dashboard/rule provisioning |
| **Observability Backends** | Prometheus, Grafana, Jaeger | Proven production observability trio; Jaeger for distributed trace visualization |

## Key Features

### 1. Priority-Aware Job Dispatcher
Jobs are submitted with priority classes (`critical`, `standard`, `batch`). The dispatcher evaluates cluster resource pressure via the Kubernetes API before scheduling, automatically preempting lower-priority pods when resources are constrained.

```bash
# Submit a critical image inspection job
gridscope submit --name inspect-wafer-001 --priority critical \
  --image wafer-inspector:v1.2 --cmd "/app/inspect /mnt/images/wafer_001.tif"
```

### 2. Prometheus Metrics Exporter
Custom Micrometer-based exporter publishes per-job metrics:
- `gridscope_job_duration_seconds` — Wall-clock time from submit to completion
- `gridscope_queue_depth` — Number of PENDING jobs in the scheduler queue
- `gridscope_pod_cpu_throttle_ratio` — CPU throttling ratio across job pods

ServiceMonitor CRD automatically wires metrics into the cluster Prometheus instance.

### 3. Grafana Dashboard Provisioning
Dashboards are stored as JSON models in version control and applied via Kubernetes ConfigMaps at deploy time. Pre-built dashboards cover:
- Job throughput (jobs/min by priority class)
- Latency percentiles (p50, p95, p99) broken down by job class
- Node saturation and pod resource utilization

No manual dashboard creation required.

### 4. Distributed Tracing with OpenTelemetry
W3C TraceContext headers propagate through the entire job lifecycle:
```
submit → schedule → execute → complete
```
Spans are exported to an in-cluster Jaeger collector for end-to-end latency breakdown across distributed components.

### 5. Resource Quota Enforcement
Kubernetes ResourceQuota and LimitRange objects are generated per job class at deploy time. The dispatcher validates quota headroom before submission and surfaces a clear rejection reason when limits are exceeded.

## Setup Instructions

### Prerequisites
- **Java 21+** (or Docker for containerized builds)
- **Maven 3.9+**
- **Docker** (for building container images)
- **Kubernetes cluster** (minikube or kind works for development; requires `kubectl` and `helm 3` installed)

### Local Build

```bash
# Clone the repository
git clone https://github.com/your-org/gridscope.git
cd gridscope

# Build the Java project
mvn clean package -q

# Run the CLI to verify
java -jar target/gridscope.jar --help
```

### Docker Build

```bash
# Build container image
docker build -t gridscope:latest .

# Test the image
docker run --rm gridscope:latest --help
docker run --rm gridscope:latest submit --help
```

### Kubernetes Deployment

#### Step 1: Deploy tracing infrastructure
```bash
# Apply OpenTelemetry collector and Jaeger
kubectl apply -f k8s/otel-collector.yaml
kubectl apply -f k8s/jaeger-all-in-one.yaml

# Verify deployments
kubectl get pods -l app=jaeger
kubectl get pods -l app=otel-collector
```

#### Step 2: Deploy GridScope via Helm
```bash
# Create namespace
kubectl create namespace gridscope
kubectl config set-context --current --namespace=gridscope

# Install Helm chart
helm install gridscope ./chart \
  --set image.tag=latest \
  --set prometheus.enabled=true \
  --set jaeger.endpoint=http://jaeger-all-in-one:4317

# Verify deployment
kubectl get pods -l app=gridscope
kubectl get svc gridscope
```

#### Step 3: Port-forward for testing
```bash
# API server (localhost:8080)
kubectl port-forward svc/gridscope 8080:8080 &

# Jaeger UI (localhost:16686)
kubectl port-forward svc/jaeger-all-in-one 16686:16686 &

# Grafana (localhost:3000, if deployed)
kubectl port-forward svc/grafana 3000:3000 &
```

### Environment Variables

| Variable | Default | Purpose |
|----------|---------|---------|
| `OTEL_EXPORTER_OTLP_ENDPOINT` | `http://localhost:4317` | OpenTelemetry collector gRPC endpoint |
| `KUBE_CONFIG` | `~/.kube/config` | Path to kubectl config file |
| `METRICS_PORT` | `8080` | TCP port for `/metrics` endpoint |
| `API_PORT` | `8080` | TCP port for REST API (`/jobs`) |

## Usage Examples

### Submit a Job via CLI

```bash
# Standard batch job
java -jar target/gridscope.jar submit \
  --name batch-process-001 \
  --priority batch \
  --image ubuntu:22.04 \
  --cmd "apt-get update && apt-get install -y imagemagick"

# Critical inspection job (higher priority)
java -jar target/gridscope.jar submit \
  --name urgent-inspection \
  --priority critical \
  --image wafer-inspector:v1.2 \
  --cmd "/app/inspect /input/wafer_001.tif"

# Get job status
java -jar target/gridscope.jar status --name batch-process-001

# Cancel a running job
java -jar target/gridscope.jar cancel --name batch-process-001
```

### Submit a Job via REST API

```bash
# Submit a job
curl -X POST http://localhost:8080/jobs \
  -H "Content-Type: application/json" \
  -d '{
    "name": "api-test-001",
    "image": "busybox:latest",
    "command": "echo hello world",
    "priority": "standard"
  }'

# Get job status
curl http://localhost:8080/jobs/api-test-001

# Cancel job
curl -X DELETE http://localhost:8080/jobs/api-test-001

# Scrape Prometheus metrics
curl http://localhost:8080/metrics
```

### View Traces in Jaeger

1. Open http://localhost:16686 in your browser
2. Select "gridscope" from the Service dropdown
3. Click "Find Traces"
4. Click on any trace to see the full span breakdown (submit → schedule → execute → complete)

## Project Structure

```
gridscope/
├── src/
│   ├── main/java/com/gridscope/
│   │   ├── Main.java                       # CLI entrypoint with picocli subcommands
│   │   ├── api/
│   │   │   └── JobApiServer.java          # Javalin REST server (/jobs CRUD, /metrics)
│   │   ├── dispatcher/
│   │   │   └── JobDispatcher.java         # Priority scheduling, quota enforcement, preemption logic
│   │   ├── k8s/
│   │   │   └── KubernetesClient.java      # Fabric8 wrapper for Jobs, Pods, Quotas
│   │   ├── metrics/
│   │   │   └── MetricsExporter.java       # Micrometer Prometheus registry + custom metrics
│   │   ├── model/
│   │   │   ├── JobRequest.java            # Job submission request model
│   │   │   ├── JobStatus.java             # Job phase tracking (PENDING, RUNNING, COMPLETE, FAILED)
│   │   │   └── PriorityClass.java         # Enum: CRITICAL, STANDARD, BATCH
│   │   └── tracing/
│   │       └── TracingConfig.java         # OpenTelemetry SDK initialization
│   └── test/java/com/gridscope/
│       ├── MainTest.java
│       ├── api/JobApiServerTest.java
│       ├── dispatcher/JobDispatcherTest.java
│       ├── docker/DockerfileTest.java
│       └── helm/HelmChartTest.java
├── chart/
│   ├── Chart.yaml
│   ├── values.yaml
│   └── templates/
│       ├── deployment.yaml
│       ├── service.yaml
│       ├── servicemonitor.yaml            # Prometheus scrape config as CRD
│       ├── resourcequota.yaml             # Per-priority-class resource limits
│       ├── grafana-dashboards-cm.yaml     # Dashboard JSON as ConfigMap
│       └── prometheus-rules.yaml          # Alert rules
├── k8s/
│   ├── otel-collector.yaml                # OpenTelemetry collector deployment
│   └── jaeger-all-in-one.yaml             # Jaeger all-in-one (traces backend)
├── dashboards/
│   └── gridscope-overview.json            # Grafana dashboard JSON model
├── Dockerfile
├── pom.xml
└── README.md
```

## Troubleshooting

### Common Setup Issues

#### Dependency Version Conflicts

**Problem**: `mvn package` fails with "incompatible versions" or version resolution errors.

**Solution**:
```bash
# Clear Maven cache
rm -rf ~/.m2/repository

# Re-run build with verbose dependency output
mvn clean package -X 2>&1 | grep -i conflict

# If conflicts persist, check pom.xml versions:
# - Java 21 requires Java 21 compilation target
# - Fabric8 6.x requires compatible Kubernetes client transitive deps
# - OpenTelemetry 1.38.0 requires compatible exporter versions
```

**Example fix**: Update `pom.xml` if Micrometer version conflicts with Prometheus:
```xml
<micrometer.version>1.13.0</micrometer.version>
<!-- Ensure registry is aligned -->
<dependency>
  <groupId>io.micrometer</groupId>
  <artifactId>micrometer-registry-prometheus</artifactId>
  <version>${micrometer.version}</version>
</dependency>
```

#### Environment Variable Misconfigurations

**Problem**: Docker container runs but tracing fails with "connection refused" to OTLP endpoint.

**Root cause**: `OTEL_EXPORTER_OTLP_ENDPOINT` points to localhost inside container, not the host.

**Solution**:
```bash
# For local Docker Compose / kind clusters with host networking:
export OTEL_EXPORTER_OTLP_ENDPOINT=http://host.docker.internal:4317

# For Kubernetes: use Kubernetes DNS service name
export OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-collector.gridscope.svc.cluster.local:4317

# Verify endpoint is reachable
curl -v http://otel-collector.gridscope.svc.cluster.local:4317/
```

#### Platform-Specific Issues

**macOS (ARM64)**:
```bash
# Docker image build fails with "unsupported platform" error
# Solution: Build multi-arch image
docker buildx build --platform linux/amd64,linux/arm64 -t gridscope:latest .

# Or specify single platform
docker build --platform linux/arm64 -t gridscope:latest .
```

**Linux**: No issues; default.

**Windows (WSL2)**:
```bash
# Docker daemon access fails
# Solution: Ensure Docker Desktop is running and WSL2 is configured

# Build on WSL2
wsl -d Ubuntu mvn clean package

# Or use Docker Desktop's built-in WSL2 backend
docker build -t gridscope:latest .
```

#### Database/Service Connection Problems

**Problem**: Kubernetes Job pods start but fail with "connection refused" to metrics server or API.

**Root causes & solutions**:

1. **Metrics endpoint not available**:
   ```bash
   # Verify metrics server is deployed and ready
   kubectl get deployment metrics-server -n kube-system
   
   # If missing, install:
   kubectl apply -f https://github.com/kubernetes-sigs/metrics-server/releases/latest/download/components.yaml
   ```

2. **API server pod not ready**:
   ```bash
   # Check pod logs
   kubectl logs -f deployment/gridscope
   
   # If stuck in CrashLoopBackOff, check resource requests
   kubectl describe pod -l app=gridscope
   ```

3. **Jaeger collector unreachable from job pods**:
   ```bash
   # Verify Jaeger pod is running
   kubectl get pods -l app=jaeger
   
   # Test connectivity from a pod
   kubectl run -it --rm debug --image=busybox --restart=Never -- \
     sh -c "nc -zv jaeger-all-in-one.gridscope.svc.cluster.local 4317"
   ```

#### Port Conflicts and Custom Defaults

**Problem**: Port 8080 already in use; multiple GridScope instances conflict.

**Solution**: Override port via environment or Helm values:

```bash
# CLI (pass via entrypoint wrapper if containerized)
export API_PORT=8081
java -jar target/gridscope.jar

# Helm chart
helm install gridscope ./chart --set api.port=8081 --set metrics.port=8081

# Docker Compose (if used)
docker run -p 8081:8080 gridscope:latest
```

**Port mapping reference**:
- `8080` — REST API `/jobs`, `/metrics` endpoints
- `4317` — OpenTelemetry OTLP collector (gRPC)
- `16686` — Jaeger UI (web)
- `9090` — Prometheus (if deployed)
- `3000` — Grafana (if deployed)

#### Common Error Messages and Solutions

| Error | Cause | Solution |
|-------|-------|----------|
| `ConnectionRefused: localhost:4317` | Jaeger collector not running or port not exposed | `kubectl port-forward svc/jaeger-all-in-one 4317:4317` |
| `Pod CreateContainerConfigError` | Image pull failure or invalid command | Check image exists in registry; test `docker run` locally |
| `ResourceQuota exceeded` | Job submission violates quota | Lower job resource requests; increase quota via `helm upgrade` |
| `Preemption failed` | No lower-priority jobs to preempt | Submit lower-priority jobs first, or increase cluster resources |
| `Failed to get ResourceQuota` | Kubernetes API error | Check RBAC permissions; verify ServiceAccount has `get quota` permission |
| `OTLP export timeout` | Jaeger endpoint unreachable | Check network connectivity; verify Jaeger pod is running |

### Debugging

**Enable verbose logging**:
```bash
# Build with debug logging
mvn clean package -DargLine="-Dlogback.configurationFile=src/main/resources/logback-debug.xml"

# Run with debug output
java -Dlogback.configurationFile=logback-debug.xml -jar target/gridscope.jar submit ...
```

**Inspect Kubernetes events**:
```bash
# See why pods aren't starting
kubectl describe pod -l app=gridscope
kubectl logs -f deployment/gridscope --all-containers=true

# Monitor resource usage
kubectl top pods -l app=gridscope
kubectl top nodes
```

**Trace metrics flow**:
```bash
# Port-forward metrics endpoint
kubectl port-forward svc/gridscope 8080:8080

# Scrape metrics
curl http://localhost:8080/metrics | grep gridscope_
```

## Contributing

Contributions welcome! Please:
1. Fork the repository
2. Create a feature branch (`git checkout -b feature/my-feature`)
3. Commit changes with clear messages
4. Run tests (`mvn test`) before pushing
5. Submit a pull request

## License

MIT — see LICENSE file for details.
