package io.osvaldas.backoffice.infra.configuration;

import java.util.concurrent.ThreadPoolExecutor.DiscardPolicy;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@EnableAsync
@Configuration
public class AsyncConfig {

    public static final String NOTIFICATION_RELAY_EXECUTOR = "notificationRelayExecutor";

    // One waiting run is enough: it relays everything committed before it starts, so further requests can be dropped
    @Bean(name = NOTIFICATION_RELAY_EXECUTOR, defaultCandidate = false)
    public ThreadPoolTaskExecutor notificationRelayExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("notificationRelay-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setRejectedExecutionHandler(new DiscardPolicy());
        executor.setTaskDecorator(new ContextPropagatingTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }

}
