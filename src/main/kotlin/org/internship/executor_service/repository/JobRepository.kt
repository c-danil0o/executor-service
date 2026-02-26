package org.internship.executor_service.repository

import org.internship.executor_service.model.ExecutionJob
import org.internship.executor_service.model.JobStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Repository
interface JobRepository : JpaRepository<ExecutionJob, UUID> {
    fun findByStatusIn(statuses: Collection<JobStatus>): List<ExecutionJob>

    @Modifying
    @Transactional
    @Query(
        """
        UPDATE ExecutionJob e SET 
            e.status = :status,
            e.exitCode = COALESCE(:exitCode, e.exitCode),
            e.output = COALESCE(:output, e.output)
        WHERE e.id = :id 
            AND e.status NOT IN :terminalStatuses
        """
    )
    fun updateStatusAtomically(
        id: UUID,
        status: JobStatus,
        exitCode: Int?,
        output: String?,
        terminalStatuses: Collection<JobStatus>
    ): Int
}