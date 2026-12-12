package cn.csu.crc.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 线程池配置。
 *
 * <p>{@code reviewTaskExecutor} 供评审任务异步执行与 SSE 事件转发使用（架构说明书 4.4 节），
 * 队列满时采用 {@link ThreadPoolExecutor.CallerRunsPolicy} 反压，避免任务被静默丢弃。</p>
 */
@Configuration
public class ThreadPoolConfig {

    @Bean(name = "reviewTaskExecutor", destroyMethod = "shutdown")
    public ThreadPoolTaskExecutor reviewTaskExecutor(
            @Value("${crc.thread-pool.review.core-size:4}") int coreSize,
            @Value("${crc.thread-pool.review.max-size:16}") int maxSize,
            @Value("${crc.thread-pool.review.queue-capacity:200}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreSize);
        executor.setMaxPoolSize(maxSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("review-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        return executor;
    }
}
