package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.chat.application.CapabilityResolver;
import com.ssafy.apseogage.simulation.ai.chat.application.QueryContextService;
import com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryContext;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.ChatScenarioResolver;
import com.ssafy.apseogage.simulation.ai.commercialarea.application.CommercialAreaProfileService;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * {@code AI-14} 조립.
 *
 * <p>확인할 것은 세 가지다.
 *
 * <ol>
 *   <li><b>{@code stale} 판정</b> — {@code OQ-026} 이 정한 뜻대로 동작하는가
 *   <li><b>기능 × 사유 매핑</b> — 화면이 안내 문구를 분기할 수 있는가 ({@code FR-AI-017})
 *   <li><b>실패를 감추지 않는가</b> — 빈 기준으로 {@code 200} 을 주지 않는가
 * </ol>
 */
class QueryContextServiceTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	private static final OffsetDateTime TWIN_AS_OF =
			OffsetDateTime.parse("2026-09-02T10:00:00+09:00");
	private static final OffsetDateTime PLAN_CREATED =
			OffsetDateTime.parse("2026-08-19T14:00:00+09:00");

	// ── 조립 ────────────────────────────────────────────────────

	/** 등록된 Tool 을 흉내낸다. Registry 는 "연동됐는가" 의 유일한 판정 근거다. */
	private static ToolRegistry registryWith(ToolCode... codes) {
		List<ReadOnlyTool> tools = java.util.Arrays.stream(codes)
				.map(code -> (ReadOnlyTool) new ReadOnlyTool() {
					@Override
					public ToolCode code() {
						return code;
					}

					@Override
					public Map<String, Object> read(
							AiRequestContext context, Map<String, String> params) {
						return Map.of();
					}
				})
				.toList();
		return new ToolRegistry(tools);
	}

	private static ChatScenarioResolver resolverReturning(ChatScenarioResolver.Resolved value) {
		ChatScenarioResolver mock = Mockito.mock(ChatScenarioResolver.class);
		Mockito.when(mock.resolve(Mockito.anyLong(), Mockito.anyLong(), Mockito.anyString()))
				.thenReturn(Optional.ofNullable(value));
		// resolveDefault 는 스텁하지 않는다 — Mockito 가 Optional.empty() 를 준다.
		// "기본 계획도 없는 사업장" 이 기존 테스트들이 전제하던 상태다.
		return mock;
	}

	/** 화면이 계획을 지목하지 않았을 때 서버가 고를 기준 계획 ({@code S15P21A308-451}). */
	private static ChatScenarioResolver resolverWithDefault(ChatScenarioResolver.Resolved value) {
		ChatScenarioResolver mock = Mockito.mock(ChatScenarioResolver.class);
		Mockito.when(mock.resolve(Mockito.anyLong(), Mockito.anyLong(), Mockito.anyString()))
				.thenReturn(Optional.empty());
		Mockito.when(mock.resolveDefault(Mockito.anyLong(), Mockito.anyLong()))
				.thenReturn(Optional.ofNullable(value));
		return mock;
	}

	private static TwinBasisPort basisReturning(long latest, Long requested) {
		return (userId, businessId, storeId, versionId) ->
				new TwinBasisPort.Basis(latest, TWIN_AS_OF, requested);
	}

	private static QueryContextService service(
			ToolRegistry registry, ChatScenarioResolver scenarios, TwinBasisPort basis) {

		return service(registry, scenarios, basis, true);
	}

	/** @param areaStats 이 사업장의 상권 프로필·자료가 적재돼 있는가 */
	private static QueryContextService service(
			ToolRegistry registry, ChatScenarioResolver scenarios, TwinBasisPort basis,
			boolean areaStats) {

		CommercialAreaProfileService area = Mockito.mock(CommercialAreaProfileService.class);
		Mockito.when(area.hasStats(Mockito.anyLong())).thenReturn(areaStats);
		return new QueryContextService(
				new CapabilityResolver(registry), scenarios, Optional.ofNullable(basis), area);
	}

	private static ChatScenarioResolver.Resolved plan(long versionNo, Long baseTwinVersionId) {
		return new ChatScenarioResolver.Resolved(
				4242L, "scn_winter", "겨울 확장 계획", versionNo, baseTwinVersionId, PLAN_CREATED);
	}

	private static QueryCapability find(QueryContext context, CapabilityCode code) {
		return context.capabilities().stream()
				.filter(c -> c.code() == code)
				.findFirst()
				.orElseThrow(() -> new AssertionError("기능이 응답에 없다: " + code));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("기준 계획 자동 선택 (S15P21A308-451)")
	class DefaultScenario {

		@Test
		@DisplayName("계획을 지정하지 않으면 기준 계획을 대신 집는다")
		void picksDefaultWhenNotNamed() {
			// 시나리오 목록 공개 경로가 없어 화면은 scenarioId 를 알 수 없다.
			// 그래도 계획 질문이 되어야 한다.
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ, ToolCode.SIMULATION_RESULT_READ),
					resolverWithDefault(plan(5L, 900L)),
					basisReturning(14L, 14L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(context.scenario()).isNotNull();
			assertThat(context.basis().scenarioVersion()).isEqualTo(5L);
			assertThat(find(context, CapabilityCode.PLAN_RESULT_READ).status())
					.isEqualTo(CapabilityStatus.AVAILABLE);
		}

		@Test
		@DisplayName("고른 계획의 공개 ID 와 이름을 돌려준다 — 화면이 무엇을 골랐는지 보여야 한다")
		void tellsWhichPlanItPicked() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverWithDefault(plan(5L, 900L)),
					basisReturning(14L, 14L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			// 호출자는 이 ID 를 모른 채 불렀다. 그대로 AI-11 로 넘겨야 하므로 응답에 있어야 한다.
			assertThat(context.scenario().scenarioId()).isEqualTo("scn_winter");
			assertThat(context.scenario().name()).isEqualTo("겨울 확장 계획");
		}

		@Test
		@DisplayName("쓸 만한 계획이 없으면 계획 없이 답한다 — 404 가 아니다")
		void noDefaultIsNotAnError() {
			// 지정한 계획이 없는 것(404)과 다르다. 아직 계획을 안 만든 사용자다.
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverWithDefault(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(context.scenario()).isNull();
			assertThat(context.basis().scenarioVersion()).isNull();
			assertThat(find(context, CapabilityCode.PLAN_RESULT_READ).reasonCode())
					.isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
		}

		@Test
		@DisplayName("계획을 지정하면 기본 선택을 하지 않는다")
		void namedScenarioWins() {
			ChatScenarioResolver resolver = Mockito.mock(ChatScenarioResolver.class);
			Mockito.when(resolver.resolve(Mockito.anyLong(), Mockito.anyLong(), Mockito.anyString()))
					.thenReturn(Optional.of(plan(5L, 900L)));

			service(registryWith(ToolCode.STORE_FINANCIAL_READ), resolver,
					basisReturning(14L, 14L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

			Mockito.verify(resolver, Mockito.never())
					.resolveDefault(Mockito.anyLong(), Mockito.anyLong());
		}
	}

	@Nested
	@DisplayName("stale 판정 (OQ-026)")
	class Stale {

		@Test
		@DisplayName("계획을 지정하지 않으면 false 다 — 기준이 곧 최신이다")
		void falseWithoutScenario() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(context.basis().stale()).isFalse();
			assertThat(context.basis().scenarioVersion()).isNull();
			assertThat(context.scenario()).isNull();
		}

		@Test
		@DisplayName("계획이 최신 Twin 으로 계산됐으면 false 다")
		void falseWhenPlanUsesLatest() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(plan(5L, 900L)),
					basisReturning(14L, 14L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

			assertThat(context.basis().stale()).isFalse();
		}

		@Test
		@DisplayName("계획이 낡은 Twin 으로 계산됐으면 true 다")
		void trueWhenPlanUsesOlder() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(plan(5L, 900L)),
					basisReturning(14L, 12L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

			assertThat(context.basis().stale()).isTrue();
			assertThat(context.basis().twinVersion()).isEqualTo(14L);
			assertThat(context.basis().scenarioVersion()).isEqualTo(5L);
		}

		@Test
		@DisplayName("같은 번호는 false 다 (경계)")
		void falseAtBoundary() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(plan(5L, 900L)),
					basisReturning(14L, 14L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

			assertThat(context.basis().stale()).isFalse();
		}

		@Test
		@DisplayName("계획의 기준 버전을 알 수 없으면 false 다 — 모르는 것을 오래됐다고 단정하지 않는다")
		void falseWhenUnknown() {
			// FIN-I04 가 404 로 requested 를 못 준 경우 (계획이 참조하는 Twin 이 사라졌다).
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(plan(5L, 900L)),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

			assertThat(context.basis().stale()).isFalse();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("기능 × 사유 매핑 (FR-AI-017)")
	class Capabilities {

		@Test
		@DisplayName("Financial 연동됨 → STORE 가 AVAILABLE 이고 사유가 없다")
		void storeAvailable() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			QueryCapability store = find(context, CapabilityCode.STORE_FINANCIAL_READ);
			assertThat(store.status()).isEqualTo(CapabilityStatus.AVAILABLE);
			assertThat(store.reasonCode()).isNull();
			assertThat(store.asOf()).isEqualTo(TWIN_AS_OF);
		}

		@Test
		@DisplayName("Financial 미연동 → CAPABILITY_NOT_INTEGRATED")
		void storeNotIntegrated() {
			QueryContext context = service(
					registryWith(),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			QueryCapability store = find(context, CapabilityCode.STORE_FINANCIAL_READ);
			assertThat(store.status()).isEqualTo(CapabilityStatus.UNAVAILABLE);
			assertThat(store.reasonCode()).isEqualTo(CapabilityReason.CAPABILITY_NOT_INTEGRATED);
			assertThat(store.asOf()).isNull();
		}

		@Test
		@DisplayName("계획 미지정 → PLAN 이 NO_DATA_AVAILABLE (계약 6개 값의 한계, OQ-026)")
		void planWithoutScenario() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			QueryCapability plan = find(context, CapabilityCode.PLAN_RESULT_READ);
			assertThat(plan.status()).isEqualTo(CapabilityStatus.UNAVAILABLE);
			assertThat(plan.reasonCode()).isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
		}

		@Test
		@DisplayName("계획 지정 → PLAN 이 AVAILABLE 이고 asOf 가 계획 버전 생성 시각이다")
		void planWithScenario() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(plan(5L, 14L)),
					basisReturning(14L, 14L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

			QueryCapability plan = find(context, CapabilityCode.PLAN_RESULT_READ);
			assertThat(plan.status()).isEqualTo(CapabilityStatus.AVAILABLE);
			assertThat(plan.asOf()).isEqualTo(PLAN_CREATED);
		}

		@Test
		@DisplayName("외부 상권 Adapter 없음 → CAPABILITY_NOT_INTEGRATED · 토글 비활성")
		void externalNotIntegrated() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			QueryCapability external = find(context, CapabilityCode.COMMERCIAL_AREA_READ);
			assertThat(external.reasonCode())
					.isEqualTo(CapabilityReason.CAPABILITY_NOT_INTEGRATED);
			assertThat(context.externalSourcesAvailable())
					.as("연동이 없으면 토글을 켜 봐야 아무 일도 일어나지 않는다")
					.isFalse();
		}

		@Test
		@DisplayName("외부 상권 Adapter 있음 → 동의 필요 · 토글은 활성화할 수 있다")
		void externalNeedsConsent() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ, ToolCode.COMMERCIAL_AREA_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			QueryCapability external = find(context, CapabilityCode.COMMERCIAL_AREA_READ);
			// AI-14 는 요청 단위 동의를 받지 않는다. 실제 허용은 AI-11 이 전달한다.
			assertThat(external.reasonCode())
					.isEqualTo(CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED);
			assertThat(context.externalSourcesAvailable())
					.as("동의만 하면 쓸 수 있으므로 토글은 켤 수 있어야 한다")
					.isTrue();
		}

		@Test
		@DisplayName("상권 프로필·자료가 없는 사업장 → NO_DATA_AVAILABLE · 토글 비활성 (Spec 2026-09-26 D)")
		void externalWithoutStatsIsNotOffered() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ, ToolCode.COMMERCIAL_AREA_READ),
					resolverReturning(null),
					basisReturning(14L, null),
					false)
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			QueryCapability external = find(context, CapabilityCode.COMMERCIAL_AREA_READ);
			assertThat(external.reasonCode()).isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
			assertThat(context.externalSourcesAvailable())
					.as("허용해도 답할 자료가 없으면 상권 탭을 켜지 않는다")
					.isFalse();
		}

		@Test
		@DisplayName("최근 알림 — Notification 연동이 있으면 AVAILABLE, 없으면 CAPABILITY_NOT_INTEGRATED")
		void alertCapability() {
			QueryContext without = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);
			QueryContext with = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ, ToolCode.ALERT_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(find(without, CapabilityCode.ALERT_READ).reasonCode())
					.isEqualTo(CapabilityReason.CAPABILITY_NOT_INTEGRATED);
			assertThat(find(with, CapabilityCode.ALERT_READ).status())
					.isEqualTo(CapabilityStatus.AVAILABLE);
		}

		@Test
		@DisplayName("세 기능이 모두 응답에 있다 — 비가용도 사유와 함께 보인다")
		void allThreeReported() {
			QueryContext context = service(
					registryWith(),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(context.capabilities())
					.extracting(QueryCapability::code)
					.containsExactlyInAnyOrder(CapabilityCode.values());
			assertThat(context.capabilities())
					.allSatisfy(c -> assertThat(c.usable() || c.reasonCode() != null).isTrue());
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("추천 질문")
	class Suggestions {

		@Test
		@DisplayName("비가용 기능을 유도하는 질문이 없다")
		void onlyFromAvailable() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			// 계획이 없으므로 계획 질문이 나오면 안 된다.
			assertThat(context.suggestedQuestions())
					.isNotEmpty()
					.noneMatch(q -> q.contains("이 계획"));
		}

		@Test
		@DisplayName("계획을 지정하면 계획 질문이 먼저 나온다")
		void planFirst() {
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(plan(5L, 14L)),
					basisReturning(14L, 14L))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

			// 계획 이름을 쓴다 (S15P21A308-455). AI-14 가 계획을 자동으로 고르므로
			// 이름이 없으면 사장님이 어느 계획을 묻는 것인지 모른다.
			assertThat(context.suggestedQuestions().get(0)).contains("겨울 확장 계획");
		}

		@Test
		@DisplayName("내 가게 질문이 실적이 닫힌 달을 명시한다 (S15P21A308-455)")
		void storeQuestionsNameTheClosedMonth() {
			// "지난달" 이 어느 달인지 모호해 모델이 엉뚱한 달로 조회했다.
			// TWIN_AS_OF 가 속한 달은 아직 진행 중이라 그 전 달을 쓴다.
			QueryContext context = service(
					registryWith(ToolCode.STORE_FINANCIAL_READ),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			String expected = java.time.YearMonth.from(TWIN_AS_OF).minusMonths(1).toString();
			assertThat(context.suggestedQuestions()).isNotEmpty();
			assertThat(context.suggestedQuestions()).allMatch(q -> q.contains(expected));
			assertThat(context.suggestedQuestions()).noneMatch(q -> q.contains("지난달"));
		}

		@Test
		@DisplayName("쓸 수 있는 기능이 없으면 추천 질문도 없다")
		void emptyWhenNothingAvailable() {
			QueryContext context = service(
					registryWith(),
					resolverReturning(null),
					basisReturning(14L, null))
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(context.suggestedQuestions()).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("실패를 감추지 않는다")
	class Failures {

		@Test
		@DisplayName("확정 Twin 이 없으면 TWIN_NOT_READY — 빈 기준으로 200 을 주지 않는다")
		void twinNotReady() {
			TwinBasisPort failing = (u, b, s, v) -> {
				throw new TwinBasisPort.TwinNotReadyException("없다");
			};

			assertThatThrownBy(() -> service(
					registryWith(ToolCode.STORE_FINANCIAL_READ), resolverReturning(null), failing)
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.TWIN_NOT_READY);
		}

		@Test
		@DisplayName("Financial 장애면 AI_UNAVAILABLE — 부분 성공이 없다")
		void financialDown() {
			TwinBasisPort failing = (u, b, s, v) -> {
				throw new TwinBasisPort.TwinBasisUnavailableException("타임아웃");
			};

			assertThatThrownBy(() -> service(
					registryWith(ToolCode.STORE_FINANCIAL_READ), resolverReturning(null), failing)
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.AI_UNAVAILABLE);
		}

		@Test
		@DisplayName("Financial 미연동(빈 없음)이면 AI_UNAVAILABLE 이고 기동은 된다")
		void financialNotWired() {
			assertThatThrownBy(() -> service(
					registryWith(), resolverReturning(null), null)
					.describe(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.AI_UNAVAILABLE);
		}

		@Test
		@DisplayName("없거나 남의 계획이면 RESOURCE_NOT_FOUND — Twin 을 조회하기 전에 끊는다")
		void unknownScenario() {
			boolean[] twinCalled = {false};
			TwinBasisPort spy = (u, b, s, v) -> {
				twinCalled[0] = true;
				return new TwinBasisPort.Basis(14L, TWIN_AS_OF, null);
			};

			assertThatThrownBy(() -> service(
					registryWith(ToolCode.STORE_FINANCIAL_READ), resolverReturning(null), spy)
					.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_other"))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

			assertThat(twinCalled[0])
					.as("계획이 없으면 불필요한 왕복을 만들지 않는다")
					.isFalse();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("계획의 내부 PK 를 FIN-I04 에 넘긴다 (OQ-014 변환)")
	void passesBaseTwinVersionId() {
		Long[] seen = {null};
		TwinBasisPort capturing = (u, b, s, versionId) -> {
			seen[0] = versionId;
			return new TwinBasisPort.Basis(14L, TWIN_AS_OF, 12L);
		};

		service(registryWith(ToolCode.STORE_FINANCIAL_READ),
				resolverReturning(plan(5L, 900L)), capturing)
				.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter");

		assertThat(seen[0])
				.as("Simulation 은 PK 만 갖고 있어 번호를 모른다 — Financial 이 변환한다")
				.isEqualTo(900L);
	}

	@Test
	@DisplayName("계획이 없으면 versionId 없이 부른다")
	void noVersionIdWithoutScenario() {
		Long[] seen = {-1L};
		TwinBasisPort capturing = (u, b, s, versionId) -> {
			seen[0] = versionId;
			return new TwinBasisPort.Basis(14L, TWIN_AS_OF, null);
		};

		service(registryWith(ToolCode.STORE_FINANCIAL_READ),
				resolverReturning(null), capturing)
				.describe(USER_ID, BUSINESS_ID, STORE_ID, null);

		assertThat(seen[0]).isNull();
	}
}
