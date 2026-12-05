package com.myzone.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * 异步任务线程池:缩略图生成、SHA-256 校验、对象清理等后台任务。
 */
@Configuration
public class AsyncConfig {

    @Bean("backgroundExecutor")
    public ThreadPoolTaskExecutor backgroundExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("myzone-bg-");
        executor.initialize();
        return executor;
    }

    /** 转码专用单线程池:串行执行,避免多视频同时转码拖垮在线服务。 */
    @Bean("transcodeExecutor")
    public ThreadPoolTaskExecutor transcodeExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("myzone-transcode-");
        executor.initialize();
        return executor;
    }

    /** 维护任务专用单线程池:旧文件哈希补算等低优先级批处理,不与上传收尾/转码争抢线程。 */
    @Bean("maintenanceExecutor")
    public ThreadPoolTaskExecutor maintenanceExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(4);
        executor.setThreadNamePrefix("myzone-maint-");
        executor.initialize();
        return executor;
    }
}
