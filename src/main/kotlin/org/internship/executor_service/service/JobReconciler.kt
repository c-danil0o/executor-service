package org.internship.executor_service.service

import org.internship.executor_service.executor.KubernetesExecutor
import org.internship.executor_service.model.JobStatus
import org.internship.executor_service.repository.JobRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class JobReconciler(
    private val jobRepository: JobRepository,
    private val kubernetesExecutor: KubernetesExecutor,
    @Value("\${executor.reconcile-enabled:true}") private val reconcileEnabled: Boolean
) {
    private val logger = LoggerFactory.getLogger(JobReconciler::class.java)
    private val activeStatuses = listOf(JobStatus.QUEUED, JobStatus.STARTING, JobStatus.RUNNING)

    @EventListener(ApplicationReadyEvent::class)
    fun reconcileOnStartup() {
        reconcile("startup")
    }

    @Scheduled(fixedDelayString = "\${executor.reconcile-interval-ms:30000}")
    fun reconcilePeriodically() {
        reconcile("periodic")
    }

    private fun reconcile(trigger: String) {
        if (!reconcileEnabled) return

        val orphaned = jobRepository.findByStatusIn(activeStatuses)
            .mapNotNull { it.id }

        if (orphaned.isNotEmpty()) {
            logger.info("Reconciling {} jobs ({})", orphaned.size, trigger)
        }

        orphaned.forEach { jobId ->
            kubernetesExecutor.runJobInKubernetes(jobId)
        }
    }
}
