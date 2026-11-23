package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.error.ErrorResponse;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.application.AccountVerificationConfirmService;
import com.ssafy.apseogage.financial.datasource.application.AccountVerificationStartService;
import com.ssafy.apseogage.financial.datasource.application.VerificationConfirmView;
import com.ssafy.apseogage.financial.datasource.application.VerificationStartView;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 계좌 소유 확인 API — {@code DS-07} 시작 · {@code DS-08} 검증.
 *
 * <h2>{@code /internal} 아래에 두는 이유</h2>
 * {@link DataSourceController} 와 같다. 공개 경로
 * {@code /api/v1/businesses/{businessId}/bank-account-verifications} 는 Gateway 가 받아
 * 인증·Ownership 을 판정하고 이 경로로 넘긴다.
 *
 * > [!IMPORTANT]
 * > <b>Gateway 프록시가 아직 없다</b> ({@code OI-025}). 이 티켓도 {@code /internal} 까지만
 * > 만들므로 {@code ds.md} 가 정의한 공개 경로는 지금 어디에도 없다.
 *
 * <h2>왜 {@link DataSourceController} 에 합치지 않았나</h2>
 * 자원이 다르다 — 그쪽은 {@code data-sources} 이고 여기는
 * {@code bank-account-verifications} 다. 계약도 두 절로 나뉘어 있고, 무엇보다
 * <b>이 컨트롤러의 두 엔드포인트만 실제 1원 입금을 만든다.</b> 파일을 나눠 두면
 * 리뷰에서 그 경로가 눈에 띈다.
 *
 * <h2>상태 코드는 여기서 만들지 않는다</h2>
 * {@code 409}·{@code 410}·{@code 422}·{@code 429} 는 모두 도메인·application 이 던진
 * {@link BusinessException} 을 {@code GlobalExceptionHandler} 가 옮긴 것이다.
 * 컨트롤러가 정하는 것은 <b>성공 경로의 {@code 201} / {@code 200} 갈림 하나</b>뿐이다.
 */
@RestController
public class BankAccountVerificationController {

	/** DS-07 이 요구하는 멱등 키 헤더. 누락 검사는 공통 핸들러가 한다 (규약 §7·§8). */
	private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	/**
	 * {@code Location} 은 <b>{@code /internal} 을 포함한 실제 경로</b>여야 한다.
	 *
	 * <p>접두사를 빼면 클라이언트가 그 값에 {@code /verify} 를 붙여 DS-08 을 부를 때
	 * 존재하지 않는 경로로 간다. {@link DataSourceController} 의 DS-02 도 같은 규칙이다.
	 */
	private static final String BASE_PATH = ApiPaths.INTERNAL + "/bank-account-verifications";

	private final AccountVerificationStartService startService;
    private final ProviderIdentityContext providerIdentity;
	private final AccountVerificationConfirmService confirmService;

	public BankAccountVerificationController(ProviderIdentityContext providerIdentity, AccountVerificationStartService startService,
			AccountVerificationConfirmService confirmService) {

		this.startService = startService;
        this.providerIdentity = providerIdentity;
		this.confirmService = confirmService;
	}

	// ── DS-07 ───────────────────────────────────────────────────

	/**
	 * 소유 확인 시작. 새로 만들면 {@code 201}, 기존 것을 돌려주면 {@code 200}.
	 *
	 * <h2>{@code Location} 은 두 경우 모두 붙인다</h2>
	 * 계약이 {@code 201} 에 대해 "생성된 확인 리소스의 canonical URI" 를 요구하고,
	 * 복원에 대해서도 <b>"기존 리소스와 {@code Location} 을 {@code 200} 으로 반환한다"</b>
	 * 고 명시한다. 그래서 상태 코드만 갈리고 헤더는 같다 — 클라이언트는 둘 다
	 * "{@code Location} + {@code /verify}" 로 DS-08 을 부르면 된다.
	 *
	 * <p>MVP 에 확인 리소스의 별도 {@code GET} 이 없어서 이 {@code Location} 은
	 * <b>조회되는 경로가 아니다.</b> DS-02 의 {@code Location} 과 다른 점이라 테스트도
	 * 다르다 — 그쪽은 실제로 GET 해 보고, 여기는 경로 모양만 확인한다.
	 */
	@PostMapping(BASE_PATH)
	public ResponseEntity<VerificationStartResponse> start(InternalContext context, @RequestHeader(value="X-Business-Public-Id",required=false) String publicBusinessId,
			@RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
			@Valid @RequestBody StartVerificationRequest request) {

		providerIdentity.bind(context, publicBusinessId, request.provider() == com.ssafy.apseogage.financial.integration.domain.ProviderCode.SSAFY_FINANCE);
		rejectFileAdapter(request.adapterMode());

		VerificationStartView view = startService.start(
				new AccountVerificationStartService.StartCommand(
						context.businessId(),
						context.userId(),
						context.storeId(),
						request.provider(),
						request.adapterMode().name(),
						request.accountId(),
						idempotencyKey));

		return ResponseEntity
				.status(view.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.location(URI.create(BASE_PATH + "/" + view.verificationId()))
				.body(VerificationStartResponse.of(view));
	}

	// ── DS-08 ───────────────────────────────────────────────────

	/**
	 * 인증값 검증. 성공하면 {@code 200}, 이미 성공한 검증의 재요청도 {@code 200}.
	 *
	 * <p>{@code verificationId} 형식이 틀리면 {@code 400} 이다 — "없는 자원" 이 아니라
	 * "잘못된 요청" 이므로 DB 까지 가기 전에 막는다.
	 */
	@PostMapping(BASE_PATH + "/{verificationId}/verify")
	public VerificationConfirmResponse verify(InternalContext context, @RequestHeader(value="X-Business-Public-Id",required=false) String publicBusinessId,
			@PathVariable String verificationId,
			@Valid @RequestBody VerifyRequest request) {

		providerIdentity.bind(context, publicBusinessId, false);
		VerificationConfirmView view = confirmService.confirm(
				new AccountVerificationConfirmService.ConfirmCommand(
						context.businessId(),
						context.userId(),
						parse(verificationId),
						request.verificationCode()));

		return VerificationConfirmResponse.of(view);
	}

	// ── 공통 ────────────────────────────────────────────────────

	/**
	 * {@code FILE} 은 계좌 소유 확인에 없다.
	 *
	 * <p>정산 파일 소스는 1원 인증을 하지 않는다. {@link DataSourceController} 가 DS-02·04
	 * 에 거는 것과 같은 검사이며, 같은 이유로 {@code 400} 이다.
	 */
	private static void rejectFileAdapter(AdapterExposure adapterMode) {
		if (adapterMode == AdapterExposure.FILE) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					List.of(ErrorResponse.FieldError.of("adapterMode", "REAL 또는 MOCK 이어야 합니다.")));
		}
	}

	private static String parse(String verificationId) {
		return PublicId.parse(PublicId.Prefix.ACCOUNT_VERIFICATION, verificationId).value();
	}
}
