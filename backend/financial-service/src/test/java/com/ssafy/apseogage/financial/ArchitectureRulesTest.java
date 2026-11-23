package com.ssafy.apseogage.financial;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 아키텍처 규칙을 <b>테스트로</b> 강제한다.
 *
 * <p>가이드 §1-3 과 CLAUDE.md 에 적어둔 규칙은 읽지 않으면 지켜지지 않는다.
 * 여기 있는 규칙은 {@code ./gradlew test} 가 막는다. 리뷰어의 기억력에 의존하지 않는다.
 *
 * <p>규칙을 바꿔야 한다면 이 파일을 고치는 것이 정상 경로다.
 * 다만 <b>왜</b> 바꾸는지 커밋 메시지에 남긴다 — 규칙을 지우는 것은 설계 결정이다.
 */
class ArchitectureRulesTest {

	private static final String ROOT = "com.ssafy.apseogage.financial";

	private final JavaClasses classes = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages(ROOT);

	// ────────────────────────────────────────────────────────────
	// 패키지 구조 — 기능 우선 (가이드 §1-3)

	@Test
	@DisplayName("서비스 최상위에 domain / application 패키지를 두지 않는다")
	void noLayerFirstPackagesAtServiceRoot() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(
						ROOT + ".domain..",
						ROOT + ".application..",
						ROOT + ".infrastructure..",
						ROOT + ".presentation..")
				.should().beTopLevelClasses()
				.because("""
						레이어 우선 구조({서비스}/domain/**)는 기능 하나를 고칠 때 4개 폴더를 오가게 만들고 \
						여러 명이 같은 폴더를 동시에 건드려 충돌한다. \
						기능 우선({서비스}/{기능}/{레이어})로 간다.""")
				// ArchUnit 은 that() 에 걸리는 클래스가 0개면 기본적으로 실패한다.
				// 이 규칙은 "그런 패키지가 아예 없어야 한다"는 뜻이라 0개가 정상이다.
				.allowEmptyShould(true);

		rule.check(classes);
	}

	@Test
	@DisplayName("Financial 는 다른 서비스 패키지를 import 하지 않는다")
	void noCrossServiceDependency() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + "..")
				.should().dependOnClassesThat().resideInAnyPackage(
						"com.ssafy.apseogage.gateway..",
						"com.ssafy.apseogage.auth..",
						"com.ssafy.apseogage.simulation..",
						"com.ssafy.apseogage.notification..")
				.because("""
						서비스를 나눈 이유가 배포와 스키마를 분리하기 위해서인데 \
						컴파일 의존성이 생기면 그 경계가 다시 붙는다. \
						데이터가 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md 6).""");

		rule.check(classes);
	}

	// ────────────────────────────────────────────────────────────
	// 자격증명 경로 — 사업장별 userKey 교체 지점을 하나로 묶는다 (OI-033)

	@Test
	@DisplayName("데이터 소스 계층은 제공자 Adapter 구현을 직접 참조하지 않는다")
	void dataSourceLayerGoesThroughTheCredentialResolver() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(
						ROOT + ".datasource.application..",
						ROOT + ".datasource.domain..",
						ROOT + ".datasource.presentation..")
				.should().dependOnClassesThat().resideInAnyPackage(
						ROOT + ".integration.infrastructure..")
				.because("""
						OI-033 이 해소되면 사업장별 userKey 를 ProviderCredentialResolver 구현 하나만 \
						갈아끼워 넣는다는 것이 이 설계의 전제다. 그런데 호출부가 SsafyUserKeyProvider 나 \
						Adapter 구현을 직접 잡으면 그 지점은 교체로 고쳐지지 않고, 다중 사업장이 켜지는 \
						순간 두 번째 사업장의 소유 확인이 첫 번째 사업장 계정으로 나간다. \
						제공자 접근은 integration.domain 의 포트와 ProviderCredentialResolver 를 통해서만 한다.""")
				.allowEmptyShould(true);

		rule.check(classes);
	}

	// ────────────────────────────────────────────────────────────
	// 결정론 — 탐지 도메인은 시계를 읽지 않는다 (FR-NORM-004, NFR-001)

	@Test
	@DisplayName("반복 탐지 도메인은 현재 시각을 읽지 않는다")
	void patternDomainDoesNotReadTheClock() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + ".pattern.domain..")
				.should().callMethod(LocalDate.class, "now")
				.orShould().callMethod(LocalDate.class, "now", Clock.class)
				.orShould().callMethod(LocalDate.class, "now", ZoneId.class)
				.orShould().callMethod(LocalDateTime.class, "now")
				.orShould().callMethod(LocalDateTime.class, "now", Clock.class)
				.orShould().callMethod(Instant.class, "now")
				.orShould().callMethod(Instant.class, "now", Clock.class)
				.orShould().callMethod(System.class, "currentTimeMillis")
				.orShould().callMethod(System.class, "nanoTime")
				.because("""
						FR-NORM-004 는 반복 후보가 재현 가능하게 생성될 것을 요구한다. 						도메인이 현재 시각을 읽으면 어제 통과한 테스트가 오늘 깨지고, 						같은 거래 집합에서 같은 후보가 나온다는 것을 증명할 수 없다. 						기준일은 인자로 주입받는다 — RecurringDetector.detect(samples, baseDate). 						시계가 필요한 곳은 application 레이어이며 ClockConfig 의 Clock 빈을 받는다.""");

		rule.check(classes);
	}

	@Test
	@DisplayName("반복 탐지 도메인은 JPA 에 의존하지 않는다")
	void patternDomainHasNoJpaDependency() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + ".pattern.domain..")
				.should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..")
				.because("""
						@Entity 를 붙이는 순간 도메인 모델이 테이블 구조에 묶인다. 						탐지·분류 산출물은 record 이고 컨테이너 없이 검증된다 — 						여기에 JPA 가 들어오면 결정론 테스트가 DB 를 필요로 하게 된다. 						행 모양으로 옮기는 것은 pattern.infrastructure 의 RecurringPatternEntity 가 한다.""");

		rule.check(classes);
	}

}
