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
    void deploymentRequiresSecretUsesPersistentStorageAndHasOperationalProbes() throws IOException {
        Map<String, Object> deployment = new Yaml().load(
                Files.readString(Path.of("k8s", "deployment.yaml")));
        Map<String, Object> spec = (Map<String, Object>) deployment.get("spec");
        assertThat(spec.get("replicas")).isEqualTo(1);
        assertThat((Map<String, Object>) spec.get("strategy"))
                .containsEntry("type", "Recreate");

        Map<String, Object> template = (Map<String, Object>) spec.get("template");
        Map<String, Object> podSpec = (Map<String, Object>) template.get("spec");
        List<Map<String, Object>> containers = (List<Map<String, Object>>) podSpec.get("containers");
        Map<String, Object> runtime = containers.get(0);
        List<Map<String, Object>> envFrom = (List<Map<String, Object>>) runtime.get("envFrom");

        assertThat(envFrom).anySatisfy(source -> {
            Map<String, Object> secretRef = (Map<String, Object>) source.get("secretRef");
            assertThat(secretRef).isNotNull();
            assertThat(secretRef.get("name")).isEqualTo("agentflow-runtime-secret");
            assertThat(secretRef).doesNotContainKey("optional");
        });
        assertThat(runtime).containsKeys("startupProbe", "readinessProbe", "livenessProbe", "securityContext");
        assertThat((Map<String, Object>) runtime.get("securityContext"))
                .containsEntry("readOnlyRootFilesystem", true)
                .containsEntry("allowPrivilegeEscalation", false);

        List<Map<String, Object>> mounts = (List<Map<String, Object>>) runtime.get("volumeMounts");
        assertThat(mounts).anySatisfy(mount -> {
            assertThat(mount.get("name")).isEqualTo("data");
            assertThat(mount.get("mountPath")).isEqualTo("/data");
        });
        List<Map<String, Object>> volumes = (List<Map<String, Object>>) podSpec.get("volumes");
        assertThat(volumes).anySatisfy(volume -> {
            assertThat(volume.get("name")).isEqualTo("data");
            Map<String, Object> claim = (Map<String, Object>) volume.get("persistentVolumeClaim");
            assertThat(claim.get("claimName")).isEqualTo("agentflow-runtime-data");
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void persistentVolumeClaimRequestsReadWriteOnceStorage() throws IOException {
        Map<String, Object> claim = new Yaml().load(
                Files.readString(Path.of("k8s", "pvc.yaml")));
        Map<String, Object> spec = (Map<String, Object>) claim.get("spec");
        assertThat((List<String>) spec.get("accessModes")).containsExactly("ReadWriteOnce");
        Map<String, Object> resources = (Map<String, Object>) spec.get("resources");
        Map<String, Object> requests = (Map<String, Object>) resources.get("requests");
        assertThat(requests.get("storage")).isEqualTo("1Gi");

        Map<String, Object> kustomization = new Yaml().load(
                Files.readString(Path.of("k8s", "kustomization.yaml")));
        assertThat((List<String>) kustomization.get("resources"))
                .containsExactly("configmap.yaml", "pvc.yaml", "service.yaml", "deployment.yaml");

        Map<String, Object> secret = new Yaml().load(
                Files.readString(Path.of("k8s", "secret.example.yaml")));
        Map<String, Object> stringData = (Map<String, Object>) secret.get("stringData");
        assertThat(stringData).containsKey("AGENTFLOW_WRITE_TOKEN");
    }
}
