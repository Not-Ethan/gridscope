# Task 4: Helm Chart + Kubernetes Manifests + Grafana Dashboard

## System Overview

This task packages all Kubernetes deployment artifacts for GridScope as a production-ready Helm chart and companion raw manifests. The chart under `chart/` captures the Deployment, Service, ServiceMonitor (Prometheus scrape config), ResourceQuota/LimitRange per priority class, Grafana dashboard ConfigMap, and alerting rules. Separate raw YAML files in `k8s/` deploy the OpenTelemetry Collector and Jaeger in-cluster tracing backend. The Grafana dashboard JSON in `dashboards/` is version-controlled and applied via ConfigMap at deploy time — no manual dashboard creation required.

## Files to Implement

### chart/Chart.yaml

**Responsibilities:**
- Declare the Helm chart metadata (name, version, description, appVersion)

**Public Interface:**
```yaml
apiVersion: v2
name: gridscope
description: Priority-aware HPC job orchestrator with Prometheus metrics and distributed tracing
type: application
version: 0.1.0
appVersion: "1.0.0"
```

**Dependencies:**
- None

---

### chart/values.yaml

**Responsibilities:**
- Define all configurable parameters with sensible defaults
- Cover: image repository/tag, replica count, service port, namespace, Prometheus scraping enabled flag, OTLP endpoint, resource limits per job class

**Public Interface:**
```yaml
image:
  repository: gridscope
  tag: "1.0.0"
  pullPolicy: IfNotPresent

replicaCount: 1

service:
  port: 8080

namespace: gridscope

prometheus:
  enabled: true

tracing:
  otlpEndpoint: "http://otel-collector:4317"

# Resource quotas per priority class (applied to namespace)
resourceQuotas:
  critical:
    cpu: "8"
    memory: "16Gi"
  standard:
    cpu: "16"
    memory: "32Gi"
  batch:
    cpu: "32"
    memory: "64Gi"
```

---

### chart/templates/deployment.yaml

**Responsibilities:**
- Deploy the GridScope Java application as a Kubernetes Deployment
- Set `OTEL_EXPORTER_OTLP_ENDPOINT` env var from `values.tracing.otlpEndpoint`
- Configure liveness probe on `GET /metrics` (port 8080)
- Set resource requests/limits appropriate for a JVM process

**Public Interface:**
```yaml
# Key spec fields:
# spec.template.spec.containers[0].image: {{ .Values.image.repository }}:{{ .Values.image.tag }}
# spec.template.spec.containers[0].ports[0].containerPort: 8080
# spec.template.spec.containers[0].env[0]: OTEL_EXPORTER_OTLP_ENDPOINT
# spec.template.spec.containers[0].livenessProbe.httpGet.path: /metrics
# spec.template.spec.containers[0].resources.requests.memory: "512Mi"
# spec.template.spec.containers[0].resources.limits.memory: "1Gi"
```

---

### chart/templates/service.yaml

**Responsibilities:**
- Expose the GridScope HTTP API and metrics port as a Kubernetes Service (ClusterIP)
- Port 8080 → targetPort 8080, named `http-metrics`

---

### chart/templates/servicemonitor.yaml

**Responsibilities:**
- Define a Prometheus Operator `ServiceMonitor` CRD that targets the GridScope service
- Only rendered when `prometheus.enabled=true`
- Scrape path: `/metrics`, interval: `15s`

**Public Interface:**
```yaml
{{- if .Values.prometheus.enabled }}
apiVersion: monitoring.coreos.com/v1
kind: ServiceMonitor
metadata:
  name: gridscope
spec:
  selector:
    matchLabels:
      app: gridscope
  endpoints:
    - port: http-metrics
      path: /metrics
      interval: 15s
{{- end }}
```

---

### chart/templates/resourcequota.yaml

**Responsibilities:**
- Generate one `ResourceQuota` and one `LimitRange` per priority class (`critical`, `standard`, `batch`)
- Use Helm `range` over `values.resourceQuotas` to avoid repetition
- Label quotas with `gridscope-class: <priorityClass>` for dispatcher lookup

**Public Interface:**
```yaml
{{- range $class, $limits := .Values.resourceQuotas }}
---
apiVersion: v1
kind: ResourceQuota
metadata:
  name: gridscope-{{ $class }}
  labels:
    gridscope-class: {{ $class }}
spec:
  hard:
    cpu: {{ $limits.cpu }}
    memory: {{ $limits.memory }}
{{- end }}
```

---

### chart/templates/grafana-dashboards-cm.yaml

**Responsibilities:**
- Package `dashboards/gridscope-overview.json` as a Kubernetes ConfigMap
- Annotate with `grafana_folder: GridScope` for automatic sidecar loading

---

### chart/templates/prometheus-rules.yaml

**Responsibilities:**
- Define a `PrometheusRule` CRD with alerting rules:
  - `GridScopeHighQueueDepth`: fires when `gridscope_queue_depth > 50` for 5 minutes
  - `GridScopeJobFailureRate`: fires when job failure rate > 10% over 15 minutes

---

### k8s/otel-collector.yaml

**Responsibilities:**
- Deploy the OpenTelemetry Collector as a Kubernetes Deployment in the `gridscope` namespace
- Configure OTLP gRPC receiver on port 4317
- Configure Jaeger exporter pointing to the Jaeger service
- Expose port 4317 via a ClusterIP Service named `otel-collector`

---

### k8s/jaeger-all-in-one.yaml

**Responsibilities:**
- Deploy `jaegertracing/all-in-one:1.58` as a single-binary Jaeger instance
- Expose collector port 14250 (gRPC) and UI port 16686
- Use in-memory storage (suitable for development/demo)

---

### dashboards/gridscope-overview.json

**Responsibilities:**
- Define a Grafana dashboard JSON model with these panels:
  - **Job Throughput**: rate of job completions per minute (counter panel)
  - **Queue Depth**: current `gridscope_queue_depth` (gauge panel)
  - **Job Latency Percentiles**: p50/p95/p99 of `gridscope_job_duration_seconds` (time series)
  - **CPU Throttle Ratio**: `gridscope_pod_cpu_throttle_ratio` per job (time series)
  - **Node Saturation**: `node_cpu_seconds_total` saturation (time series)
- Set `__inputs` to declare the Prometheus datasource variable
- Set `__requires` to Grafana 9.x minimum

---

## Dependency Contracts (Read-Only)

### From task-3: MetricsExporter.java (metric names used in dashboard/alerts)

```
Metric names:
  gridscope_queue_depth          (gauge)
  gridscope_job_duration_seconds (timer/histogram)
  gridscope_pod_cpu_throttle_ratio (gauge)
```

### From task-2: KubernetesClient.java (ResourceQuota label convention)

```
ResourceQuota naming: gridscope-<priorityClass>
ResourceQuota label:  gridscope-class=<priorityClass>
Namespace:            gridscope
```

---

## Test Expectations

### Unit Tests

**`HelmChartTest.java`** — `src/test/java/com/gridscope/helm/HelmChartTest.java`

These tests validate chart structure and YAML correctness using shell-based `helm template` commands invoked via `ProcessBuilder`. They are integration-style but require only `helm` CLI, not a running cluster.

- [ ] `test_helm_template_renders_without_error`: `helm template gridscope ./chart` exits with code 0 and produces non-empty stdout
- [ ] `test_servicemonitor_rendered_when_prometheus_enabled`: `helm template` with default values contains `kind: ServiceMonitor`
- [ ] `test_servicemonitor_omitted_when_prometheus_disabled`: `helm template --set prometheus.enabled=false` does NOT contain `kind: ServiceMonitor`
- [ ] `test_resourcequota_generated_for_all_three_classes`: Template output contains three `kind: ResourceQuota` objects named `gridscope-critical`, `gridscope-standard`, `gridscope-batch`
- [ ] `test_deployment_uses_image_from_values`: `helm template --set image.tag=test-123` → Deployment image contains `test-123`
- [ ] `test_deployment_has_liveness_probe`: Template output contains `livenessProbe` with path `/metrics`
- [ ] `test_grafana_configmap_rendered`: Template output contains `kind: ConfigMap` with `grafana_folder` annotation
- [ ] `test_prometheus_rules_rendered`: Template output contains `kind: PrometheusRule` with `GridScopeHighQueueDepth` alert

### Test Data Requirements

- Working Helm 3 CLI available in the CI environment (`helm version` must succeed)
- `chart/` directory fully populated before running tests
- `dashboards/gridscope-overview.json` must exist (ConfigMap template reads it)

### Mocking Requirements

- No Java mocks needed — tests execute `helm template` as a subprocess via `ProcessBuilder`
- Assert on stdout string contains/not-contains patterns
- Capture stderr and fail test with informative message if `helm template` exits non-zero
