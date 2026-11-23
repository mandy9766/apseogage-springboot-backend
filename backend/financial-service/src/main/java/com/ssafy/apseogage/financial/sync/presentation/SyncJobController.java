package com.ssafy.apseogage.financial.sync.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.sync.application.SyncJobIntake;
import com.ssafy.apseogage.financial.sync.application.SyncJobStatusService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * SYNC-01 접수와 수집 Job 상태 조회.
 *
 * <h2>내부 경로다</h2>
 * 공개 경로 {@code /api/v1/businesses/{businessId}/sync-jobs} 는 Gateway 가 받아 인증·Ownership 을
 * 판정하고 이 경로로 넘긴다. Nginx 는 {@code /internal/} 을 외부로 라우팅하지 않는다
 * (공통규약 §13.1). 기존 컨트롤러들과 같은 형태다.
 *
 * <p><b>Gateway 프록시가 아직 없다</b> — {@code OI-025}. 이 티켓도 {@code /internal} 까지만 만든다.
 *
 * <h2>범위는 헤더가 정본이다</h2>
 * {@code businessId} 를 경로에도 본문에도 두지 않는다 ({@code OQ-013}).
 * 본문에서 받으면 클라이언트가 남의 사업장을 지정할 수 있고, 1~4단계가 DB 조건절까지
 * 끌고 내려간 격리가 <b>제일 바깥에서 뚫린다.</b>
 * {@link InternalContext} 는 필수 헤더가 없으면 {@code 401} 로 거절한다 (fail-closed).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL)
public class SyncJobController {

	/**
	 * SYNC-01 이 필수로 요구하는 멱등 키 헤더.
	 *
	 * <p>누락 검사를 여기서 하지 않는다. {@code GlobalExceptionHandler} 가
	 * {@code MissingRequestHeaderException} 을 {@code 400 VALIDATION_ERROR} 로 바꾸고
	 * {@code details[0].field} 에 헤더 이름을 넣는다 (공통규약 §7·§8).
	 */
	private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	private final SyncJobIntake intake;
	private final SyncJobStatusService status;

	public SyncJobController(SyncJobIntake intake, SyncJobStatusService status) {
		this.intake = intake;
		this.status = status;
	}

	/**
	 * 동기화 실행 접수 — {@code 202} + {@code Location}, 같은 키 재요청은 {@code 200}.
	 *
	 * <h2>{@code Location} 은 내부 경로를 가리킨다</h2>
	 * {@code sync.md} 는 {@code Location} 을 공개 JOB-01 경로
	 * ({@code /api/v1/businesses/{businessId}/jobs/{jobId}})로 정의하지만, <b>여기서는
	 * 이 서비스에서 실제로 조회되는 경로</b>를 낸다. DS-02 가 같은 규칙을 따르고
	 * ({@code DataSourceController}), 그쪽 테스트는 Location 을 실제로 GET 해본다.
	 *
	 * <p>공개 경로로의 변환은 Gateway 몫이다. 여기서 공개 경로를 내면 <b>지금 아무 데도 없는
	 * 주소</b>를 헤더에 박는 셈이고 ({@code OI-025}·JOB-01 미구현), 헤더만 맞고 그 경로가
	 * {@code 404} 인 것은 계약을 지킨 게 아니다.
	 *
	 * <h2>오류</h2>
	 * 판정은 전부 아래 계층이 하고 {@code GlobalExceptionHandler} 가 응답을 만든다 —
	 * {@code 409 SYNC_ALREADY_RUNNING} · {@code 409 IDEMPOTENCY_KEY_REUSED} ·
	 * {@code 422 NO_CONNECTED_DATA_SOURCE} · {@code 404 DATA_SOURCE_NOT_FOUND}.
	 * 컨트롤러가 다시 판정하지 않는다.
	 */
	@PostMapping("/sync-jobs")
	public ResponseEntity<SyncJobAcceptedResponse> accept(InternalContext context,
			@RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
			@Valid @RequestBody SyncJobRequest request,
			HttpServletRequest httpRequest) {

		String requestId = (String) httpRequest.getAttribute(RequestIdFilter.ATTRIBUTE);
		SyncJobIntake.IntakeResult result = intake.accept(new SyncJobIntake.IntakeCommand(
				context.businessId(),
				request.syncType(),
				request.dataSourceIds(),
				idempotencyKey,
				requestId));

		SyncJobAcceptedResponse body = SyncJobAcceptedResponse.of(result, requestId);
		URI location = URI.create(ApiPaths.INTERNAL + "/sync-jobs/" + result.jobId());

		// 같은 키 재요청은 새 자원을 만들지 않았으므로 200 이다 (sync.md §3).
		return result.reused()
				? ResponseEntity.ok().location(location).body(body)
				: ResponseEntity.accepted().location(location).body(body);
	}

	/**
	 * 수집 Job 상태 — 형제 전체를 합친 결과.
	 *
	 * <p><b>대표 {@code jobId} 를 요구하지 않는다.</b> Outbox payload 가 형제 {@code jobIds} 를
	 * 전부 싣기 때문에 구독자가 비대표 id 로 물어볼 수 있다. 어느 형제로 들어와도 같은 집합이다.
	 *
	 * <p>없는 id 와 타 사업장 Job 은 둘 다 {@code 404} 다 — {@code 403} 을 내면 그 ID 가
	 * 존재한다는 것을 알려주는 셈이다 (NFR-007).
	 */
	@GetMapping("/sync-jobs/{jobId}")
	public SyncJobStatusResponse find(InternalContext context, @PathVariable String jobId) {
		return SyncJobStatusResponse.of(status.find(context.businessId(), jobId));
	}
}
