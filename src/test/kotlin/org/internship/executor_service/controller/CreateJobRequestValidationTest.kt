package org.internship.executor_service.controller

import jakarta.validation.Validation
import org.internship.executor_service.controller.dto.CreateJobRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CreateJobRequestValidationTest {

    private val validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun blankScript_isRejected() {
        val request = CreateJobRequest(script = "   ", cpu = 0.5, memoryMb = 256)

        val violations = validator.validate(request)

        assertTrue(violations.any { it.propertyPath.toString() == "script" })
    }

    @Test
    fun invalidCpuAndMemory_areRejected() {
        val request = CreateJobRequest(script = "echo ok", cpu = 0.0, memoryMb = 8)

        val violations = validator.validate(request)

        val invalidFields = violations.map { it.propertyPath.toString() }.toSet()
        assertTrue(invalidFields.contains("cpu"))
        assertTrue(invalidFields.contains("memoryMb"))
    }

    @Test
    fun validRequest_passesValidation() {
        val request = CreateJobRequest(script = "echo ok", cpu = 1.0, memoryMb = 256)

        val violations = validator.validate(request)

        assertEquals(0, violations.size)
    }
}
