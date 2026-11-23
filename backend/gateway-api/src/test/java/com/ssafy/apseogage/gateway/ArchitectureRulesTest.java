package com.ssafy.apseogage.gateway;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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

	private static final String ROOT = "com.ssafy.apseogage.gateway";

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
	@DisplayName("Edge 는 다른 서비스 패키지를 import 하지 않는다")
	void noCrossServiceDependency() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + "..")
				.should().dependOnClassesThat().resideInAnyPackage(
						"com.ssafy.apseogage.auth..",
						"com.ssafy.apseogage.financial..",
						"com.ssafy.apseogage.simulation..",
						"com.ssafy.apseogage.notification..")
				.because("""
						서비스를 나눈 이유가 배포와 스키마를 분리하기 위해서인데 \
						컴파일 의존성이 생기면 그 경계가 다시 붙는다. \
						데이터가 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md 6).""");

		rule.check(classes);
	}

	// ────────────────────────────────────────────────────────────
	// Ownership (BE-040-1 · NFR-007)

	/**
	 * 판정이 Controller 마다 복붙된 private {@code scope()} 에 흩어져 있다.
	 * 새 Controller 가 하나 빠뜨려도 컴파일도 테스트도 통과하고, 그 경로만 조용히 열린다.
	 * 사람이 리뷰에서 잡아야 하는 규칙을 여기로 옮긴다.
	 */
	@Test
	@DisplayName("businessId 를 경로에 받는 Controller 는 Ownership 을 판정한다")
	void businessScopedControllersMustCheckOwnership() {
		ArchRule rule = classes()
				.that(new DescribedPredicate<JavaClass>("businessId 를 경로에 받는 Controller") {
					@Override
					public boolean test(JavaClass clazz) {
						return clazz.isAnnotatedWith(RestController.class)
								&& classLevelPath(clazz).contains("{businessId}");
					}
				})
				.should(new ArchCondition<JavaClass>(
						"UserPermissions.access(businessId) 로 접근 권한을 확인한다") {
					@Override
					public void check(JavaClass clazz, ConditionEvents events) {
						boolean checks = clazz.getMethodCallsFromSelf().stream()
								.anyMatch(call -> "access".equals(call.getName())
										&& call.getTargetOwner().isAssignableTo(UserPermissions.class));
						if (!checks) {
							events.add(SimpleConditionEvent.violated(clazz, clazz.getName()
									+ " 가 businessId 를 받으면서 UserPermissions.access 를 부르지 않는다"));
						}
					}
				})
				.because("""
						Gateway 가 유일한 Ownership 판정 지점이다 (NFR-011). 여기를 빠뜨리면 \
						남의 businessId 를 URL 에 넣은 요청이 그대로 도메인 서비스로 내려간다.""");

		rule.check(classes);
	}

	/** 클래스 레벨 {@code @RequestMapping} 의 경로. 없으면 빈 문자열이다. */
	private static String classLevelPath(JavaClass clazz) {
		if (!clazz.isAnnotatedWith(RequestMapping.class)) {
			return "";
		}
		return String.join(",", clazz.getAnnotationOfType(RequestMapping.class).value());
	}

}
