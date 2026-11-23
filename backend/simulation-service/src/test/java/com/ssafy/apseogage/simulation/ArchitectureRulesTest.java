package com.ssafy.apseogage.simulation;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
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

	private static final String ROOT = "com.ssafy.apseogage.simulation";

	/**
	 * 순수 도메인 패키지 — Spring·JPA·Repository·{@code now()}·부동소수점을 쓰지 않는다.
	 *
	 * <p>QA-009 에서 {@code backtest.domain} 을 추가했다. 규칙이 {@code engine.domain} 에만
	 * 걸려 있으면 <b>새 기능 폴더가 생길 때마다 규칙이 따라가지 않아</b> 처음 만든 패키지에만
	 * 적용된다 — 실제로 QA-009 리뷰에서 그 상태가 발견됐다(파일을 직접 읽는
	 * {@code BacktestSeedDataset} 이 {@code domain} 에 있었고 아무 규칙도 막지 않았다.
	 * 그 클래스는 {@code backtest.infrastructure} 로 옮겼다).
	 *
	 * <p><b>{@code BigDecimal} 규칙은 여기에 넓히지 않는다.</b> {@code backtest.domain} 의
	 * MAE·WAPE 는 금액이 아니라 <b>비율·평균</b>이고(WAPE 는 소수 6자리 비율, 영업일당 평균은
	 * 나눗셈 중간값), {@code BIG_DECIMAL_RATIO_TYPES} 예외와 같은 성격이다. 금액 자체는 이
	 * 패키지에서도 전부 원 단위 {@code long} 이다 — 부동소수점 금지는 위에서 그대로 적용된다.
	 */
	private static final String[] PURE_DOMAIN_PACKAGES = {
			ROOT + ".engine.domain..", ROOT + ".backtest.domain.."};

	private final JavaClasses classes = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages(ROOT);

	// ────────────────────────────────────────────────────────────
	// engine/domain — 순수 도메인 (NFR-001, FR-BT-003)
	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("engine.domain·backtest.domain 은 Spring 에 의존하지 않는다")
	void engineDomainHasNoSpringDependency() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(PURE_DOMAIN_PACKAGES)
				.should().dependOnClassesThat().resideInAnyPackage("org.springframework..")
				.because("""
						엔진이 Spring 컨테이너를 필요로 하면 컨테이너 없이 테스트할 수 없고, \
						@Autowired 로 Repository 가 새어 들어와 결정론(NFR-001)이 깨진다. \
						new SimulationEngine() 으로 만들 수 있어야 한다.""");

		rule.check(classes);
	}

	@Test
	@DisplayName("engine.domain·backtest.domain 은 JPA 에 의존하지 않는다")
	void engineDomainHasNoJpaDependency() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(PURE_DOMAIN_PACKAGES)
				.should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..")
				.because("""
						@Entity 를 붙이는 순간 도메인 모델이 테이블 구조에 묶인다. \
						엔진은 Twin Snapshot 을 인자로 받고, 영속화는 run/ 이 한다.""");

		rule.check(classes);
	}

	@Test
	@DisplayName("engine.domain·backtest.domain 은 Repository 를 부르지 않는다 — Snapshot 을 인자로 받는다")
	void engineDomainDoesNotCallRepositories() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(PURE_DOMAIN_PACKAGES)
				.should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
				.because("""
						엔진이 Twin 을 직접 조회하면 (1) Scenario 가 Financial 스키마에 의존하고 \
						(2) 같은 입력이어도 그 사이 Twin 이 바뀌면 결과가 달라지며 \
						(3) 후보 100개를 평가하면 Twin 을 100번 가져온다. \
						1 SimulationRun = 1 Twin Snapshot (CLAUDE.md 6).""");

		rule.check(classes);
	}

	@Test
	@DisplayName("engine.domain·backtest.domain·backtest.application 은 현재 시각을 읽지 않는다")
	void engineDomainDoesNotReadCurrentTime() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(ROOT + ".engine.domain..", ROOT + ".backtest.domain..",
						ROOT + ".backtest.application..")
				.should().callMethodWhere(isNowCall())
				.because("""
						지금 시각을 안에서 읽으면 같은 입력으로 돌려도 어제와 오늘의 결과가 달라지고 \
						(NFR-001 위반), 백테스트에서 과거 시점 기준으로 돌릴 방법이 없어진다 (FR-BT-003). \
						기준일은 PlanningPeriod 로 주입한다.""");

		rule.check(classes);
	}

	/**
	 * BR-046 비율(reserveRatio) 계산에 {@code BigDecimal}이 필요한 값 객체 (BE-024,
	 * Spec 2026-09-11-dashboard-goal-metrics §핵심 설계 6). 금액 자체는 이 타입들도 전부
	 * {@link com.ssafy.apseogage.simulation.engine.domain.Money}만 쓴다 — {@code BigDecimal}은
	 * 비율(reserveRatio)이거나 비율 곱을 원 단위로 떨어뜨리는 중간 계산에만 쓰인다.
	 *
	 * <p><b>이 예외는 {@code BigDecimal} 규칙에만 적용한다.</b> {@code Double}·{@code Float} 금지는
	 * 예외 없이 전체 {@code engine.domain}에 그대로 적용한다 — 두 규칙을 하나로 묶으면 예외가 늘 때마다
	 * 부동소수점 금지까지 함께 풀린다(REVIEW MEDIUM-4, 2026-09-11 재검토,
	 * `docs/APSEOGAGE_PROJECT_SETUP_GUIDE.md` "규칙은 여기서 멈춘다").
	 */
	private static final java.util.Set<String> BIG_DECIMAL_RATIO_TYPES =
			java.util.Set.of("OperatingPolicy", "TwelveMonthSummary", "MonthlyGoals",
					// BE-025, Spec 2026-09-11-baseline-plan-comparison §핵심 설계 3 — share(0.0~1.0)는
					// 원 단위 금액이 아니라 비율 자체다. CauseContribution(AI-06)과 저장 계약이 이미
					// BigDecimal share 를 쓰고 있어 같은 타입으로 맞춘다.
					"CauseAttribution", "CardAttribution");

	@Test
	@DisplayName("engine.domain·backtest.domain 은 금액에 부동소수점(Double/Float)을 쓰지 않는다 (FR-NORM-003) — 예외 없음")
	void engineDomainUsesNoFloatingPointTypes() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(PURE_DOMAIN_PACKAGES)
				.should().dependOnClassesThat().haveFullyQualifiedName("java.lang.Double")
				.orShould().dependOnClassesThat().haveFullyQualifiedName("java.lang.Float")
				.because("""
						모든 금액은 원 단위 정수다. Double/Float 는 반올림 오차를 만들고 \
						'반복 실행 결과가 원 단위까지 같다'(FR-SIM-002)를 만족할 수 없다. \
						BigDecimal 과 달리 이 규칙에는 예외를 두지 않는다 — 비율 계산도 \
						BigDecimal 로 충분하다.""");

		rule.check(classes);
	}

	@Test
	@DisplayName("engine.domain 은 금액에 BigDecimal 을 쓰지 않는다 (FR-NORM-003) — 비율 전용 값 객체만 예외")
	void engineDomainUsesNoBigDecimalForAmounts() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + ".engine.domain..")
				.and(new DescribedPredicate<JavaClass>(
						"BR-046 비율 계산에 BigDecimal 이 필요한 값 객체가 아님") {
					@Override
					public boolean test(JavaClass javaClass) {
						return !BIG_DECIMAL_RATIO_TYPES.contains(javaClass.getSimpleName());
					}
				})
				.should().dependOnClassesThat().haveFullyQualifiedName("java.math.BigDecimal")
				.because("""
						모든 금액은 원 단위 정수다. BigDecimal 을 금액에 쓰면 '반복 실행 결과가 \
						원 단위까지 같다'(FR-SIM-002)를 만족할 수 없다. \
						OperatingPolicy.reserveRatio·TwelveMonthSummary/MonthlyGoals 의 비율 곱 계산과 \
						CauseAttribution/CardAttribution 의 share(0.0~1.0)는 \
						BR-046·FR-SIM-012 이 요구하는 비율(원 단위가 아닌 소수) 자체라 예외로 둔다 \
						(BE-024, Spec 2026-09-11-dashboard-goal-metrics §핵심 설계 6; \
						BE-025, Spec 2026-09-11-baseline-plan-comparison §핵심 설계 3).""");

		rule.check(classes);
	}

	// ────────────────────────────────────────────────────────────
	// 패키지 구조 — 기능 우선 (가이드 §1-3)
	// ────────────────────────────────────────────────────────────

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

	// ────────────────────────────────────────────────────────────
	// AI → Engine 입력 경로 부재 고정 (FR-SIM-014, BR-013, BR-044,
	// Spec 2026-09-11-simulation-input-integrity §핵심 설계 1)
	// ────────────────────────────────────────────────────────────

	/**
	 * {@code run..}·{@code engine..}(입력을 만드는 쪽, 하위 패키지 전부)이 {@code ai..}를 부르지
	 * 않는다.
	 *
	 * <p><b>방향에 주의한다.</b> Spec 2026-09-11-simulation-input-integrity §핵심 설계 1이 언급하는
	 * {@code aiQueryPathsDoNotRecomputeViaEngineDomain}(QA-003 Phase B, 조회 경로 {@code ai..}·
	 * {@code *.presentation..}이 {@code engine.domain}을 다시 부르지 않는다는 반대 방향 규칙)은
	 * 이 브랜치 시점에 아직 병합되지 않았다({@code docs/qa-003-golden-regression-phase-b-*} 브랜치
	 * 소유, `git log --all` 확인). 이 규칙은 그것과 <b>독립적으로</b> 성립한다 — <i>입력을 만드는
	 * 경로(run..·engine..)가 ai..를 부르지 않는다</i>는 이 규칙만으로도 완결된다.
	 * 그 규칙이 나중에 합류해도 이 규칙을 대체하지 않는다 — 방향이 반대라 둘 다 필요하다.
	 *
	 * <p><b>범위(정정, REVIEW MEDIUM M-1).</b> 초안은 {@code run.application}·{@code engine.domain}
	 * 두 패키지만 언급했다. 그러나 {@code CashflowEntry}를 실제로 만드는 프로덕션 코드는
	 * {@code engine.infrastructure}({@code RestTwinSnapshotClient})에 있고 그 포트 인터페이스는
	 * {@code engine.application}({@code TwinSnapshotPort})에 있다. 이 둘이 빠지면 "입력을 만드는
	 * 어댑터가 AI 추정치를 섞는" 가장 자연스러운 경로가 무보호로 남는다 — 그래서 {@code run..}·
	 * {@code engine..}(하위 패키지 전부)으로 넓힌다.
	 *
	 * <p>지금은 이 방향을 어기는 프로덕션 코드가 0건이다(BR-044, 자연어 카드 생성 범위 밖). 없는
	 * 경로를 검증하는 대신 <b>없는 채로 있음</b>을 빌드가 지키게 한다.
	 */
	@Test
	@DisplayName("(입력 방향) run..·engine.. 은 ai.. 를 부르지 않는다 — AI 발 숫자가 Engine 입력이 되는 경로를 만들지 않는다")
	void engineInputPathsDoNotDependOnAi() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(ROOT + ".run..", ROOT + ".engine..")
				.should().dependOnClassesThat().resideInAPackage(ROOT + ".ai..")
				.because("""
						FR-SIM-014 — AI가 생성한 숫자를 금융 입력으로 쓰지 않는다. 지금은 이 경로가 \
						0건이라(BR-044) 걸러낼 값이 없다 — 그래서 값이 아니라 의존 방향을 막는다. \
						run..·engine..(하위 패키지 전부, engine.infrastructure·engine.application \
						포함)이 ai.. 를 부르는 순간 '누군가 AI 추정치를 Engine 입력에 넣었다'는 뜻이고 \
						빌드가 그 즉시 깨져야 한다. \
						이 방향은 QA-003 Phase B의 조회 경로 규칙(ai..·presentation..이 engine.domain을 \
						다시 부르지 않는다)과 반대 방향이라 서로를 대체하지 않는다 — 그 규칙이 아직 이 \
						브랜치에 없어도(별도 브랜치 소유) 이 규칙은 독립적으로 유효하다.""");

		rule.check(classes);
	}

	@Test
	@DisplayName("Scenario 는 다른 서비스 패키지를 import 하지 않는다")
	void noCrossServiceDependency() {
		ArchRule rule = noClasses()
				.that().resideInAPackage(ROOT + "..")
				.should().dependOnClassesThat().resideInAnyPackage(
						"com.ssafy.apseogage.gateway..",
						"com.ssafy.apseogage.auth..",
						"com.ssafy.apseogage.financial..",
						"com.ssafy.apseogage.notification..")
				.because("""
						서비스를 나눈 이유가 배포와 스키마를 분리하기 위해서인데 \
						컴파일 의존성이 생기면 그 경계가 다시 붙는다. \
						데이터가 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md 6).""");

		rule.check(classes);
	}

	// ────────────────────────────────────────────────────────────
	// 카드 선별 판정은 한 곳에만 (FR-SIM-019, BR-028)
	// ────────────────────────────────────────────────────────────

	/**
	 * "이 카드를 계산에 넣는가" 를 {@code CardSnapshot} 밖에서 따로 판정하지 못하게 막는다.
	 *
	 * <p>이 규칙이 있는 이유는 실제로 사고가 났기 때문이다 (BE-025-1 REVIEW HIGH-1).
	 * 최종 실행 경로에만 {@code enabled} 필터가 있고 편집기 미리보기에는 없어서, 사장님이 꺼 둔
	 * 카드가 미리보기 그래프에만 반영됐다 — 같은 시나리오인데 편집기와 실행 결과의 12개월
	 * 숫자가 달랐다.
	 *
	 * <p><b>계산 경로에서만</b> 막는다 — {@code run..} · {@code optimization..} ·
	 * {@code card.application..}. 저장 계층({@code card.infrastructure})은 이 플래그를 DB 에
	 * 읽고 쓰는 것이 본업이라 대상이 아니고, 판정의 주인인 {@code card.domain} 도 아니다.
	 * {@code SimulationJobWorker} 만 예외다 — 제외 <b>사유</b>를 사용자에게 구분해 알려야 해서
	 * (꺼 둔 카드 / 실행 월 없는 카드) 플래그를 직접 본다.
	 *
	 * <p>계산 경로가 새로 생기면 {@code CardSnapshot.executableInCalculation()} 을 부른다.
	 * 월을 배정하는 추천 경로는 {@code CardSnapshot.eligibleForOptimization()}을 사용한다.
	 */
	@Test
	@DisplayName("카드를 계산에 넣을지는 CardSnapshot 이 판정한다 — 계산 경로가 enabled 로 따로 거르지 않는다")
	void cardInclusionIsDecidedInOnePlace() {
		ArchRule rule = noClasses()
				.that().resideInAnyPackage(
						ROOT + ".run..", ROOT + ".optimization..", ROOT + ".card.application..")
				.and().doNotHaveFullyQualifiedName(ROOT + ".run.application.SimulationJobWorker")
				.should().callMethod(ROOT + ".card.domain.CardSnapshot", "enabled")
				.because("""
						카드를 계산에 넣을지 판정하는 규칙이 두 곳에 복사되면 갈린다. \
						실제로 갈라져 편집기 미리보기와 최종 실행 결과의 숫자가 달랐다 \
						(꺼 둔 카드가 미리보기에만 반영됨). \
						CardSnapshot의 executableInCalculation()/eligibleForOptimization() 을 쓴다 — 기준은 도메인에서 고친다. \
						SimulationJobWorker 는 제외 사유를 사용자에게 구분해 알리려고 예외로 둔다.""");

		rule.check(classes);
	}

	// ────────────────────────────────────────────────────────────

	/**
	 * {@code LocalDate.now()} · {@code Instant.now()} 같은 "지금 시각" 호출을 잡는다.
	 *
	 * <p>인자 없는 {@code now()} 만 막는다. {@code LocalDate.now(clock)} 은 시계를 주입받는
	 * 형태라 결정론을 깨지 않는다.
	 */
	private static DescribedPredicate<JavaMethodCall> isNowCall() {
		return new DescribedPredicate<>("현재 시각을 읽는 호출 (LocalDate.now() 등)") {
			@Override
			public boolean test(JavaMethodCall call) {
				JavaClass owner = call.getTargetOwner();
				return "now".equals(call.getName())
						&& call.getTarget().getRawParameterTypes().isEmpty()
						&& (owner.getPackageName().startsWith("java.time")
								|| owner.isEquivalentTo(System.class));
			}
		};
	}
}
