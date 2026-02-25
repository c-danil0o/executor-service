package org.internship.executor_service.controller.dto

import org.internship.executor_service.model.JobStatus
import java.util.UUID

data class JobResponse(
    val id: UUID,
    val script: String,
    val cpu: Double?,
    val memoryMb: Int?,
    val status: JobStatus,
    val exitCode: Int?,
    val stdout: String?,
    val stderr: String?,
)
