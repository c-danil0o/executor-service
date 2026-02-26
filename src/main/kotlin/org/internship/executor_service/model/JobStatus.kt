package org.internship.executor_service.model

enum class JobStatus {
    QUEUED,
    STARTING,
    RUNNING,
    FINISHED,
    FAILED,
    TIMED_OUT;

    fun isTerminal(): Boolean = this in terminalStatuses

    companion object {
        val terminalStatuses: Set<JobStatus> = setOf(FINISHED, FAILED, TIMED_OUT)
    }
}