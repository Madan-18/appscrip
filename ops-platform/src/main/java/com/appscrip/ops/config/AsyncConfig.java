package com.appscrip.ops.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class AsyncConfig {

    @Bean(name = "eventProcessorExecutor")
    public ThreadPoolTaskExecutor eventProcessorExecutor(OpsProperties properties) {
        OpsProperties.Processing proc = properties.getProcessing();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(proc.getCoreWorkers());
        executor.setMaxPoolSize(proc.getMaxWorkers());
        executor.setQueueCapacity(proc.getQueueCapacity());
        executor.setThreadNamePrefix("event-worker-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.initialize();
        return executor;
    }
}
