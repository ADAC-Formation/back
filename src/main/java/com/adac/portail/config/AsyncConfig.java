package com.adac.portail.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableAsync
public class AsyncConfig {

    public static final String NOTIFICATION_EMAIL_EXECUTOR = "notificationEmailExecutor";

    // Deux fils suffisent pour le volume du portail et ménagent le relais SMTP ; la file absorbe un message
    // groupé. Au-delà, l'envoi est refusé et journalisé : la notification reste dans la cloche.
    @Bean(NOTIFICATION_EMAIL_EXECUTOR)
    public ThreadPoolTaskExecutor notificationEmailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("notification-email-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }
}
