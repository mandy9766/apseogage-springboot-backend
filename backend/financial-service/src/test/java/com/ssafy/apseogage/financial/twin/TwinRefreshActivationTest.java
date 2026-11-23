package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.common.config.SchedulingConfig;
import com.ssafy.apseogage.financial.twin.application.TwinVersionRefresh;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinRefreshScheduler;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;

/** 사용자 결정: 시스템 실행 인증 계약이 준비되기 전에는 실제 프로파일도 자동 실행하지 않는다. */
class TwinRefreshActivationTest {
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"api", "batch"})
    void automaticRefreshIsDisabledByDefault(String profile) throws Exception {
        var refresh = mock(TwinVersionRefresh.class);
        try (var context = context(profile, refresh)) {
            context.register(SchedulingConfig.class, TwinRefreshScheduler.class);
            context.refresh();
            assertThat(context.getBeansOfType(TwinRefreshScheduler.class)).isEmpty();
            verifyNoInteractions(refresh);
        }
    }

    @Test
    void explicitBatchOptInRunsOnDedicatedScheduler() throws Exception {
        var refresh = mock(TwinVersionRefresh.class);
        var called = new CountDownLatch(1);
        var thread = new AtomicReference<String>();
        when(refresh.refresh(anyInt())).thenAnswer(call -> {
            thread.set(Thread.currentThread().getName());
            called.countDown();
            return 0;
        });
        try (var context = context("batch", refresh)) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("opt-in",
                    Map.of("apseogage.twin.refresh.enabled", "true",
                            "apseogage.twin.refresh.interval-ms", "20")));
            context.register(SchedulingConfig.class, TwinRefreshScheduler.class);
            context.refresh();
            assertThat(called.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(thread.get()).startsWith("financial-twin-");
        }
    }

    private AnnotationConfigApplicationContext context(String profile, TwinVersionRefresh refresh)
            throws IOException {
        var context = new AnnotationConfigApplicationContext();
        if (profile != null) {
            for (var source : new YamlPropertySourceLoader().load(profile,
                    new ClassPathResource("application-" + profile + ".yml"))) {
                context.getEnvironment().getPropertySources().addLast(source);
            }
        }
        context.registerBean(TwinVersionRefresh.class, () -> refresh);
        return context;
    }
}
