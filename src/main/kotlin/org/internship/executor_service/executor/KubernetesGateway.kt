package org.internship.executor_service.executor

import java.util.UUID

data class KubernetesJobSnapshot(
    val active: Int,
    val succeeded: Int,
    val failed: Int
)

data class KubernetesPodSnapshot(
    val podName: String,
    val exitCode: Int?
)

data class KubernetesExecutionSpec(
    val image: String,
    val script: String,
    val cpuCount: Double?,
    val memoryMb: Int?,
    val timeoutSeconds: Long,
    val backoffLimit: Int = 0,
    val ttlSecondsAfterFinished: Int = 300
)

interface KubernetesGateway {
    fun getJobSnapshot(namespace: String, jobName: String): KubernetesJobSnapshot?
    fun createJob(namespace: String, jobName: String, jobId: UUID, spec: KubernetesExecutionSpec)
    fun getLatestPod(namespace: String, jobName: String): KubernetesPodSnapshot?
    fun getPodLogs(namespace: String, podName: String): String?
    fun deleteJob(namespace: String, jobName: String)
}
