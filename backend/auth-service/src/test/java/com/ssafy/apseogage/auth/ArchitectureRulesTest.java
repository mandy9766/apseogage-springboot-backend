package com.ssafy.apseogage.auth;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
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

	private static final String ROOT = "com.ssafy.apseogage.auth";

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
	@DisplayName("Auth 는 다른 서비스 패키지를 import 하지 않는다")
	void noCrossServiceDependency() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + "..")
				.should().dependOnClassesThat().resideInAnyPackage(
						"com.ssafy.apseogage.gateway..",
						"com.ssafy.apseogage.financial..",
						"com.ssafy.apseogage.simulation..",
						"com.ssafy.apseogage.notification..")
				.because("""
						서비스를 나눈 이유가 배포와 스키마를 분리하기 위해서인데 \
						컴파일 의존성이 생기면 그 경계가 다시 붙는다. \
						데이터가 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md 6).""");

		rule.check(classes);
	}

	@Test
	@DisplayName("Auth 는 Kafka 에 의존하지 않는다")
	void noKafkaDependency() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + "..")
				.should().dependOnClassesThat().resideInAnyPackage(
						"org.springframework.kafka..",
						"org.apache.kafka..")
				.because("""
						Auth 는 Kafka Producer 도 Consumer 도 갖지 않는다 (Spec 2026-09-07-auth-service-split). \
						권한 캐시 무효화는 Kafka 가 아니라 Auth 의 동기 Redis 삭제다 — \
						전달 지연을 허용하는 채널로는 권한 회수 즉시성(NFR-007)을 보장할 수 없다.""")
				.allowEmptyShould(true);

		rule.check(classes);
	}
}
