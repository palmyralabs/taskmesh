/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.starter;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Scope;

import com.palmyralabs.taskmesh.pressure.basic.CourtesySchedule;
import com.palmyralabs.taskmesh.pressure.basic.ScheduledCourtesyDetector;
import com.palmyralabs.taskmesh.pressure.basic.StepperAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;

@AutoConfiguration(before = PressureRolesAutoConfiguration.class)
@EnableConfigurationProperties(TaskmeshProperties.class)
public class BasicPressureAutoConfiguration {

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(PressureAdjuster.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.adjuster", havingValue = "stepper")
    public PressureAdjuster stepperPressureAdjuster() {
        return new StepperAdjuster();
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(UsageModeDetector.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.usage-mode", havingValue = "schedule")
    public UsageModeDetector scheduledCourtesyDetector(TaskmeshProperties properties) {
        var pressure = properties.getPressure();
        String zone = pressure.getCourtesyZone();
        Clock clock = zone == null || zone.isBlank() ? Clock.systemDefaultZone() : Clock.system(ZoneId.of(zone));
        return new ScheduledCourtesyDetector(CourtesySchedule.parse(pressure.getCourtesySchedule()), clock);
    }
}
