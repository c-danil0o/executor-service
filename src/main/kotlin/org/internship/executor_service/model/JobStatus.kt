package org.internship.executor_service.model

enum class JobStatus {
    QUEUED,
    STARTING,
    RUNNING,
    FINISHED,
    FAILED,
    TIMED_OUT,
    CANCELLED
}
