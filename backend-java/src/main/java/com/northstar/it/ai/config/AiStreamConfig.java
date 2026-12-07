package com.northstar.it.ai.config;

import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * SSE 流式问答独立线程池：请求线程只负责校验与返回 emitter，读取 Python 流在后台线程完成。
 * 队列满时直接拒绝（AbortPolicy），由调用方返回 50301，避免阻塞 Web 容器线程。
 */
@Configuration
public class AiStreamConfig {

    public static final String EXECUTOR_NAME = "aiStreamExecutor";

    @Bean(name = EXECUTOR_NAME)
    public ThreadPoolTaskExecutor aiStreamExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("ai-stream-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
