package com.ssafy.apseogage.simulation.ai.commercialarea.presentation;

import com.ssafy.apseogage.simulation.ai.commercialarea.application.CommercialAreaProfileService;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.BusinessCommercialProfile;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 사업장의 상권 비교 기준 설정·조회 (Spec §핵심 설계 1, {@code OQ-054} (1)안).
 *
 * <p><b>공개 API 가 아니다.</b> {@code /internal/**} 은 Nginx 가 외부로 라우팅하지 않는다
 * ({@code .claude/harness/architecture-rules.md}). 사용자가 화면에서 이 값을 고르려면
 * 공개 API ID 발급 + Gateway 라우팅 + {@code FE-024} 화면이 필요하고, 그건 이 작업의
 * 범위 밖이다 — 그 전까지는 운영자가 이 경로로 설정한다.
 *
 * <p><b>{@code @Profile("api")}</b> — worker 전용 프로세스가 두 번째 진입점이 되지 않게 한다.
 */
@RestController
@Profile("api")
@Validated
@RequestMapping("/internal/businesses/{businessId}/commercial-profile")
@Tag(name = "Commercial Area (내부)", description = """
		AI-11 외부 상권 근거의 기준 지역·업종. 사용자가 확인한 값만 저장하며 추정하지 않는다 (BR-045).
		Spec 정본: docs/specs/2026-09-16-commercial-area-external-source.md""")
public class InternalCommercialAreaController {

	private final CommercialAreaProfileService service;

	public InternalCommercialAreaController(CommercialAreaProfileService service) {
		this.service = service;
	}

	@Operation(summary = "상권 비교 기준 조회",
			description = "설정되지 않았으면 204 다. 404 가 아닌 이유는 사업장은 존재하고 "
					+ "설정만 없기 때문이다 — 404 면 사업장 자체가 없는 것으로 읽힌다.")
	@GetMapping
	public ResponseEntity<ProfileResponse> get(
			@PathVariable long businessId, InternalContext context) {

		requireSameBusiness(businessId, context);
		return service.find(businessId)
				.map(p -> ResponseEntity.ok(ProfileResponse.from(p)))
				.orElseGet(() -> ResponseEntity.noContent().build());
	}

	@Operation(summary = "상권 비교 기준 설정",
			description = "행정동코드와 서울시 서비스업종코드를 사용자가 확인한 값으로 고정한다. "
					+ "참조 자료에 없는 조합은 400 이다 — 넣어 두면 조회가 영구히 0건이고 "
					+ "사용자는 이유를 알 수 없다.")
	@PutMapping
	public ProfileResponse put(
			@PathVariable long businessId,
			@RequestBody ProfileRequest request,
			InternalContext context) {

		requireSameBusiness(businessId, context);
		return ProfileResponse.from(service.confirm(
				businessId, context.userId(),
				request.adminDongCode(), request.serviceIndustryCode()));
	}

	/**
	 * 경로의 사업장과 헤더의 사업장이 같아야 한다.
	 *
	 * <p>조용히 헤더를 따르지 않는다 — 어느 사업장을 고치려 했는지가 모호해지고,
	 * 로그에는 헤더 쪽만 남아 사후에 구분할 수 없다. {@code 403} 이 아니라
	 * {@code 404} 인 이유는 존재 여부를 흘리지 않기 위해서다 (공통규약 §7).
	 */
	private static void requireSameBusiness(long pathBusinessId, InternalContext context) {
		if (context.businessId() != pathBusinessId) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
	}

	/**
	 * @param adminDongCode       행정안전부 주민등록 행정기관코드 (서울시 자료의 {@code ADSTRD_CD})
	 * @param serviceIndustryCode 서울시 서비스업종코드 ({@code SVC_INDUTY_CD}, 예 {@code CS100001})
	 */
	public record ProfileRequest(
			@NotBlank @Size(max = 20) String adminDongCode,
			@NotBlank @Size(max = 20) String serviceIndustryCode) {
	}

	public record ProfileResponse(
			String adminDongCode,
			String serviceIndustryCode,
			OffsetDateTime confirmedAt) {

		static ProfileResponse from(BusinessCommercialProfile p) {
			// confirmedByUserId 를 내보내지 않는다. 호출자가 Gateway 뿐이고 화면에 쓸 값이
			// 아니며, 사용자 식별자는 필요 없는 곳에 보내지 않는다 (NFR-034).
			return new ProfileResponse(
					p.adminDongCode(), p.serviceIndustryCode(), p.confirmedAt());
		}
	}
}
