package org.internship.executor_service.executor

import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class KubernetesExecutor {
    @Async
    fun runJobInKubernetes(jobId: UUID) {
        // This runs in a separate background thread!
        println("Background thread started for Job: $jobId")

        // TODO: Connect to k3s, create Pod, wait, run script, update DB
    }
}