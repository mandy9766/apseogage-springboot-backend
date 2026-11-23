package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.BusinessCommercialProfile;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 허용된 외부 상권 지표를 읽는다 — 서울시 상권분석서비스 사전 적재분.
 *
 * <p><b>런타임에 외부로 호출하지 않는다.</b> 분기 갱신 자료를 질문마다 부를 이유가 없고,
 * 부르면 제공 기관의 응답 시간이 챗봇의 40초 예산 안으로 들어온다. 적재는
 * {@code SeoulCommercialAreaLoader} 가 따로 하고 이 Tool 은 우리 테이블만 읽는다
 * (Spec §핵심 설계 2).
 *
 * <p><b>기준 지역·업종은 {@code params} 에서 오지 않는다.</b> 사업장의 상권 프로필에서
 * 온다 ({@code OQ-054} (1)안). LLM 이 행정동을 고를 수 있으면 남의 동네 자료로 답하게
 * 되고, 그 값이 {@code sources[].region} 으로 사용자에게 근거로 표시된다
 * ({@code FR-AI-016}, {@code NFR-007}, {@code BR-045}).
 *
 * <p>{@code metric} 파라미터는 {@link ToolCode} 가 선언하지만 <b>조회를 분기시키지
 * 않는다.</b> 반환 필드가 몇 개뿐이라 나누면 AI 가 잘못 고른 만큼 답이 비고, 다시
 * 조회할 예산이 없다. 값은 감사 로그용으로만 통과시킨다.
 *
 * <p><b>이 빈은 항상 만들어진다.</b> 외부 주소를 갖지 않으므로
 * {@code StoreFinancialReadTool} 과 달리 설정에 따라 사라질 이유가 없다. 자료가
 * 적재되지 않았으면 빈 {@code Map} 이 나가고 게이트가 {@code NO_DATA_AVAILABLE} 로
 * 바꾼다 — {@code CAPABILITY_NOT_INTEGRATED} 가 아니다. 미연동과 자료 없음은
 * 사용자가 할 수 있는 행동이 다르다.
 */
@Component
public class CommercialAreaReadTool implements ReadOnlyTool {

	private static final Logger log = LoggerFactory.getLogger(CommercialAreaReadTool.class);

	private final JdbcCommercialAreaRepository repository;
	private final Clock clock;

	/**
	 * 자료를 오래됐다고 볼 기준. 기본 3분기다.
	 *
	 * <p>서울시 자료는 분기 갱신인데 공개가 2~3분기 지연된다. 1분기로 잡으면 정상
	 * 자료가 항상 {@code STALE} 이 되어 경고가 의미를 잃는다.
	 */
	private final int staleAfterQuarters;

	public CommercialAreaReadTool(
			JdbcCommercialAreaRepository repository,
			Clock clock,
			@Value("${apseogage.commercial-area.stale-after-quarters:3}") int staleAfterQuarters) {
		this.repository = repository;
		this.clock = clock;
		this.staleAfterQuarters = staleAfterQuarters;
	}

	@Override
	public ToolCode code() {
		return ToolCode.COMMERCIAL_AREA_READ;
	}

	/**
	 * 사업장의 기준 행정동 × 업종의 최신 분기 상권 지표를 읽는다.
	 *
	 * @return 조회 결과. 프로필 미설정·자료 없음·서울 밖이면 <b>빈 Map</b> —
	 *         게이트가 {@code NO_DATA_AVAILABLE} 경고로 바꾼다. 예외를 던지면
	 *         사용자에게 장애로 보이는데, 서울 밖에서 장사하는 것은 장애가 아니다
	 */
	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		Optional<BusinessCommercialProfile> profile = repository.findProfile(context.businessId());
		if (profile.isEmpty()) {
			// 이 사업장은 아직 비교 기준을 고르지 않았다. 추정해 채우지 않는다 (BR-045).
			log.debug("상권 프로필이 없다. 외부 상권 조회를 건너뛴다");
			return Map.of();
		}

		BusinessCommercialProfile p = profile.get();
		Optional<CommercialAreaStat> found =
				repository.findLatest(p.adminDongCode(), p.serviceIndustryCode());
		if (found.isEmpty()) {
			log.debug("기준 행정동·업종의 상권 자료가 없다");
			return Map.of();
		}

		return payload(found.get());
	}

	/**
	 * 적재된 자료가 오래됐으면 {@code DATA_STALE} 을 함께 보낸다.
	 *
	 * <p>조회 자체는 성공이다 — 2분기 전 자료도 "우리 동네 평균" 을 말할 수는 있다.
	 * 다만 사용자가 그것을 지금 값으로 오해하면 안 된다 ({@code FR-AI-018}).
	 */
	@Override
	public Optional<CapabilityReason> warningFor(Map<String, Object> payload) {
		return "STALE".equals(payload.get("freshness"))
				? Optional.of(CapabilityReason.DATA_STALE)
				: Optional.empty();
	}

	/**
	 * Safe Context 로 옮긴다.
	 *
	 * <p>담기는 값은 전부 <b>이미 집계된 지역 통계</b>다 — 개별 점포·개인 정보가 아니다
	 * ({@code NFR-034}). 주소 원문은 저장하지도 않았다.
	 */
	private Map<String, Object> payload(CommercialAreaStat stat) {
		OffsetDateTime retrievedAt = OffsetDateTime.now(clock);
		YearQuarter quarter = stat.baseYearQuarter();

		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("adminDongCode", stat.adminDongCode());
		payload.put("adminDongName", stat.adminDongName());
		payload.put("serviceIndustryCode", stat.serviceIndustryCode());
		payload.put("serviceIndustryName", stat.serviceIndustryName());
		payload.put("baseYearQuarter", quarter.code());
		payload.put("periodFrom", quarter.periodFrom().toString());
		payload.put("periodTo", quarter.periodTo().toString());
		payload.put("totalSalesAmount", stat.totalSalesAmount());
		payload.put("totalSalesCount", stat.totalSalesCount());
		// null 을 0 으로 바꾸지 않는다. "점포수 자료가 없다" 와 "점포가 0개다" 는 다르고,
		// 후자로 읽히면 평균이 계산 불가가 아니라 무한대가 된다.
		payload.put("storeCount", stat.storeCount());
		// 평균은 여기서 확정한다 — 이 값이 metrics 로 올라가고 AI 는 그것만 인용할 수 있다.
		payload.put("averageMonthlySales", stat.averageMonthlySales());
		payload.put("storeCountQuarterMismatch", stat.hasQuarterMismatch());

		payload.put("provider", stat.dataset().provider());
		payload.put("dataset", stat.dataset().name());
		payload.put("datasetUrl", stat.dataset().url());
		payload.put("sourceUpdatedAt", stat.sourceUpdatedAt());
		payload.put("retrievedAt", retrievedAt);
		payload.put("freshness", stale(quarter) ? "STALE" : "CURRENT");

		return payload;
	}

	/**
	 * 자료가 기준보다 오래됐는가.
	 *
	 * <p>{@code CapabilityGate.degradedReason} 과 경로가 다르다. 그쪽은
	 * {@code CapabilityStatus.DEGRADED} 를 전제하는데, 여기서는 <b>자료 자체의 나이</b>를
	 * Tool 이 판정한다 — 조회 전에는 어느 분기 자료가 나올지 알 수 없기 때문이다
	 * (Spec §핵심 설계 7).
	 */
	private boolean stale(YearQuarter baseQuarter) {
		YearQuarter current = YearQuarter.of(LocalDate.now(clock));
		return baseQuarter.quartersUntil(current) >= staleAfterQuarters;
	}
}
