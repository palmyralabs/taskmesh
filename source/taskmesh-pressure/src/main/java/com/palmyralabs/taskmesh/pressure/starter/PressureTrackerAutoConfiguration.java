/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.starter;

import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Scope;

import com.palmyralabs.taskmesh.pressure.BoundedReadingTracker;
import com.palmyralabs.taskmesh.pressure.LatencyPressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;

@AutoConfiguration(before = PressureRolesAutoConfiguration.class)
@EnableConfigurationProperties(TaskmeshProperties.class)
public class PressureTrackerAutoConfiguration {

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(ReadingTracker.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.reading-tracker", havingValue = "bounded")
    public ReadingTracker boundedReadingTracker(TaskmeshProperties properties) {
        return new BoundedReadingTracker(PressureSettings.readingHistory(properties));
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(PressureDetector.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.detector", havingValue = "latency")
    public PressureDetector latencyPressureDetector() {
        return new LatencyPressureDetector();
    }
}
