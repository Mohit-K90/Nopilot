package com.nopilot.aiservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** Small bounded worker pool for background indexing (used only when nopilot.ai.ingestion.async=true). */
@Configuration
public class AsyncIngestConfig {

    @Bean(name = "ingestExecutor")
    public ThreadPoolTaskExecutor ingestExecutor(AiProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        int threads = Math.max(1, properties.getIngestion().getWorkerThreads());
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(Math.max(1, properties.getIngestion().getQueueCapacity()));
        executor.setThreadNamePrefix("ai-ingest-");
        return executor;
    }
}
