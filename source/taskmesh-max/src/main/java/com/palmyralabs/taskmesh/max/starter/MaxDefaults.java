/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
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
