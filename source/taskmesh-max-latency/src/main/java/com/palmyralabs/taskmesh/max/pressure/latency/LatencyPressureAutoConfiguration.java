package com.palmyralabs.taskmesh.max.pressure.latency;

import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Scope;

import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

@AutoConfiguration(beforeName = "com.palmyralabs.taskmesh.max.starter.PressureRolesAutoConfiguration")
public class LatencyPressureAutoConfiguration {

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(PressureDetector.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.detector", havingValue = "latency")
    public PressureDetector latencyPressureDetector() {
        return new LatencyPressureDetector();
    }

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
    @ConditionalOnProperty(name = "taskmesh.pressure.adjuster", havingValue = "curved")
    public PressureAdjuster curvedPressureAdjuster() {
        return CurvedPressureAdjuster.curved();
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean(PressureAdjuster.class)
    @ConditionalOnProperty(name = "taskmesh.pressure.adjuster", havingValue = "l0-target")
    public PressureAdjuster l0TargetPressureAdjuster() {
        return CurvedPressureAdjuster.l0Target();
    }
}
