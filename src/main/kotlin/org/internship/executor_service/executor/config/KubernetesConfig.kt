package org.internship.executor_service.executor.config

import io.fabric8.kubernetes.client.ConfigBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class KubernetesConfig {
    @Bean
    fun kubernetesClient(): KubernetesClient {
        val config = ConfigBuilder()
            .withRequestTimeout(30_000)
            .withConnectionTimeout(30_000)
            .build()
        return KubernetesClientBuilder().withConfig(config).build()
    }
}