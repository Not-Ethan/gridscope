# Task 1: Project Setup + Maven Build

## System Overview

This task bootstraps the entire GridScope project: it defines the Maven build configuration, all pinned dependencies, shared domain model types, and the picocli CLI entrypoint. Because all other tasks import the domain models (`JobRequest`, `JobStatus`, `PriorityClass`) defined here, this task must be implemented first. The CLI entrypoint wires together `submit`, `status`, and `cancel` subcommands that delegate to the dispatcher and API client at runtime.

## Files to Implement

### pom.xml

**Responsibilities:**
- Declare all Maven dependencies exactly as specified in SPEC.md (Fabric8, Micrometer, OpenTelemetry, Javalin, picocli, SLF4J/Logback, JUnit 5, Mockito)
- Configure the Maven Shade plugin to produce `target/gridscope.jar` (fat JAR with `Main` as the manifest main class)
- Set Java 21 source/target compatibility

**Public Interface:**
```xml
<!-- Build produces: -->
target/gridscope.jar   <!-- executable fat JAR -->
```

**Dependencies:**
- None (root build artifact)

**Example Usage:**
```bash
mvn package -q
java -jar target/gridscope.jar --help
```

---

### src/main/java/com/gridscope/model/PriorityClass.java

**Responsibilities:**
- Define the `PriorityClass` enum used across the entire system

**Public Interface:**
```java
package com.gridscope.model;

public enum PriorityClass {
    CRITICAL,   // highest; may preempt lower-priority pods
    STANDARD,   // default workload priority
    BATCH;      // lowest; preempted first under resource pressure

    /** Parse from CLI/API string (case-insensitive). Throws IllegalArgumentException on unknown value. */
    public static PriorityClass fromString(String value);
}
```

**Dependencies:**
- None

**Example Usage:**
```java
PriorityClass p = PriorityClass.fromString("critical"); // → CRITICAL
PriorityClass p2 = PriorityClass.fromString("BATCH");   // → BATCH
```

---

### src/main/java/com/gridscope/model/JobRequest.java

**Responsibilities:**
- Immutable value object representing a job submission request
- Validated at construction (non-null name, image, command)

**Public Interface:**
```java
package com.gridscope.model;

public record JobRequest(
    String name,          // unique job name (Kubernetes Job name label)
    String image,         // container image (e.g. "alpine:3.20")
    String command,       // shell command to execute inside the container
    PriorityClass priority // scheduling priority
) {
    /** Compact canonical constructor — validates fields and throws IllegalArgumentException. */
    public JobRequest { /* validation logic */ }
}
```

**Dependencies:**
- `com.gridscope.model.PriorityClass`

**Example Usage:**
```java
JobRequest req = new JobRequest("smoke-test", "alpine", "echo ok", PriorityClass.STANDARD);
```

---

### src/main/java/com/gridscope/model/JobStatus.java

**Responsibilities:**
- Represent the runtime status of a submitted job (returned by dispatcher and API)

**Public Interface:**
```java
package com.gridscope.model;

import java.time.Instant;

public record JobStatus(
    String jobName,       // matches JobRequest.name
    Phase phase,          // current lifecycle phase
    String message,       // human-readable status detail or error reason
    Instant submittedAt,  // when the job was submitted
    Instant completedAt   // null if not yet complete
) {
    public enum Phase {
        PENDING, SCHEDULED, RUNNING, SUCCEEDED, FAILED, CANCELLED
    }
}
```

**Dependencies:**
- None

**Example Usage:**
```java
JobStatus s = new JobStatus("smoke-test", JobStatus.Phase.RUNNING, "Pod started", Instant.now(), null);
```

---

### src/main/java/com/gridscope/Main.java

**Responsibilities:**
- picocli `@Command` root command with `submit`, `status`, and `cancel` subcommands
- Parse CLI arguments and delegate to the appropriate service
- Print structured output to stdout (plain text for status, JSON-formatted for errors)

**Public Interface:**
```java
package com.gridscope;

import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
    name = "gridscope",
    subcommands = {
        Main.SubmitCommand.class,
        Main.StatusCommand.class,
        Main.CancelCommand.class
    },
    mixinStandardHelpOptions = true,
    version = "1.0.0"
)
public class Main implements Runnable {
    public static void main(String[] args);

    @Command(name = "submit", description = "Submit a job to the cluster")
    static class SubmitCommand implements Runnable {
        @CommandLine.Option(names = {"--name"}, required = true) String name;
        @CommandLine.Option(names = {"--priority"}, defaultValue = "standard") String priority;
        @CommandLine.Option(names = {"--image"}, required = true) String image;
        @CommandLine.Option(names = {"--cmd"}, required = true) String command;
        public void run();
    }

    @Command(name = "status", description = "Get status of a submitted job")
    static class StatusCommand implements Runnable {
        @CommandLine.Option(names = {"--name"}, required = true) String name;
        public void run();
    }

    @Command(name = "cancel", description = "Cancel a running job")
    static class CancelCommand implements Runnable {
        @CommandLine.Option(names = {"--name"}, required = true) String name;
        public void run();
    }
}
```

**Dependencies:**
- `com.gridscope.model.JobRequest`
- `com.gridscope.model.PriorityClass`
- `com.gridscope.model.JobStatus`

**Example Usage:**
```bash
java -jar target/gridscope.jar submit --name smoke-test --priority standard --image alpine --cmd "echo ok"
java -jar target/gridscope.jar status --name smoke-test
java -jar target/gridscope.jar cancel --name smoke-test
```

---

## Dependency Contracts (Read-Only)

None — this task defines the shared contracts consumed by all other tasks.

---

## Test Expectations

### Unit Tests

**`MainTest.java`** — `src/test/java/com/gridscope/MainTest.java`

- [ ] `test_submit_command_requires_name`: Invoking `submit` without `--name` exits with non-zero code and prints usage hint
- [ ] `test_submit_command_requires_image`: Invoking `submit` without `--image` exits with non-zero code
- [ ] `test_submit_command_requires_cmd`: Invoking `submit` without `--cmd` exits with non-zero code
- [ ] `test_submit_command_default_priority_is_standard`: Invoking `submit` with all required flags but no `--priority` uses `STANDARD` priority
- [ ] `test_help_flag_exits_zero`: `gridscope --help` exits with code 0

**`PriorityClassTest.java`** — `src/test/java/com/gridscope/model/PriorityClassTest.java`

- [ ] `test_fromString_critical_case_insensitive`: `PriorityClass.fromString("critical")` → `CRITICAL`; `fromString("CRITICAL")` → `CRITICAL`
- [ ] `test_fromString_standard`: `PriorityClass.fromString("standard")` → `STANDARD`
- [ ] `test_fromString_batch`: `PriorityClass.fromString("batch")` → `BATCH`
- [ ] `test_fromString_unknown_throws`: `PriorityClass.fromString("unknown")` throws `IllegalArgumentException`
- [ ] `test_fromString_null_throws`: `PriorityClass.fromString(null)` throws `IllegalArgumentException`

**`JobRequestTest.java`** — `src/test/java/com/gridscope/model/JobRequestTest.java`

- [ ] `test_valid_construction`: `new JobRequest("job-1", "alpine", "echo ok", STANDARD)` constructs without exception
- [ ] `test_null_name_throws`: `new JobRequest(null, "alpine", "echo ok", STANDARD)` throws `IllegalArgumentException`
- [ ] `test_blank_image_throws`: `new JobRequest("job-1", "", "echo ok", STANDARD)` throws `IllegalArgumentException`
- [ ] `test_null_command_throws`: `new JobRequest("job-1", "alpine", null, STANDARD)` throws `IllegalArgumentException`
- [ ] `test_null_priority_throws`: `new JobRequest("job-1", "alpine", "echo ok", null)` throws `IllegalArgumentException`

### Test Data Requirements

- Sample `JobRequest`: `new JobRequest("smoke-test", "alpine:3.20", "echo ok", PriorityClass.STANDARD)`
- picocli `CommandLine` can be instantiated in tests as: `new CommandLine(new Main())`; use `execute(args)` and assert exit code

### Mocking Requirements

- No external mocks required for this task — all logic is pure validation and picocli wiring
- Use picocli's `CommandLine` test harness to capture stdout/stderr in `PrintStream` wrappers
