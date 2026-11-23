package com.ssafy.apseogage.simulation.ai.commercialarea.application;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.BusinessCommercialProfile;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사업장의 상권 비교 기준 설정·조회 ({@code OQ-054} (1)안).
 *
 * <p><b>AI 는 이 경로를 쓸 수 없다.</b> {@code ToolCode} 에 쓰기 Tool 이 없고, 여기는
 * Internal REST 로만 닿는다. AI 가 프로필을 바꿀 수 있으면 자기가 비교 대상을 고르게
 * 된다 ({@code FR-AI-020}).
 */
@Service
public class CommercialAreaProfileService {

	private final JdbcCommercialAreaRepository repository;
	private final Clock clock;

	public CommercialAreaProfileService(JdbcCommercialAreaRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	public Optional<BusinessCommercialProfile> find(long businessId) {
		return repository.findProfile(businessId);
	}

	/**
	 * 이 사업장이 비교할 상권 자료를 <b>실제로</b> 갖고 있는가 (Spec 2026-09-26 D).
	 *
	 * <p>프로필이 있어도 그 행정동·업종의 자료가 적재되지 않았으면 없다 — Tool 이 읽을
	 * 행과 같은 조건으로 본다. 화면이 이 판정으로 상권 탭을 켜므로, 자료 없이 켜지면
	 * 누를 때마다 "자료 없음" 이 돌아온다.
	 */
	public boolean hasStats(long businessId) {
		return repository.findProfile(businessId)
				.flatMap(p -> repository.findLatest(p.adminDongCode(), p.serviceIndustryCode()))
				.isPresent();
	}

	/**
	 * 기준 지역·업종을 설정한다. 같은 사업장에 여러 번 해도 행은 하나다.
	 *
	 * <p><b>참조 테이블에 없는 코드는 거절한다.</b> 넣어 두면 조회가 영구히 0건이고
	 * 사용자는 이유를 알 수 없다 — "자료가 없다" 로만 보인다. 서울 밖 행정동도 여기서
	 * 걸리며, 그건 오류가 맞다: 설정하는 시점에는 사용자가 값을 고치면 되기 때문이다
	 * (조회 시점의 서울 밖은 오류가 아니다 — Spec §예외 상황).
	 *
	 * @throws BusinessException {@code VALIDATION_ERROR} — 실재하지 않는 코드 조합
	 */
	@Transactional
	public BusinessCommercialProfile confirm(
			long businessId, long userId, String adminDongCode, String serviceIndustryCode) {

		String dong = trimmed(adminDongCode);
		String industry = trimmed(serviceIndustryCode);

		if (!repository.existsCode(dong, industry)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"해당 지역·업종의 상권 자료가 없습니다. 목록에 있는 값으로 선택해 주세요.");
		}

		OffsetDateTime now = OffsetDateTime.now(clock);
		BusinessCommercialProfile profile =
				new BusinessCommercialProfile(businessId, dong, industry, userId, now);
		repository.upsertProfile(profile, now);
		return profile;
	}

	private static String trimmed(String value) {
		if (value == null || value.isBlank()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "지역·업종 코드가 필요합니다.");
		}
		return value.trim();
	}
}
