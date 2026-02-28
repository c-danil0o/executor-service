package org.internship.executor_service.controller

import org.internship.executor_service.controller.dto.CreateJobRequest
import org.internship.executor_service.controller.dto.JobResponse
import org.internship.executor_service.model.JobStatus
import org.internship.executor_service.service.JobService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.util.UUID

@ExtendWith(MockitoExtension::class)
class JobControllerTest {

    @Mock
    private lateinit var jobService: JobService

    private lateinit var controller: JobController

    @BeforeEach
    fun setUp() {
        controller = JobController(jobService)
    }

    @Test
    fun createJob_delegatesToService() {
        val request = CreateJobRequest(script = "echo hello", cpu = 0.5, memoryMb = 256)
        val expected = JobResponse(
            id = UUID.randomUUID(),
            script = "echo hello",
            cpu = 0.5,
            memoryMb = 256,
            status = JobStatus.QUEUED,
            exitCode = null,
            output = null
        )
        `when`(jobService.submitJob(request)).thenReturn(expected)

        val actual = controller.createJob(request)

        assertEquals(expected, actual)
        verify(jobService).submitJob(request)
    }

    @Test
    fun getJobStatus_delegatesToService() {
        val id = UUID.randomUUID()
        val expected = JobResponse(
            id = id,
            script = "echo done",
            cpu = 1.0,
            memoryMb = 512,
            status = JobStatus.FINISHED,
            exitCode = 0,
            output = "done"
        )
        `when`(jobService.getJob(id)).thenReturn(expected)

        val actual = controller.getJobStatus(id)

        assertEquals(expected, actual)
        verify(jobService).getJob(id)
    }

    @Test
    fun getAllJobs_delegatesToService() {
        val expected = listOf(
            JobResponse(
                id = UUID.randomUUID(),
                script = "echo one",
                cpu = 0.5,
                memoryMb = 256,
                status = JobStatus.QUEUED,
                exitCode = null,
                output = null
            ),
            JobResponse(
                id = UUID.randomUUID(),
                script = "echo two",
                cpu = 1.0,
                memoryMb = 512,
                status = JobStatus.FINISHED,
                exitCode = 0,
                output = "two"
            )
        )
        `when`(jobService.getAllJobs()).thenReturn(expected)

        val actual = controller.getAllJobs()

        assertEquals(expected, actual)
        verify(jobService).getAllJobs()
    }
}
