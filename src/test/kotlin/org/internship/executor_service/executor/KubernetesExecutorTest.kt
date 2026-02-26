package org.internship.executor_service.executor

import io.fabric8.kubernetes.client.KubernetesClientException
import org.internship.executor_service.model.ExecutionJob
import org.internship.executor_service.model.JobStatus
import org.internship.executor_service.repository.JobRepository
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.lenient
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

@ExtendWith(MockitoExtension::class)
class KubernetesExecutorTest {

    @Mock
    private lateinit var gateway: KubernetesGateway

    @Mock
    private lateinit var jobRepository: JobRepository

    @Test
    fun runJobInKubernetes_returnsWhenJobMissing() {
        val jobId = UUID.randomUUID()
        val executor = newExecutor(timeoutSeconds = 5)

        `when`(jobRepository.findById(jobId)).thenReturn(Optional.empty())

        executor.runJobInKubernetes(jobId)

        verifyNoInteractions(gateway)
        verify(jobRepository, never()).updateStatusAtomically(any(), any(), anyOrNull(), anyOrNull(), any())
    }

    @Test
    fun runJobInKubernetes_returnsWhenJobAlreadyTerminal() {
        val jobId = UUID.randomUUID()
        val executor = newExecutor(timeoutSeconds = 5)
        val terminal = ExecutionJob(
            id = jobId,
            script = "echo done",
            cpuCount = null,
            memoryMb = null,
            status = JobStatus.FINISHED,
            exitCode = 0,
            output = "done"
        )

        `when`(jobRepository.findById(jobId)).thenReturn(Optional.of(terminal))

        executor.runJobInKubernetes(jobId)

        verifyNoInteractions(gateway)
        verify(jobRepository, never()).updateStatusAtomically(any(), any(), anyOrNull(), anyOrNull(), any())
    }

    @Test
    fun runJobInKubernetes_createsJobAndMarksFinishedOnZeroExit() {
        val jobId = UUID.randomUUID()
        val namespace = "test"
        val jobName = "executor-job-$jobId".lowercase()
        stubRepositoryJob(jobId)
        val executor = newExecutor(namespace = namespace, timeoutSeconds = 5)

        `when`(gateway.getJobSnapshot(namespace, jobName)).thenReturn(
            null,
            KubernetesJobSnapshot(active = 0, succeeded = 1, failed = 0)
        )
        `when`(gateway.getLatestPod(namespace, jobName))
            .thenReturn(KubernetesPodSnapshot("pod-1", 0))
        `when`(gateway.getPodLogs(namespace, "pod-1")).thenReturn("hello")
        stubUpdateStatus()

        executor.runJobInKubernetes(jobId)

        val expectedSpec = KubernetesExecutionSpec(
            image = "ubuntu:22.04",
            script = "echo test",
            cpuCount = 0.5,
            memoryMb = 128,
            timeoutSeconds = 5
        )
        verify(gateway).createJob(namespace, jobName, jobId, expectedSpec)
        verify(jobRepository).updateStatusAtomically(
            eq(jobId), eq(JobStatus.STARTING), isNull(), isNull(), eq(JobStatus.terminalStatuses)
        )
        verify(jobRepository).updateStatusAtomically(
            eq(jobId), eq(JobStatus.FINISHED), eq(0), eq("hello"), eq(JobStatus.terminalStatuses)
        )
        verify(gateway).deleteJob(namespace, jobName)
    }

    @Test
    fun runJobInKubernetes_marksFailedOnNonZeroExit() {
        val jobId = UUID.randomUUID()
        val namespace = "test"
        val jobName = "executor-job-$jobId".lowercase()
        stubRepositoryJob(jobId)
        val executor = newExecutor(namespace = namespace, timeoutSeconds = 5)

        `when`(gateway.getJobSnapshot(namespace, jobName)).thenReturn(
            KubernetesJobSnapshot(active = 0, succeeded = 1, failed = 0),
            KubernetesJobSnapshot(active = 0, succeeded = 1, failed = 0)
        )
        `when`(gateway.getLatestPod(namespace, jobName))
            .thenReturn(KubernetesPodSnapshot("pod-2", 23))
        `when`(gateway.getPodLogs(namespace, "pod-2")).thenReturn("boom")
        stubUpdateStatus()

        executor.runJobInKubernetes(jobId)

        verify(jobRepository).updateStatusAtomically(
            eq(jobId), eq(JobStatus.FAILED), eq(23), eq("boom"), eq(JobStatus.terminalStatuses)
        )
    }

    @Test
    fun runJobInKubernetes_marksTimedOutWhenDeadlineExceeded() {
        val jobId = UUID.randomUUID()
        val namespace = "test"
        val jobName = "executor-job-$jobId".lowercase()
        stubRepositoryJob(jobId)
        val executor = newExecutor(namespace = namespace, timeoutSeconds = 0)

        `when`(gateway.getJobSnapshot(namespace, jobName)).thenReturn(
            KubernetesJobSnapshot(active = 1, succeeded = 0, failed = 0)
        )
        `when`(gateway.getLatestPod(namespace, jobName))
            .thenReturn(KubernetesPodSnapshot("pod-timeout", null))
        `when`(gateway.getPodLogs(namespace, "pod-timeout")).thenReturn("still running")
        stubUpdateStatus()

        executor.runJobInKubernetes(jobId)

        verify(jobRepository).updateStatusAtomically(
            eq(jobId), eq(JobStatus.TIMED_OUT), eq(-1), eq("still running"), eq(JobStatus.terminalStatuses)
        )
        verify(gateway).deleteJob(namespace, jobName)
    }

    @Test
    fun runJobInKubernetes_continuesWhenCreateReturns409() {
        val jobId = UUID.randomUUID()
        val namespace = "test"
        val jobName = "executor-job-$jobId".lowercase()
        stubRepositoryJob(jobId)
        val executor = newExecutor(namespace = namespace, timeoutSeconds = 5)

        `when`(gateway.getJobSnapshot(namespace, jobName)).thenReturn(
            null,
            KubernetesJobSnapshot(active = 0, succeeded = 1, failed = 0)
        )
        `when`(gateway.getLatestPod(namespace, jobName))
            .thenReturn(KubernetesPodSnapshot("pod-409", 0))
        `when`(gateway.getPodLogs(namespace, "pod-409")).thenReturn("ok")
        stubUpdateStatus()
        val expectedSpec = KubernetesExecutionSpec(
            image = "ubuntu:22.04",
            script = "echo test",
            cpuCount = 0.5,
            memoryMb = 128,
            timeoutSeconds = 5
        )
        doThrow(KubernetesClientException("already exists", 409, null))
            .`when`(gateway)
            .createJob(namespace, jobName, jobId, expectedSpec)

        executor.runJobInKubernetes(jobId)

        verify(jobRepository).updateStatusAtomically(
            eq(jobId), eq(JobStatus.FINISHED), eq(0), eq("ok"), eq(JobStatus.terminalStatuses)
        )
    }

    @Test
    fun runJobInKubernetes_marksFailedWhenJobDisappears() {
        val jobId = UUID.randomUUID()
        val namespace = "test"
        val jobName = "executor-job-$jobId".lowercase()
        stubRepositoryJob(jobId)
        val executor = newExecutor(namespace = namespace, timeoutSeconds = 5)

        `when`(gateway.getJobSnapshot(namespace, jobName)).thenReturn(
            KubernetesJobSnapshot(active = 1, succeeded = 0, failed = 0),
            null
        )
        stubUpdateStatus()

        executor.runJobInKubernetes(jobId)

        verify(jobRepository).updateStatusAtomically(
            eq(jobId), eq(JobStatus.FAILED), eq(-1), isNull(), eq(JobStatus.terminalStatuses)
        )
    }

    @Test
    fun runJobInKubernetes_skipsWhenJobAlreadyInFlight() {
        val jobId = UUID.randomUUID()
        val namespace = "test"
        val jobName = "executor-job-$jobId".lowercase()
        stubRepositoryJob(jobId)
        val executor = newExecutor(namespace = namespace, timeoutSeconds = 5)

        val latch = CountDownLatch(1)
        val startedLatch = CountDownLatch(1)

        `when`(gateway.getJobSnapshot(namespace, jobName)).thenAnswer {
            startedLatch.countDown()
            latch.await()
            KubernetesJobSnapshot(active = 0, succeeded = 1, failed = 0)
        }
        lenient().`when`(gateway.getLatestPod(namespace, jobName))
            .thenReturn(KubernetesPodSnapshot("pod-dup", 0))
        lenient().`when`(gateway.getPodLogs(namespace, "pod-dup")).thenReturn("ok")
        stubUpdateStatus()

        val pool = Executors.newFixedThreadPool(2)
        try {
            pool.submit { executor.runJobInKubernetes(jobId) }
            startedLatch.await()

            // Second call should be skipped because the first is still in-flight
            executor.runJobInKubernetes(jobId)

            // Only one findById should have happened (from the first call)
            verify(jobRepository).findById(jobId)

            latch.countDown()
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun runJobInKubernetes_marksFailedOnUnexpectedException() {
        val jobId = UUID.randomUUID()
        val namespace = "test"
        val jobName = "executor-job-$jobId".lowercase()
        stubRepositoryJob(jobId)
        val executor = newExecutor(namespace = namespace, timeoutSeconds = 5)

        `when`(gateway.getJobSnapshot(namespace, jobName))
            .thenThrow(RuntimeException("k8s unreachable"))
        stubUpdateStatus()

        executor.runJobInKubernetes(jobId)

        verify(jobRepository).updateStatusAtomically(
            eq(jobId), eq(JobStatus.FAILED), eq(-1), isNull(), eq(JobStatus.terminalStatuses)
        )
        verify(gateway).deleteJob(namespace, jobName)
    }

    private fun stubRepositoryJob(jobId: UUID) {
        val job = ExecutionJob(
            id = jobId,
            script = "echo test",
            cpuCount = 0.5,
            memoryMb = 128,
            status = JobStatus.QUEUED
        )

        `when`(jobRepository.findById(jobId)).thenAnswer { Optional.of(job) }
    }

    private fun stubUpdateStatus() {
        lenient().`when`(
            jobRepository.updateStatusAtomically(any(), any(), anyOrNull(), anyOrNull(), any())
        ).thenReturn(1)
    }

    private fun newExecutor(
        namespace: String = "default",
        timeoutSeconds: Long,
        pollIntervalMs: Long = 1
    ): KubernetesExecutor {
        return KubernetesExecutor(
            gateway = gateway,
            jobRepository = jobRepository,
            namespace = namespace,
            image = "ubuntu:22.04",
            timeoutSeconds = timeoutSeconds,
            pollIntervalMs = pollIntervalMs
        )
    }
}