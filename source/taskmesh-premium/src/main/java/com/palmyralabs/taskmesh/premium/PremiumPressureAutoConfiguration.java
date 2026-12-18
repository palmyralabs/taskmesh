/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.premium;

import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Scope;

import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

@AutoConfiguration(beforeName = "com.palmyralabs.taskmesh.pressure.starter.PressureRolesAutoConfiguration")
public class PremiumPressureAutoConfiguration {

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(UsageModeDetector.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.usage-mode", havingValue = "cussr")
    public UsageModeDetector cusSrUsageModeDetector() {
        return new CusSrDetector();
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(PressureAdjuster.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.adjuster", havingValue = "reflex")
    public PressureAdjuster reflexPressureAdjuster() {
        return PremiumAdjusters.reflex();
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(PressureAdjuster.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.adjuster", havingValue = "sentinel")
    public PressureAdjuster sentinelPressureAdjuster() {
        return PremiumAdjusters.sentinel();
    }
}
