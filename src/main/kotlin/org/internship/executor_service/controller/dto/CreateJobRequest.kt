package org.internship.executor_service.controller.dto

import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class CreateJobRequest(
    @field:NotBlank
    @field:Size(max = 10000)
    val script: String,

    @field:DecimalMin("0.001")
    @field:DecimalMax("16.0")
    val cpu: Double?,

    @field:Min(16)
    @field:Max(65536)
    val memoryMb: Int?
)
