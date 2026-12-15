package com.maas.file.bundle;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 大文件打包线程池：限制并发，避免挤占预览请求。 */
@Configuration
public class FileBundleAsyncConfig {

    /** 打包执行器。 */
    @Bean("fileBundleExecutor")
    public TaskExecutor fileBundleExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("file-bundle-");
        executor.initialize();
        return executor;
    }
}
