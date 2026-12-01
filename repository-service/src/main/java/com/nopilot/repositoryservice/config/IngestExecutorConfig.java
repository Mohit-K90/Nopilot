package com.nopilot.repositoryservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** Small bounded worker pool for background GitHub ingestion (used only when nopilot.ingestion.async=true). */
@Configuration
public class IngestExecutorConfig {

    @Bean(name = "repoIngestExecutor")
    public ThreadPoolTaskExecutor repoIngestExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(10);
        executor.setThreadNamePrefix("repo-ingest-");
        return executor;
    }
}
