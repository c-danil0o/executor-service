package org.internship.executor_service.repository

import org.internship.executor_service.model.ExecutionJob
import org.internship.executor_service.model.JobStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface JobRepository : JpaRepository<ExecutionJob, UUID> {
    fun findByStatusIn(statuses: Collection<JobStatus>): List<ExecutionJob>
}
