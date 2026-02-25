package org.internship.executor_service.service

import org.internship.executor_service.executor.KubernetesExecutor
import org.internship.executor_service.model.ExecutionJob
import org.internship.executor_service.model.JobStatus
import org.internship.executor_service.repository.JobRepository
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.util.UUID

@ExtendWith(MockitoExtension::class)
class JobReconcilerTest {

    @Mock
    private lateinit var jobRepository: JobRepository

    @Mock
    private lateinit var kubernetesExecutor: KubernetesExecutor

    @Test
    fun reconcileOnStartup_dispatchesActiveJobsWhenEnabled() {
        val id1 = UUID.randomUUID()
        val id2 = UUID.randomUUID()
        val reconciler = JobReconciler(jobRepository, kubernetesExecutor, true)

        `when`(jobRepository.findByStatusIn(listOf(JobStatus.QUEUED, JobStatus.STARTING, JobStatus.RUNNING)))
            .thenReturn(
                listOf(
                    ExecutionJob(id = id1, script = "echo 1", cpuCount = null, memoryMb = null),
                    ExecutionJob(id = id2, script = "echo 2", cpuCount = null, memoryMb = null)
                )
            )

        reconciler.reconcileOnStartup()

        verify(kubernetesExecutor).runJobInKubernetes(id1)
        verify(kubernetesExecutor).runJobInKubernetes(id2)
    }

    @Test
    fun reconcilePeriodically_doesNothingWhenDisabled() {
        val reconciler = JobReconciler(jobRepository, kubernetesExecutor, false)

        reconciler.reconcilePeriodically()

        verifyNoInteractions(jobRepository, kubernetesExecutor)
    }
}
