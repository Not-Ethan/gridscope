package com.gridscope.docker;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class DockerfileTest {

    private static String dockerfileContent;
    private static List<String> lines;

    @BeforeAll
    static void loadDockerfile() throws IOException {
        Path dockerfilePath = Path.of("Dockerfile");
        assertTrue(Files.exists(dockerfilePath), "Dockerfile must exist at repo root");
        dockerfileContent = Files.readString(dockerfilePath);
        lines = dockerfileContent.lines().collect(Collectors.toList());
    }

    @Test
    void test_dockerfile_has_two_stages() {
        long fromCount = lines.stream()
                .filter(line -> line.trim().toUpperCase().startsWith("FROM"))
                .count();
        assertEquals(2, fromCount, "Dockerfile must have exactly two FROM directives (multi-stage build)");
    }

    @Test
    void test_dockerfile_builder_uses_maven_java21() {
        List<String> fromLines = lines.stream()
                .filter(line -> line.trim().toUpperCase().startsWith("FROM"))
                .collect(Collectors.toList());
        assertFalse(fromLines.isEmpty(), "No FROM lines found");
        String firstFrom = fromLines.get(0).toLowerCase();
        assertTrue(firstFrom.contains("maven"), "First FROM must use maven base image");
        assertTrue(firstFrom.contains("21"), "First FROM must reference Java 21");
    }

    @Test
    void test_dockerfile_runtime_uses_temurin_jre() {
        List<String> fromLines = lines.stream()
                .filter(line -> line.trim().toUpperCase().startsWith("FROM"))
                .collect(Collectors.toList());
        assertTrue(fromLines.size() >= 2, "Expected at least two FROM lines");
        String secondFrom = fromLines.get(1).toLowerCase();
        assertTrue(secondFrom.contains("eclipse-temurin"), "Second FROM must use eclipse-temurin base image");
        assertTrue(secondFrom.contains("jre"), "Second FROM must use JRE (not JDK) for runtime stage");
    }

    @Test
    void test_dockerfile_does_not_run_as_root() {
        boolean hasUserDirective = lines.stream()
                .anyMatch(line -> line.trim().toUpperCase().startsWith("USER")
                        && !line.trim().toUpperCase().equals("USER ROOT"));
        assertTrue(hasUserDirective, "Dockerfile must set a non-root USER directive");

        boolean hasGridscopeUser = lines.stream()
                .anyMatch(line -> line.trim().toLowerCase().startsWith("user")
                        && line.toLowerCase().contains("gridscope"));
        assertTrue(hasGridscopeUser, "Dockerfile must run as 'gridscope' user");
    }

    @Test
    void test_dockerfile_exposes_8080() {
        boolean exposes8080 = lines.stream()
                .anyMatch(line -> line.trim().toUpperCase().startsWith("EXPOSE")
                        && line.contains("8080"));
        assertTrue(exposes8080, "Dockerfile must EXPOSE port 8080");
    }

    @Test
    void test_dockerfile_entrypoint_runs_jar() {
        boolean hasJarEntrypoint = lines.stream()
                .anyMatch(line -> line.trim().toUpperCase().startsWith("ENTRYPOINT")
                        && line.contains("gridscope.jar"));
        assertTrue(hasJarEntrypoint, "ENTRYPOINT must reference gridscope.jar");
    }

    @Test
    void test_dockerfile_copies_jar_from_builder() {
        boolean hasCopyFromBuilder = lines.stream()
                .anyMatch(line -> line.trim().toUpperCase().startsWith("COPY")
                        && line.toLowerCase().contains("--from=builder"));
        assertTrue(hasCopyFromBuilder, "Dockerfile must have a COPY --from=builder directive to copy the JAR");
    }
}
