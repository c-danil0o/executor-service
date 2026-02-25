package org.internship.executor_service.model

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import java.util.UUID

@Entity
data class ExecutionJob(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @Column(nullable = false)
    var script: String,

    var cpuCount: Double?,
    var memoryMb: Int?,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: JobStatus = JobStatus.QUEUED,

    var exitCode: Int? = null,

    @Column(columnDefinition = "TEXT")
    var stdout: String? = null,

    @Column(columnDefinition = "TEXT")
    var stderr: String? = null
)
