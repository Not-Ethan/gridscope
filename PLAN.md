# GridScope — Implementation Plan

## Task 1: Project Setup + Maven Build
**Depends on:** None
**Description:** Initialize the Maven project structure with `pom.xml` (all dependencies pinned), create the top-level directory skeleton (`src/`, `chart/`, `k8s/`, `dashboards/`, `docs/`), and wire up the picocli `Main.java` CLI entrypoint with `submit`, `status`, and `cancel` subcommands. Configure the Maven Shade plugin to produce a fat JAR at `target/gridscope.jar`.
**Deliverables:**
- `pom.xml` (all deps from SPEC.md, shade plugin config)
- `src/main/java/com/gridscope/Main.java`
- Empty directory stubs for all package paths

---

## Task 2: Kubernetes Client + Job Dispatcher
**Depends on:** Task 1
**Description:** Implement `KubernetesClient.java` as a Fabric8 wrapper covering Job creation/deletion, Pod listing, and ResourceQuota reads. Build `JobDispatcher.java` to enforce priority classes (`critical`, `standard`, `batch`), check cluster resource headroom before scheduling, and preempt lower-priority pods when constrained.
**Deliverables:**
- `src/main/java/com/gridscope/k8s/KubernetesClient.java`
- `src/main/java/com/gridscope/dispatcher/JobDispatcher.java`
- Unit tests with Mockito mocking Fabric8 client calls

---

## Task 3: HTTP API + Metrics + Tracing
**Depends on:** Task 2
**Description:** Stand up the Javalin REST server in `JobApiServer.java` exposing `/jobs` CRUD endpoints. Add `MetricsExporter.java` registering `gridscope_job_duration_seconds`, `gridscope_queue_depth`, and `gridscope_pod_cpu_throttle_ratio` via Micrometer's Prometheus registry. Implement `TracingConfig.java` to initialise the OpenTelemetry SDK with an OTLP exporter and propagate W3C TraceContext through the submit → schedule → execute → complete lifecycle.
**Deliverables:**
- `src/main/java/com/gridscope/api/JobApiServer.java`
- `src/main/java/com/gridscope/metrics/MetricsExporter.java`
- `src/main/java/com/gridscope/tracing/TracingConfig.java`
- JUnit 5 tests for API routes and metric registration

---

## Task 4: Helm Chart + Kubernetes Manifests + Grafana Dashboard
**Depends on:** Task 3
**Description:** Author the Helm chart under `chart/` with all required templates (Deployment, Service, ServiceMonitor, ResourceQuota/LimitRange per job class, Grafana dashboard ConfigMap, Prometheus alerting rules). Add `k8s/otel-collector.yaml` and `k8s/jaeger-all-in-one.yaml` for in-cluster tracing backends. Produce `dashboards/gridscope-overview.json` covering job throughput, p50/p95/p99 latency, and node saturation panels.
**Deliverables:**
- `chart/Chart.yaml`, `chart/values.yaml`
- `chart/templates/deployment.yaml`, `service.yaml`, `servicemonitor.yaml`, `resourcequota.yaml`, `grafana-dashboards-cm.yaml`, `prometheus-rules.yaml`
- `k8s/otel-collector.yaml`, `k8s/jaeger-all-in-one.yaml`
- `dashboards/gridscope-overview.json`

---

## Task 5: Dockerfile + CI Pipeline
**Depends on:** Task 1
**Description:** Write a multi-stage `Dockerfile` (Maven build stage → slim Java 21 runtime image). Create `.github/workflows/ci.yml` to run `mvn verify` (build + unit tests), build the Docker image, and push to a registry using the `REGISTRY_TOKEN` secret on every branch push.
**Deliverables:**
- `Dockerfile` (multi-stage, distroless or eclipse-temurin runtime)
- `.github/workflows/ci.yml`
