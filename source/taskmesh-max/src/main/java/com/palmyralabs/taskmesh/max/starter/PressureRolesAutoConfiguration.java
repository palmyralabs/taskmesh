package com.palmyralabs.taskmesh.max.starter;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

@AutoConfiguration(before = TaskmeshEngineAutoConfiguration.class)
public class PressureRolesAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(ReadingTracker.class)
    public ReadingTracker noReadingTracker() {
        return ReadingTracker.NONE;
    }

    @Bean
    @ConditionalOnMissingBean(PressureDetector.class)
    public PressureDetector noPressureDetector() {
        return PressureDetector.NONE;
    }

    @Bean
    @ConditionalOnMissingBean(UsageModeDetector.class)
    public UsageModeDetector noUsageModeDetector() {
        return UsageModeDetector.NONE;
    }

    @Bean
    @ConditionalOnMissingBean(PressureAdjuster.class)
    public PressureAdjuster noPressureAdjuster() {
        return PressureAdjuster.NONE;
    }
}
