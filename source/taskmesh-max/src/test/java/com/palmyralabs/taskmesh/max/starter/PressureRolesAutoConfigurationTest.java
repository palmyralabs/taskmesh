package com.palmyralabs.taskmesh.max.starter;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.palmyralabs.taskmesh.max.pressure.BoundedReadingTracker;
import com.palmyralabs.taskmesh.max.pressure.latency.CurvedPressureAdjuster;
import com.palmyralabs.taskmesh.max.pressure.latency.CusSrDetector;
import com.palmyralabs.taskmesh.max.pressure.latency.LatencyPressureAutoConfiguration;
import com.palmyralabs.taskmesh.max.pressure.latency.LatencyPressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

class PressureRolesAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LatencyPressureAutoConfiguration.class,
                    PressureTrackerAutoConfiguration.class, PressureRolesAutoConfiguration.class));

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
                "taskmesh.pressure.usage-mode=cussr", "taskmesh.pressure.adjuster=curved").run(context -> {
                    assertInstanceOf(BoundedReadingTracker.class, context.getBean(ReadingTracker.class));
                    assertInstanceOf(LatencyPressureDetector.class, context.getBean(PressureDetector.class));
                    assertInstanceOf(CusSrDetector.class, context.getBean(UsageModeDetector.class));
                    assertInstanceOf(CurvedPressureAdjuster.class, context.getBean(PressureAdjuster.class));
                    assertNotSame(context.getBean(PressureAdjuster.class), context.getBean(PressureAdjuster.class));
                    assertNotSame(context.getBean(ReadingTracker.class), context.getBean(ReadingTracker.class));
                });
    }

    @Test
    void anUnknownNameLeavesTheNoOp() {
        runner.withPropertyValues("taskmesh.pressure.adjuster=nonsense")
                .run(context -> assertSame(PressureAdjuster.NONE, context.getBean(PressureAdjuster.class)));
    }

    @Test
    void anApplicationBeanWinsOverTheNamedImplementation() {
        runner.withUserConfiguration(OwnAdjuster.class).withPropertyValues("taskmesh.pressure.adjuster=l0-target")
                .run(context -> assertSame(OwnAdjuster.MINE, context.getBean(PressureAdjuster.class)));
    }
}
