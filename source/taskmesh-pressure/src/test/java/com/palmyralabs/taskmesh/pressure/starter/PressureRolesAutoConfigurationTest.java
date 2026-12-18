/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.starter;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.palmyralabs.taskmesh.pressure.BoundedReadingTracker;
import com.palmyralabs.taskmesh.pressure.LatencyPressureDetector;
import com.palmyralabs.taskmesh.pressure.basic.ScheduledCourtesyDetector;
import com.palmyralabs.taskmesh.pressure.basic.StepperAdjuster;
import com.palmyralabs.taskmesh.premium.CusSrDetector;
import com.palmyralabs.taskmesh.premium.PremiumPressureAutoConfiguration;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.standard.CourtesyDetector;
import com.palmyralabs.taskmesh.standard.CurvedPressureAdjuster;
import com.palmyralabs.taskmesh.standard.StandardPressureAutoConfiguration;

class PressureRolesAutoConfigurationTest {

    private final ApplicationContextRunner basic = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PressureTrackerAutoConfiguration.class,
                    BasicPressureAutoConfiguration.class, PressureRolesAutoConfiguration.class));

    private final ApplicationContextRunner runner = basic.withConfiguration(
            AutoConfigurations.of(StandardPressureAutoConfiguration.class, PremiumPressureAutoConfiguration.class));

    @Configuration
    static class OwnAdjuster {
        static final PressureAdjuster MINE = PressureAdjuster.NONE;

        @Bean
        PressureAdjuster myAdjuster() {
            return MINE;
        }
    }

    @Test
    void withoutPropertiesEveryRoleIsTheNoOp() {
        runner.run(context -> {
            assertSame(ReadingTracker.NONE, context.getBean(ReadingTracker.class));
            assertSame(PressureDetector.NONE, context.getBean(PressureDetector.class));
            assertSame(UsageModeDetector.NONE, context.getBean(UsageModeDetector.class));
            assertSame(PressureAdjuster.NONE, context.getBean(PressureAdjuster.class));
        });
    }

    @Test
    void theNamedImplementationsAreChosenAndMadeFreshForEachCell() {
        runner.withPropertyValues("taskmesh.pressure.reading-tracker=bounded", "taskmesh.pressure.detector=latency",
                "taskmesh.pressure.usage-mode=cussr", "taskmesh.pressure.adjuster=reflex").run(context -> {
                    assertInstanceOf(BoundedReadingTracker.class, context.getBean(ReadingTracker.class));
                    assertInstanceOf(LatencyPressureDetector.class, context.getBean(PressureDetector.class));
                    assertInstanceOf(CusSrDetector.class, context.getBean(UsageModeDetector.class));
                    assertInstanceOf(CurvedPressureAdjuster.class, context.getBean(PressureAdjuster.class));
                    assertNotSame(context.getBean(PressureAdjuster.class), context.getBean(PressureAdjuster.class));
                    assertNotSame(context.getBean(ReadingTracker.class), context.getBean(ReadingTracker.class));
                });
    }

    @Test
    void basicOffersStepperAndTheSchedule() {
        basic.withPropertyValues("taskmesh.pressure.usage-mode=schedule", "taskmesh.pressure.adjuster=stepper",
                "taskmesh.pressure.courtesy-schedule=MON-FRI 09:30-18:00").run(context -> {
                    assertInstanceOf(ScheduledCourtesyDetector.class, context.getBean(UsageModeDetector.class));
                    assertInstanceOf(StepperAdjuster.class, context.getBean(PressureAdjuster.class));
                });
    }

    @Test
    void basicAloneCannotReachStandardOrPremium() {
        basic.withPropertyValues("taskmesh.pressure.usage-mode=cussr", "taskmesh.pressure.adjuster=reflex")
                .run(context -> {
                    assertSame(UsageModeDetector.NONE, context.getBean(UsageModeDetector.class));
                    assertSame(PressureAdjuster.NONE, context.getBean(PressureAdjuster.class));
                });
        basic.withPropertyValues("taskmesh.pressure.usage-mode=courtesy", "taskmesh.pressure.adjuster=hover")
                .run(context -> {
                    assertSame(UsageModeDetector.NONE, context.getBean(UsageModeDetector.class));
                    assertSame(PressureAdjuster.NONE, context.getBean(PressureAdjuster.class));
                });
    }

    @Test
    void standardOffersHoverAndCourtesy() {
        runner.withPropertyValues("taskmesh.pressure.usage-mode=courtesy", "taskmesh.pressure.adjuster=hover")
                .run(context -> {
                    assertInstanceOf(CourtesyDetector.class, context.getBean(UsageModeDetector.class));
                    assertInstanceOf(CurvedPressureAdjuster.class, context.getBean(PressureAdjuster.class));
                });
    }

    @Test
    void premiumOffersSentinel() {
        runner.withPropertyValues("taskmesh.pressure.adjuster=sentinel").run(
                context -> assertInstanceOf(CurvedPressureAdjuster.class, context.getBean(PressureAdjuster.class)));
    }

    @Test
    void anUnknownNameLeavesTheNoOp() {
        runner.withPropertyValues("taskmesh.pressure.adjuster=nonsense")
                .run(context -> assertSame(PressureAdjuster.NONE, context.getBean(PressureAdjuster.class)));
    }

    @Test
    void anApplicationBeanWinsOverTheNamedImplementation() {
        runner.withUserConfiguration(OwnAdjuster.class).withPropertyValues("taskmesh.pressure.adjuster=reflex")
                .run(context -> assertSame(OwnAdjuster.MINE, context.getBean(PressureAdjuster.class)));
    }
}
