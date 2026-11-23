package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.QueryBasis;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryContext;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.ChatScenarioResolver;
import com.ssafy.apseogage.simulation.ai.commercialarea.application.CommercialAreaProfileService;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * {@code AI-14} — 질문을 보내기 전에 <b>무엇을 물어볼 수 있고 어느 시점인지</b> 조립한다.
 *
 * <pre>
 * 요청 ─→ [계획 확인]  simulation 스키마 (자기 소유)
 *           │           존재·권한·최신 버전·base_twin_version_id
 *           ↓
 *        [FIN-I04]    financial 스키마 (소유자만 읽는다)
 *           │           최신 version_no · as_of_at · 요청 버전의 번호
 *           ↓
 *        [기능 판정] ─→ [추천 질문] ─→ QueryContext
 * </pre>
 *
 * <p><b>서버 상태를 만들지 않는다.</b> {@code SELECT} 만 하고 {@code INSERT}·
 * {@code UPDATE} 가 없다. 멱등성 키도 쓰지 않는다 — 만들 레코드가 없으므로 중복될 것이
 * 없다 ({@code FR-AI-021}, {@code BR-044}).
 *
 * <p><b>부분 성공이 없다.</b> {@code AI-11} 은 조회 하나가 실패해도 나머지로 답하지만,
 * 여기서 기준 버전을 못 만들면 화면이 질문을 보낼 수 없다 — {@code AI-11} 이
 * {@code expectedBasis.twinVersion} 을 필수로 받기 때문이다 ({@code OQ-020}).
 */
@Service
public class QueryContextService {

	private static final Logger log = LoggerFactory.getLogger(QueryContextService.class);

	private final CapabilityResolver capabilityResolver;
	private final ChatScenarioResolver scenarioResolver;
	private final TwinBasisPort twinBasis;
	private final CommercialAreaProfileService commercialArea;

	public QueryContextService(
			CapabilityResolver capabilityResolver,
			ChatScenarioResolver scenarioResolver,
			Optional<TwinBasisPort> twinBasis,
			CommercialAreaProfileService commercialArea) {

		// Optional 로 받는다. Financial 주소가 없으면 빈이 없다 — 그때는 기준 버전을
		// 만들 수 없으므로 503 이다. 기동 자체는 되어야 한다 (다른 API 가 살아 있다).
		this.capabilityResolver = capabilityResolver;
		this.scenarioResolver = scenarioResolver;
		this.twinBasis = twinBasis.orElse(null);
		this.commercialArea = commercialArea;
	}

	/**
	 * 질의 가능 범위를 조회한다.
	 *
	 * @param scenarioPublicId 기준 계획의 공개 ID. {@code null} 이면 이 사업장의 기준
	 *                         계획({@code ACTIVE}, 없으면 최근 {@code SAVED})을 대신 쓴다
	 * @throws BusinessException {@code RESOURCE_NOT_FOUND}(계획 없음·타 사업장) ·
	 *                           {@code TWIN_NOT_READY}(확정 Twin 없음) ·
	 *                           {@code AI_UNAVAILABLE}(Financial 미연동·장애)
	 */
	public QueryContext describe(
			long userId, long businessId, long storeId, String scenarioPublicId) {

		// 1. 계획을 지정했으면 먼저 확인한다. 없거나 남의 것이면 404 다 —
		//    Twin 을 조회하기 전에 끊어 불필요한 왕복을 만들지 않는다.
		//
		//    지정하지 않았으면 기준 계획(ACTIVE, 없으면 최근 SAVED)을 대신 집는다
		//    (S15P21A308-451). 지정한 계획이 404 인 것과 달리, 기본 계획이 없는 것은
		//    오류가 아니다 — 계획 없이 가게 데이터만으로 답한다.
		ChatScenarioResolver.Resolved scenario;
		if (scenarioPublicId != null && !scenarioPublicId.isBlank()) {
			scenario = scenarioResolver.resolve(businessId, storeId, scenarioPublicId)
					// 없는 계획인지 남의 계획인지 구분해 알려주지 않는다 (공통규약 §13.4).
					.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		} else {
			scenario = scenarioResolver.resolveDefault(businessId, storeId).orElse(null);
		}

		// 2. 기준 Twin. 이것이 없으면 답할 것이 없다.
		if (twinBasis == null) {
			log.info("Financial 미연동으로 기준 버전을 만들 수 없다");
			throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
		}

		TwinBasisPort.Basis fetched;
		try {
			fetched = twinBasis.fetch(userId, businessId, storeId,
					scenario == null ? null : scenario.baseTwinVersionId());
		} catch (TwinBasisPort.TwinNotReadyException e) {
			// 확정 Twin 이 없다. 빈 basis 로 200 을 주지 않는다 — 화면이 그것을
			// AI-11 에 넘기면 근거 없는 버전으로 답변이 만들어진다.
			throw new BusinessException(ErrorCode.TWIN_NOT_READY);
		} catch (TwinBasisPort.TwinBasisUnavailableException e) {
			log.info("Twin 기준 조회 실패. cause={}", e.getClass().getSimpleName());
			throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
		}

		QueryBasis basis = scenario == null
				? QueryBasis.ofLatestTwin(fetched.twinVersion(), fetched.asOf())
				: QueryBasis.ofScenario(
						fetched.twinVersion(), fetched.asOf(),
						scenario.versionNo(), fetched.requestedVersion());

		// 3. 기능 판정. AI-14 는 요청 단위 외부 자료 동의를 받지 않는다 —
		//    실제 허용은 AI-11 의 allowExternalSources 로 전달된다 (FR-AI-017).
		List<QueryCapability> capabilities = withoutEmptyCommercialArea(businessId,
				capabilityResolver.describe(
						scenario != null,
						false,
						fetched.asOf(),
						scenario == null ? null : scenario.createdAt()));

		QueryContext context = new QueryContext(
				scenario == null
						? null
						// 기본 선택이면 호출자가 모르는 ID 다. 조회한 값을 그대로 싣는다.
						: new QueryContext.Scenario(scenario.publicId(), scenario.name()),
				basis,
				capabilities,
				// 추천 질문을 실적이 닫힌 달과 고른 계획에 맞춘다 (S15P21A308-455).
				SuggestedQuestions.of(capabilities, fetched.asOf(),
						scenario == null ? null : scenario.name()));

		// 값은 남기지 않는다. 개수와 판정만 남긴다 (NFR-034).
		log.debug("질의 범위 조립 완료. available={} stale={} suggestions={}",
				capabilities.stream().filter(QueryCapability::usable).count(),
				basis.stale(),
				context.suggestedQuestions().size());

		return context;
	}

	/**
	 * 상권 자료가 없는 사업장에는 상권 기능을 "자료 없음" 으로 알린다 (Spec 2026-09-26 D).
	 *
	 * <p>판정기는 사업장을 모르므로 동의만 보고 {@code EXTERNAL_SOURCE_CONSENT_REQUIRED} 를
	 * 준다. 그대로 두면 화면이 "허용하면 쓸 수 있다" 로 읽고 상권 탭을 켠다 — 그런데 이
	 * 사업장은 프로필이 없거나 그 동네 자료가 적재되지 않아 허용해도 답이 없다.
	 * 동의로 풀 수 없는 사유이므로 동의보다 앞선다.
	 */
	private List<QueryCapability> withoutEmptyCommercialArea(
			long businessId, List<QueryCapability> capabilities) {

		boolean offered = capabilities.stream().anyMatch(c ->
				c.code() == CapabilityCode.COMMERCIAL_AREA_READ
						&& c.reasonCode() == CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED);
		if (!offered || commercialArea.hasStats(businessId)) {
			return capabilities;
		}
		return capabilities.stream()
				.map(c -> c.code() == CapabilityCode.COMMERCIAL_AREA_READ
						? QueryCapability.unavailable(
								CapabilityCode.COMMERCIAL_AREA_READ, CapabilityReason.NO_DATA_AVAILABLE)
						: c)
				.toList();
	}
}
