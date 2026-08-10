package com.agentflow.runtime;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KubernetesManifestTest {

    @Test
    @SuppressWarnings("unchecked")
    void deploymentReferencesOptionalRuntimeSecretAndHealthProbes() throws IOException {
        Map<String, Object> deployment = new Yaml().load(
                Files.readString(Path.of("k8s", "deployment.yaml")));
        Map<String, Object> spec = (Map<String, Object>) deployment.get("spec");
        assertThat(spec.get("replicas")).isEqualTo(1);

        Map<String, Object> template = (Map<String, Object>) spec.get("template");
        Map<String, Object> podSpec = (Map<String, Object>) template.get("spec");
        List<Map<String, Object>> containers = (List<Map<String, Object>>) podSpec.get("containers");
        Map<String, Object> runtime = containers.get(0);
        List<Map<String, Object>> envFrom = (List<Map<String, Object>>) runtime.get("envFrom");

        assertThat(envFrom).anySatisfy(source -> {
            Map<String, Object> secretRef = (Map<String, Object>) source.get("secretRef");
            assertThat(secretRef).isNotNull();
            assertThat(secretRef.get("name")).isEqualTo("agentflow-runtime-secret");
            assertThat(secretRef.get("optional")).isEqualTo(true);
        });
        assertThat(runtime).containsKeys("readinessProbe", "livenessProbe", "securityContext");
    }
}
