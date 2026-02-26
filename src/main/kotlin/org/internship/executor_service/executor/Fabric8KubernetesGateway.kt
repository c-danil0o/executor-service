package org.internship.executor_service.executor

import io.fabric8.kubernetes.api.model.Quantity
import io.fabric8.kubernetes.api.model.batch.v1.JobBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class Fabric8KubernetesGateway(
    private val client: KubernetesClient
) : KubernetesGateway {

    override fun getJobSnapshot(namespace: String, jobName: String): KubernetesJobSnapshot? {
        val k8sJob = client.batch().v1().jobs().inNamespace(namespace).withName(jobName).get() ?: return null
        return KubernetesJobSnapshot(
            active = k8sJob.status?.active ?: 0,
            succeeded = k8sJob.status?.succeeded ?: 0,
            failed = k8sJob.status?.failed ?: 0
        )
    }

    override fun createJob(namespace: String, jobName: String, jobId: UUID, spec: KubernetesExecutionSpec) {
        val resource = JobBuilder()
            .withNewMetadata()
            .withName(jobName)
            .addToLabels("executor-job-id", jobId.toString())
            .endMetadata()
            .withNewSpec()
            .withBackoffLimit(spec.backoffLimit)
            .withActiveDeadlineSeconds(spec.timeoutSeconds)
            .withTtlSecondsAfterFinished(spec.ttlSecondsAfterFinished)
            .withNewTemplate()
            .withNewMetadata()
            .addToLabels("job-name", jobName)
            .endMetadata()
            .withNewSpec()
            .withRestartPolicy("Never")
            .addNewContainer()
            .withName("shell-runner")
            .withImage(spec.image)
            .withCommand("sh", "-c", spec.script)
            .withNewResources()
            .apply {
                spec.memoryMb?.let { memoryMb ->
                    addToRequests("memory", Quantity("${memoryMb}Mi"))
                    addToLimits("memory", Quantity("${memoryMb}Mi"))
                }
                spec.cpuCount?.let { cpuCount ->
                    val cpuQuantity = formatCpuQuantity(cpuCount)
                    addToRequests("cpu", Quantity(cpuQuantity))
                    addToLimits("cpu", Quantity(cpuQuantity))
                }
            }
            .endResources()
            .endContainer()
            .endSpec()
            .endTemplate()
            .endSpec()
            .build()

        client.batch().v1().jobs().inNamespace(namespace).resource(resource).create()
    }

    override fun getLatestPod(namespace: String, jobName: String): KubernetesPodSnapshot? {
        val pod = client.pods()
            .inNamespace(namespace)
            .withLabel("job-name", jobName)
            .list()
            .items
            .maxByOrNull { it.metadata?.creationTimestamp ?: "" }
            ?: return null

        val exitCode = pod.status
            ?.containerStatuses
            ?.firstOrNull()
            ?.state
            ?.terminated
            ?.exitCode

        val name = pod.metadata?.name ?: return null
        return KubernetesPodSnapshot(podName = name, exitCode = exitCode)
    }

    override fun getPodLogs(namespace: String, podName: String): String? {
        return client.pods().inNamespace(namespace).withName(podName).log
    }

    override fun deleteJob(namespace: String, jobName: String) {
        client.batch().v1().jobs().inNamespace(namespace).withName(jobName).delete()
    }

    private fun formatCpuQuantity(cpuCores: Double): String {
        val millicores = (cpuCores * 1000).toInt()
        return if (millicores % 1000 == 0) {
            (millicores / 1000).toString()
        } else {
            "${millicores}m"
        }
    }
}
