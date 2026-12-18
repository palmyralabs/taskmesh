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
