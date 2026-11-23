package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 수집 워커 설정 바인딩.
 *
 * <p>{@code VerificationConfig}·{@code IntegrationConfig} 와 같은 방식이다 —
 * 서비스 전역 {@code @ConfigurationPropertiesScan} 을 켜지 않고 기능별로 명시 등록한다.
 * 전역 스캔을 켜면 어떤 프로퍼티 클래스가 실제로 쓰이는지 코드에서 안 보인다.
 */
@Configuration
@EnableConfigurationProperties(SyncWorkerProperties.class)
public class SyncConfig {
}
