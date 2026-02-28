package org.internship.executor_service.service

import org.internship.executor_service.controller.dto.CreateJobRequest
import org.internship.executor_service.controller.dto.JobResponse
import org.internship.executor_service.executor.KubernetesExecutor
import org.internship.executor_service.model.ExecutionJob
import org.internship.executor_service.repository.JobRepository
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@Service
class JobService(
    private val jobRepository: JobRepository,
    private val kubernetesExecutor: KubernetesExecutor
) {

    fun submitJob(request: CreateJobRequest): JobResponse {
        val newJob = ExecutionJob(
            script = request.script,
            cpuCount = request.cpu,
            memoryMb = request.memoryMb
        )

        val savedJob = jobRepository.save(newJob)

        kubernetesExecutor.runJobInKubernetes(savedJob.id!!)

        return savedJob.toResponse()
    }

    fun getAllJobs(): List<JobResponse> {
        return jobRepository.findAll().map { it.toResponse() }
    }

    fun getJob(id: UUID): JobResponse{
        val job = jobRepository.findById(id).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found")
        }
        return job.toResponse()
    }

    private fun ExecutionJob.toResponse() = JobResponse(
        id = this.id!!,
        script = this.script,
        cpu = this.cpuCount,
        memoryMb = this.memoryMb,
        status = this.status,
        exitCode = this.exitCode,
        output = this.output
    )
}
