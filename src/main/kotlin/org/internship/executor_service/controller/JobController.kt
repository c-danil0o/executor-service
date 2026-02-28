package org.internship.executor_service.controller

import org.internship.executor_service.controller.dto.CreateJobRequest
import org.internship.executor_service.controller.dto.JobResponse
import jakarta.validation.Valid
import org.internship.executor_service.service.JobService
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/jobs")
class JobController(
    private val jobService: JobService
) {
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun createJob(@Valid @RequestBody request: CreateJobRequest): JobResponse {
        return jobService.submitJob(request)
    }

    @GetMapping
    fun getAllJobs(): List<JobResponse> {
        return jobService.getAllJobs()
    }

    @GetMapping("/{id}")
    fun getJobStatus(@PathVariable id: UUID): JobResponse{
        return jobService.getJob(id)
    }
}
