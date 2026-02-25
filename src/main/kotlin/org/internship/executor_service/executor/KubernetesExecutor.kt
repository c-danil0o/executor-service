package org.internship.executor_service.executor

import io.fabric8.kubernetes.api.model.Pod
import io.fabric8.kubernetes.api.model.Quantity
import io.fabric8.kubernetes.api.model.batch.v1.JobBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientException
import org.internship.executor_service.model.JobStatus
import org.internship.executor_service.repository.JobRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class KubernetesExecutor(
    private val client: KubernetesClient,
    private val jobRepository: JobRepository,
    @Value("\${executor.namespace:default}") private val namespace: String,
    @Value("\${executor.image:ubuntu:22.04}") private val image: String,
    @Value("\${executor.timeout-seconds:1800}") private val timeoutSeconds: Long
) {
    private val logger = LoggerFactory.getLogger(KubernetesExecutor::class.java)

    @Async("executorJobTaskExecutor")
    fun runJobInKubernetes(jobId: UUID) {
        val record = jobRepository.findById(jobId).orElse(null) ?: return
        if (record.status.isTerminal()) return

        val k8sJobName = toK8sJobName(jobId)

        try {
            val existingJob = client.batch().v1().jobs().inNamespace(namespace).withName(k8sJobName).get()
            if (existingJob == null) {
                updateStatus(jobId, JobStatus.STARTING)
                logger.info("Creating executor job {} for job {}", k8sJobName, jobId)
                try {
                    createKubernetesJob(jobId, k8sJobName)
                } catch (e: KubernetesClientException) {
                    if (e.code != 409) throw e
                    logger.info("Kubernetes job {} already exists; continuing to monitor", k8sJobName)
                }
            }

            monitorJobUntilTerminal(jobId, k8sJobName)
        } catch (e: Exception) {
            logger.error("Job {} failed abruptly: {}", jobId, e.message, e)
            updateStatus(jobId, JobStatus.FAILED, -1)
            cleanupKubernetesJob(k8sJobName)
        }
    }

    private fun createKubernetesJob(jobId: UUID, k8sJobName: String) {
        val job = jobRepository.findById(jobId).orElseThrow()

        val container = JobBuilder()
            .withNewMetadata()
            .withName(k8sJobName)
            .addToLabels("executor-job-id", jobId.toString())
            .endMetadata()
            .withNewSpec()
            .withBackoffLimit(0)
            .withActiveDeadlineSeconds(timeoutSeconds)
            .withTtlSecondsAfterFinished(300)
            .withNewTemplate()
            .withNewMetadata()
            .addToLabels("job-name", k8sJobName)
            .endMetadata()
            .withNewSpec()
            .withRestartPolicy("Never")
            .addNewContainer()
            .withName("shell-runner")
            .withImage(image)
            .withCommand("sh", "-c", job.script)
            .withNewResources()
            .apply {
                job.memoryMb?.let { memoryMb ->
                    addToRequests("memory", Quantity("${memoryMb}Mi"))
                    addToLimits("memory", Quantity("${memoryMb}Mi"))
                }
                job.cpuCount?.let { cpuCount ->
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

        client.batch().v1().jobs().inNamespace(namespace).resource(container).create()
    }

    private fun monitorJobUntilTerminal(jobId: UUID, k8sJobName: String) {
        val start = System.currentTimeMillis()
        val timeoutMillis = timeoutSeconds * 1000

        while (System.currentTimeMillis() - start < timeoutMillis) {
            val k8sJob = client.batch().v1().jobs().inNamespace(namespace).withName(k8sJobName).get()
            if (k8sJob == null) {
                // likely cleaned by TTL controller while we were reconciling
                val current = jobRepository.findById(jobId).orElse(null) ?: return
                if (!current.status.isTerminal()) {
                    updateStatus(jobId, JobStatus.FAILED, -1)
                }
                return
            }

            val succeeded = k8sJob.status?.succeeded ?: 0
            val failed = k8sJob.status?.failed ?: 0
            val active = k8sJob.status?.active ?: 0

            if (active > 0) {
                updateStatus(jobId, JobStatus.RUNNING)
            }

            if (succeeded > 0 || failed > 0) {
                finalizeFromPodState(jobId, k8sJobName)
                cleanupKubernetesJob(k8sJobName)
                return
            }

            Thread.sleep(2000)
        }

        val logs = readPodLogs(k8sJobName)
        updateStatus(jobId, JobStatus.TIMED_OUT, -1, logs, null)
        cleanupKubernetesJob(k8sJobName)
    }

    private fun finalizeFromPodState(jobId: UUID, k8sJobName: String) {
        val pod = findJobPod(k8sJobName)
        val exitCode = pod
            ?.status
            ?.containerStatuses
            ?.firstOrNull()
            ?.state
            ?.terminated
            ?.exitCode
            ?: -1

        val logs = readPodLogs(k8sJobName)
        if (exitCode == 0) {
            updateStatus(jobId, JobStatus.FINISHED, exitCode, logs, null)
        } else {
            updateStatus(jobId, JobStatus.FAILED, exitCode, logs, null)
        }
    }

    private fun findJobPod(k8sJobName: String): Pod? {
        return client.pods()
            .inNamespace(namespace)
            .withLabel("job-name", k8sJobName)
            .list()
            .items
            .maxByOrNull { it.metadata?.creationTimestamp ?: "" }
    }

    private fun readPodLogs(k8sJobName: String): String? {
        return try {
            val podName = findJobPod(k8sJobName)?.metadata?.name ?: return null
            client.pods().inNamespace(namespace).withName(podName).log
        } catch (e: Exception) {
            logger.warn("Failed reading logs for {}: {}", k8sJobName, e.message)
            null
        }
    }

    private fun cleanupKubernetesJob(k8sJobName: String) {
        try {
            logger.info("Cleaning up Kubernetes job {}", k8sJobName)
            client.batch().v1().jobs().inNamespace(namespace).withName(k8sJobName).delete()
        } catch (e: Exception) {
            logger.warn("Failed to delete Kubernetes job {}: {}", k8sJobName, e.message)
        }
    }

    private fun updateStatus(
        id: UUID,
        status: JobStatus,
        exitCode: Int? = null,
        stdout: String? = null,
        stderr: String? = null
    ) {
        val job = jobRepository.findById(id).orElse(null) ?: return
        if (job.status.isTerminal()) return

        if (status == JobStatus.RUNNING && job.status == JobStatus.RUNNING) return

        job.status = status
        if (exitCode != null) job.exitCode = exitCode
        if (stdout != null) job.stdout = stdout
        if (stderr != null) job.stderr = stderr
        jobRepository.save(job)
    }

    private fun toK8sJobName(jobId: UUID): String = "executor-job-$jobId".lowercase()

    private fun formatCpuQuantity(cpuCores: Double): String {
        val millicores = (cpuCores * 1000).toInt()
        return if (millicores % 1000 == 0) {
            (millicores / 1000).toString()
        } else {
            "${millicores}m"
        }
    }

    private fun JobStatus.isTerminal(): Boolean {
        return this == JobStatus.FINISHED ||
                this == JobStatus.FAILED ||
                this == JobStatus.TIMED_OUT ||
                this == JobStatus.CANCELLED
    }
}
