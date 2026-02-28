package org.internship.executor_service.executor

import io.fabric8.kubernetes.client.KubernetesClientException
import org.internship.executor_service.model.JobStatus
import org.internship.executor_service.repository.JobRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Service
class KubernetesExecutor(
    private val gateway: KubernetesGateway,
    private val jobRepository: JobRepository,
    @Value("\${executor.namespace:default}") private val namespace: String,
    @Value("\${executor.image:ubuntu:22.04}") private val image: String,
    @Value("\${executor.timeout-seconds:1800}") private val timeoutSeconds: Long,
    @Value("\${executor.poll-interval-ms:2000}") private val pollIntervalMs: Long
) {
    private val logger = LoggerFactory.getLogger(KubernetesExecutor::class.java)
    private val inFlightJobs: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    @Async("executorJobTaskExecutor")
    fun runJobInKubernetes(jobId: UUID) {
        if (!inFlightJobs.add(jobId)) {
            logger.debug("Job {} already has an active executor; skipping", jobId)
            return
        }

        try {
            val record = jobRepository.findById(jobId).orElse(null) ?: return
            if (record.status.isTerminal()) return

            val k8sJobName = toK8sJobName(jobId)

            try {
                val existingJob = gateway.getJobSnapshot(namespace, k8sJobName)
                if (existingJob == null) {
                    updateStatus(jobId, JobStatus.STARTING)
                    logger.info("Creating executor job {} for job {}", k8sJobName, jobId)
                    try {
                        val spec = KubernetesExecutionSpec(
                            image = image,
                            script = record.script,
                            cpuCount = record.cpuCount,
                            memoryMb = record.memoryMb,
                            timeoutSeconds = timeoutSeconds
                        )
                        gateway.createJob(namespace, k8sJobName, jobId, spec)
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
        } finally {
            inFlightJobs.remove(jobId)
        }
    }

    private fun monitorJobUntilTerminal(jobId: UUID, k8sJobName: String) {
        val start = System.currentTimeMillis()
        val timeoutMillis = timeoutSeconds * 1000
        val maxConsecutiveErrors = 3
        var consecutiveErrors = 0

        while (System.currentTimeMillis() - start < timeoutMillis) {
            val snapshot: KubernetesJobSnapshot?
            try {
                snapshot = gateway.getJobSnapshot(namespace, k8sJobName)
                consecutiveErrors = 0
            } catch (e: Exception) {
                consecutiveErrors++
                logger.warn(
                    "Transient error polling job {} ({}/{}): {}",
                    k8sJobName, consecutiveErrors, maxConsecutiveErrors, e.message
                )
                if (consecutiveErrors >= maxConsecutiveErrors) {
                    throw e
                }
                Thread.sleep(pollIntervalMs)
                continue
            }

            if (snapshot == null) {
                updateStatus(jobId, JobStatus.FAILED, -1)
                return
            }

            if (snapshot.active > 0) {
                updateStatus(jobId, JobStatus.RUNNING)
            }

            if (snapshot.succeeded > 0 || snapshot.failed > 0) {
                finalizeFromPodState(jobId, k8sJobName)
                cleanupKubernetesJob(k8sJobName)
                return
            }

            Thread.sleep(pollIntervalMs)
        }

        val logs = readPodLogs(k8sJobName)
        updateStatus(jobId, JobStatus.TIMED_OUT, -1, logs)
        cleanupKubernetesJob(k8sJobName)
    }

    private fun finalizeFromPodState(jobId: UUID, k8sJobName: String) {
        val pod = gateway.getLatestPod(namespace, k8sJobName)
        val exitCode = pod?.exitCode ?: -1
        val podName = pod?.podName

        val logs = if (podName != null) {
            try {
                gateway.getPodLogs(namespace, podName)
            } catch (e: Exception) {
                logger.warn("Failed reading logs for {}: {}", k8sJobName, e.message)
                null
            }
        } else {
            null
        }

        if (exitCode == 0) {
            updateStatus(jobId, JobStatus.FINISHED, exitCode, logs)
        } else {
            updateStatus(jobId, JobStatus.FAILED, exitCode, logs)
        }
    }

    private fun readPodLogs(k8sJobName: String): String? {
        return try {
            val pod = gateway.getLatestPod(namespace, k8sJobName) ?: return null
            gateway.getPodLogs(namespace, pod.podName)
        } catch (e: Exception) {
            logger.warn("Failed reading logs for {}: {}", k8sJobName, e.message)
            null
        }
    }

    private fun cleanupKubernetesJob(k8sJobName: String) {
        try {
            logger.info("Cleaning up Kubernetes job {}", k8sJobName)
            gateway.deleteJob(namespace, k8sJobName)
        } catch (e: Exception) {
            logger.warn("Failed to delete Kubernetes job {}: {}", k8sJobName, e.message)
        }
    }

    private fun updateStatus(
        id: UUID,
        status: JobStatus,
        exitCode: Int? = null,
        output: String? = null
    ) {
        val updated = jobRepository.updateStatusAtomically(
            id = id,
            status = status,
            exitCode = exitCode,
            output = output,
            terminalStatuses = JobStatus.terminalStatuses
        )
        if (updated == 0) {
            logger.debug("Status update to {} skipped for job {} (already terminal or missing)", status, id)
        }
    }

    private fun toK8sJobName(jobId: UUID): String = "executor-job-$jobId".lowercase()
}