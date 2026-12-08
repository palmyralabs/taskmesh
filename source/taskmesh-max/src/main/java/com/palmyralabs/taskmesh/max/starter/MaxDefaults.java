package com.palmyralabs.taskmesh.max.starter;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.env.Environment;

import com.palmyralabs.taskmesh.starter.BacklogPromotion;
import com.palmyralabs.taskmesh.starter.QueueMode;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;

final class MaxDefaults implements BeanPostProcessor {

    static final String QUEUE_MODE = "taskmesh.queue-mode";
    static final String BACKLOG_PROMOTION = "taskmesh.backlog-promotion";

    private final Environment environment;

    MaxDefaults(Environment environment) {
        this.environment = environment;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof TaskmeshProperties p) {
            if (!environment.containsProperty(QUEUE_MODE)) {
                p.setQueueMode(QueueMode.PARTITIONED);
            }
            if (!environment.containsProperty(BACKLOG_PROMOTION)) {
                p.setBacklogPromotion(BacklogPromotion.THROTTLED);
            }
        }
        return bean;
    }
}
