# Task 5: Dockerfile + CI Pipeline

## System Overview

This task produces the container packaging and continuous integration pipeline for GridScope. The multi-stage `Dockerfile` uses a Maven build stage to compile the fat JAR and a slim Eclipse Temurin Java 21 runtime stage to produce a minimal production image. The GitHub Actions workflow in `.github/workflows/ci.yml` runs on every push: it executes `mvn verify` (compiles, tests, packages), builds the Docker image, and pushes it to a container registry using a `REGISTRY_TOKEN` secret. Both artifacts are designed for cross-platform compatibility (linux/amd64 and linux/arm64).

## Files to Implement

### Dockerfile

**Responsibilities:**
- Stage 1 (`builder`): Use `maven:3.9-eclipse-temurin-21` base, copy `pom.xml` and `src/`, run `mvn package -DskipTests -q` to produce `target/gridscope.jar`
- Stage 2 (`runtime`): Use `eclipse-temurin:21-jre-jammy` base, copy only the fat JAR from the builder stage
- Set `ENTRYPOINT ["java", "-jar", "/app/gridscope.jar"]`
- Do NOT run as root: create and use a non-root `gridscope` user (UID 1000)
- Expose port 8080

**Public Interface:**
```dockerfile
# Stage 1: Build
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -q    # cache deps layer separately
COPY src/ src/
RUN mvn package -DskipTests -q

# Stage 2: Runtime
FROM eclipse-temurin:21-jre-jammy AS runtime
RUN useradd -u 1000 -r gridscope
WORKDIR /app
COPY --from=builder /build/target/gridscope.jar gridscope.jar
USER gridscope
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/gridscope.jar"]
```

**Dependencies:**
- `pom.xml` and `src/` tree (from task-1, task-2, task-3)
- No runtime external service dependencies (Kubernetes client, OTLP endpoint are injected at runtime)

**Example Usage:**
```bash
docker build -t gridscope:dev .
docker run --rm gridscope:dev --help
docker run --rm -p 8080:8080 gridscope:dev
```

---

### .github/workflows/ci.yml

**Responsibilities:**
- Trigger on push to any branch and on pull requests targeting `main`
- Job 1 (`build-test`): Check out code, set up Java 21, run `mvn verify -q` (compile + unit tests + package)
- Job 2 (`docker`): Depends on `build-test`; build and push the Docker image using `docker/build-push-action`
  - Tag as `<registry>/gridscope:<sha>` and `<registry>/gridscope:latest` on `main` branch only
  - Use `REGISTRY_TOKEN` secret for registry authentication
  - Use `docker/setup-buildx-action` for multi-platform builds (`linux/amd64,linux/arm64`)
- Upload test results as a GitHub Actions artifact (JUnit XML from `target/surefire-reports/`)

**Public Interface:**
```yaml
name: CI

on:
  push:
    branches: ["**"]
  pull_request:
    branches: [main]

jobs:
  build-test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          java-version: "21"
          distribution: temurin
          cache: maven
      - run: mvn verify -q
      - uses: actions/upload-artifact@v4
        with:
          name: test-results
          path: target/surefire-reports/

  docker:
    needs: build-test
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: docker/setup-buildx-action@v3
      - uses: docker/login-action@v3
        with:
          registry: ghcr.io
          username: ${{ github.actor }}
          password: ${{ secrets.REGISTRY_TOKEN }}
      - uses: docker/build-push-action@v6
        with:
          context: .
          platforms: linux/amd64,linux/arm64
          push: ${{ github.ref == 'refs/heads/main' }}
          tags: |
            ghcr.io/${{ github.repository }}/gridscope:${{ github.sha }}
            ghcr.io/${{ github.repository }}/gridscope:latest
```

**Dependencies:**
- Requires `REGISTRY_TOKEN` GitHub Actions secret configured in the repository settings
- Requires the `Dockerfile` to exist in the repo root

---

## Dependency Contracts (Read-Only)

### From task-1: pom.xml

```xml
<!-- Maven shade plugin must produce: target/gridscope.jar -->
<!-- Main class: com.gridscope.Main -->
<!-- Java version: 21 -->
```

### From task-2, task-3: Source structure

```
src/main/java/com/gridscope/
  Main.java
  k8s/KubernetesClient.java
  dispatcher/JobDispatcher.java
  api/JobApiServer.java
  metrics/MetricsExporter.java
  tracing/TracingConfig.java
```

---

## Test Expectations

### Unit Tests

**`DockerfileTest.java`** — `src/test/java/com/gridscope/docker/DockerfileTest.java`

Validate `Dockerfile` structure by parsing its content (no Docker daemon required).

- [ ] `test_dockerfile_has_two_stages`: `Dockerfile` content contains exactly two `FROM` directives
- [ ] `test_dockerfile_builder_uses_maven_java21`: First `FROM` line contains `maven` and `21`
- [ ] `test_dockerfile_runtime_uses_temurin_jre`: Second `FROM` line contains `eclipse-temurin` and `jre`
- [ ] `test_dockerfile_does_not_run_as_root`: `Dockerfile` contains `USER gridscope` (or a non-root user directive)
- [ ] `test_dockerfile_exposes_8080`: `Dockerfile` contains `EXPOSE 8080`
- [ ] `test_dockerfile_entrypoint_runs_jar`: `ENTRYPOINT` contains `gridscope.jar`
- [ ] `test_dockerfile_copies_jar_from_builder`: `COPY --from=builder` directive exists

**`CiWorkflowTest.java`** — `src/test/java/com/gridscope/ci/CiWorkflowTest.java`

Validate GitHub Actions YAML structure by parsing the file (no CI runner required).

- [ ] `test_workflow_file_is_valid_yaml`: `.github/workflows/ci.yml` is parseable YAML (use `org.yaml:snakeyaml`)
- [ ] `test_workflow_triggers_on_push`: Parsed YAML `on.push` key is present
- [ ] `test_workflow_has_build_test_job`: `jobs.build-test` key exists
- [ ] `test_workflow_has_docker_job`: `jobs.docker` key exists
- [ ] `test_docker_job_needs_build_test`: `jobs.docker.needs` contains `build-test`
- [ ] `test_docker_job_uses_buildx_for_multiplatform`: Workflow step uses `docker/setup-buildx-action` and `platforms` contains `linux/amd64`
- [ ] `test_workflow_uploads_test_results`: Workflow contains `actions/upload-artifact` step referencing `surefire-reports`
- [ ] `test_workflow_uses_registry_token_secret`: Workflow references `secrets.REGISTRY_TOKEN`

### Test Data Requirements

- `Dockerfile` at repo root (read as plain text file in tests)
- `.github/workflows/ci.yml` at expected path (read and parsed as YAML)
- Add `org.yaml:snakeyaml:2.2` as a test-scope dependency in `pom.xml` for YAML parsing in `CiWorkflowTest`

### Mocking Requirements

- No external mocks required — all assertions are file-content based
- Do NOT start Docker daemon in tests
- Do NOT trigger real GitHub Actions in tests
- Read files using `java.nio.file.Files.readString(Path.of(...))` relative to project root
