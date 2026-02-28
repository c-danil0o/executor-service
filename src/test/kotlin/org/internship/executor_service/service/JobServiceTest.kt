package org.internship.executor_service.service

import org.internship.executor_service.controller.dto.CreateJobRequest
import org.internship.executor_service.executor.KubernetesExecutor
import org.internship.executor_service.model.ExecutionJob
import org.internship.executor_service.model.JobStatus
import org.internship.executor_service.repository.JobRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.Optional
import java.util.UUID

@ExtendWith(MockitoExtension::class)
class JobServiceTest {

    @Mock
    private lateinit var jobRepository: JobRepository

    @Mock
    private lateinit var kubernetesExecutor: KubernetesExecutor

    private lateinit var jobService: JobService

    @BeforeEach
    fun setUp() {
        jobService = JobService(jobRepository, kubernetesExecutor)
    }

    @Test
    fun submitJob_savesAndDispatchesExecution() {
        val request = CreateJobRequest(
            script = "echo hello",
            cpu = 0.5,
            memoryMb = 256
        )
        val generatedId = UUID.randomUUID()

        `when`(jobRepository.save(org.mockito.ArgumentMatchers.any(ExecutionJob::class.java)))
            .thenAnswer { invocation ->
                val entity = invocation.arguments[0] as ExecutionJob
                entity.id = generatedId
                entity
            }

        val response = jobService.submitJob(request)

        val captor = ArgumentCaptor.forClass(ExecutionJob::class.java)
        verify(jobRepository).save(captor.capture())
        verify(kubernetesExecutor).runJobInKubernetes(generatedId)

        assertEquals("echo hello", captor.value.script)
        assertEquals(0.5, captor.value.cpuCount)
        assertEquals(256, captor.value.memoryMb)

        assertEquals(generatedId, response.id)
        assertEquals(JobStatus.QUEUED, response.status)
        assertEquals("echo hello", response.script)
        assertEquals(0.5, response.cpu)
        assertEquals(256, response.memoryMb)
    }

    @Test
    fun getJob_returnsMappedResponse() {
        val id = UUID.randomUUID()
        val existing = ExecutionJob(
            id = id,
            script = "echo done",
            cpuCount = 1.0,
            memoryMb = 512,
            status = JobStatus.FINISHED,
            exitCode = 0,
            output = "done"
        )

        `when`(jobRepository.findById(id)).thenReturn(Optional.of(existing))

        val response = jobService.getJob(id)

        assertEquals(id, response.id)
        assertEquals(JobStatus.FINISHED, response.status)
        assertEquals(0, response.exitCode)
        assertEquals("done", response.output)
    }

    @Test
    fun getAllJobs_returnsMappedResponses() {
        val job1 = ExecutionJob(
            id = UUID.randomUUID(),
            script = "echo one",
            cpuCount = 0.5,
            memoryMb = 256,
            status = JobStatus.QUEUED
        )
        val job2 = ExecutionJob(
            id = UUID.randomUUID(),
            script = "echo two",
            cpuCount = 1.0,
            memoryMb = 512,
            status = JobStatus.FINISHED,
            exitCode = 0,
            output = "two"
        )

        `when`(jobRepository.findAll()).thenReturn(listOf(job1, job2))

        val responses = jobService.getAllJobs()

        assertEquals(2, responses.size)
        assertEquals(job1.id, responses[0].id)
        assertEquals(JobStatus.QUEUED, responses[0].status)
        assertEquals(job2.id, responses[1].id)
        assertEquals(JobStatus.FINISHED, responses[1].status)
    }

    @Test
    fun getJob_whenMissing_throwsNotFound() {
        val id = UUID.randomUUID()
        `when`(jobRepository.findById(id)).thenReturn(Optional.empty())

        val ex = assertThrows(ResponseStatusException::class.java) {
            jobService.getJob(id)
        }

        assertEquals(HttpStatus.NOT_FOUND, ex.statusCode)
    }
}
