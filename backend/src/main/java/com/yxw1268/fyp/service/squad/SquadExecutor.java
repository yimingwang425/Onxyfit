package com.yxw1268.fyp.service.squad;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** Its own threads: a conversation takes tens of seconds, and must not hold up emails and the like. */
@Configuration
public class SquadExecutor {

    static final String NAME = "squadTaskExecutor";

    @Bean(name = NAME)
    public ThreadPoolTaskExecutor squadTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(6);
        executor.setMaxPoolSize(6);
        executor.setQueueCapacity(500);
        executor.setAllowCoreThreadTimeOut(true);
        executor.setThreadNamePrefix("squad-");
        return executor;
    }
}
