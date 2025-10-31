package com.gridscope.helm;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class HelmChartTest {

    private static final String CHART_RELEASE = "gridscope";
    private static final String CHART_DIR = "./chart";

    @BeforeAll
    static void checkHelmAvailable() {
        try {
            Process p = new ProcessBuilder("helm", "version", "--short").start();
            int exit = p.waitFor();
            assumeTrue(exit == 0, "helm is not available on this system — skipping Helm chart tests");
        } catch (Exception e) {
            assumeTrue(false, "helm is not available on this system — skipping Helm chart tests");
        }
    }

    /**
     * Runs `helm template <release> <chart> [extraArgs...]` from the project root.
     * Returns stdout. Fails the test with stderr if exit code != 0.
     */
    private String runHelmTemplate(String... extraArgs) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add("helm");
        cmd.add("template");
        cmd.add(CHART_RELEASE);
        cmd.add(CHART_DIR);
        for (String arg : extraArgs) {
            cmd.add(arg);
        }

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(Paths.get(".").toFile());

        Process proc = pb.start();

        String stdout = new BufferedReader(new InputStreamReader(proc.getInputStream()))
                .lines().collect(Collectors.joining("\n"));
        String stderr = new BufferedReader(new InputStreamReader(proc.getErrorStream()))
                .lines().collect(Collectors.joining("\n"));

        int exitCode = proc.waitFor();
        if (exitCode != 0) {
            fail("helm template exited with code " + exitCode + "\nstderr: " + stderr + "\nstdout: " + stdout);
        }

        return stdout;
    }

    @Test
    void testHelmTemplateRendersWithoutError() throws Exception {
        String output = runHelmTemplate();
        assertNotNull(output, "helm template output should not be null");
        assertFalse(output.isBlank(), "helm template should produce non-empty stdout");
    }

    @Test
    void testServiceMonitorRenderedWhenPrometheusEnabled() throws Exception {
        // Default values have prometheus.enabled=true
        String output = runHelmTemplate();
        assertTrue(output.contains("kind: ServiceMonitor"),
                "ServiceMonitor should be rendered when prometheus.enabled=true");
    }

    @Test
    void testServiceMonitorOmittedWhenPrometheusDisabled() throws Exception {
        String output = runHelmTemplate("--set", "prometheus.enabled=false");
        assertFalse(output.contains("kind: ServiceMonitor"),
                "ServiceMonitor should NOT be rendered when prometheus.enabled=false");
    }

    @Test
    void testResourceQuotaGeneratedForAllThreeClasses() throws Exception {
        String output = runHelmTemplate();
        assertTrue(output.contains("kind: ResourceQuota"),
                "Template should contain ResourceQuota resources");
        assertTrue(output.contains("gridscope-critical"),
                "ResourceQuota for 'critical' class should be present");
        assertTrue(output.contains("gridscope-standard"),
                "ResourceQuota for 'standard' class should be present");
        assertTrue(output.contains("gridscope-batch"),
                "ResourceQuota for 'batch' class should be present");

        // Count occurrences of "kind: ResourceQuota"
        long count = output.lines()
                .filter(line -> line.trim().equals("kind: ResourceQuota"))
                .count();
        assertEquals(3, count, "Should generate exactly 3 ResourceQuota objects (one per priority class)");
    }

    @Test
    void testDeploymentUsesImageFromValues() throws Exception {
        String output = runHelmTemplate("--set", "image.tag=test-123");
        assertTrue(output.contains("test-123"),
                "Deployment image should contain the custom tag 'test-123'");
    }

    @Test
    void testDeploymentHasLivenessProbe() throws Exception {
        String output = runHelmTemplate();
        assertTrue(output.contains("livenessProbe"),
                "Deployment should define a livenessProbe");
        assertTrue(output.contains("/metrics"),
                "livenessProbe should target the /metrics path");
    }

    @Test
    void testGrafanaConfigmapRendered() throws Exception {
        String output = runHelmTemplate();
        assertTrue(output.contains("kind: ConfigMap"),
                "Template should contain a ConfigMap for Grafana dashboard");
        assertTrue(output.contains("grafana_folder"),
                "Grafana dashboard ConfigMap should have grafana_folder annotation");
    }

    @Test
    void testPrometheusRulesRendered() throws Exception {
        String output = runHelmTemplate();
        assertTrue(output.contains("kind: PrometheusRule"),
                "Template should contain a PrometheusRule resource");
        assertTrue(output.contains("GridScopeHighQueueDepth"),
                "PrometheusRule should define the GridScopeHighQueueDepth alert");
    }
}
