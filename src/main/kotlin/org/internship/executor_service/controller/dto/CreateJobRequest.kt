package org.internship.executor_service.controller.dto

data class CreateJobRequest(
    val script: String,
    val cpu: Double?,
    val memoryMb: Int?
)
