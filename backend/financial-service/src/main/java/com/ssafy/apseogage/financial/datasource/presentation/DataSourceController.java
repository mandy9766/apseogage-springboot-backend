package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.error.ErrorResponse;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.application.DataSourceConnectService;
import com.ssafy.apseogage.financial.datasource.application.DataSourceDisconnectService;
import com.ssafy.apseogage.financial.datasource.application.DataSourceQueryService;
import com.ssafy.apseogage.financial.datasource.application.DataSourceReconnectService;
import com.ssafy.apseogage.financial.datasource.application.DataSourceView;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceDisplayName;
import com.ssafy.apseogage.financial.datasource.domain.SourceNaming;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 데이터 소스 API — {@code DS-01} ~ {@code DS-06}.
 *
 * <h2>{@code /internal} 아래에 두는 이유</h2>
 * 도메인 서비스는 외부 진입점이 아니다. 공개 경로
 * {@code /api/v1/businesses/{businessId}/data-sources} 는 Gateway 가 받아 인증·Ownership 을
 * 판정하고 이 경로로 넘긴다. Nginx 는 {@code /internal/} 을 외부로 라우팅하지 않고 내부
 * 서비스는 공개 포트를 갖지 않는다 (공통규약 §13.1). 기존 컨트롤러 3개도 같은 형태다.
 *
 * > [!IMPORTANT]
 * > <b>Gateway 프록시가 아직 없다.</b> 이 티켓은 {@code /internal} 까지만 만들었으므로
 * > {@code ds.md} 가 정의한 공개 경로는 지금 어디에도 없다. 별도 티켓이 필요하다
 * > (open-issues {@code OI-025}).
 *
 * <h2>범위는 헤더가 정본이다</h2>
 * 공개 경로에 있는 {@code businessId} 가 여기 없는 것은 의도다 ({@code OQ-013}).
 * 경로에 두면 출처가 둘이 되고, 둘이 어긋날 때 무엇을 믿을지가 또 하나의 규약이 된다.
 * {@link InternalContext} 는 필수 헤더가 없으면 {@code 401} 로 거절한다 (fail-closed).
 *
 * <p><b>{@code BUSINESS_NOT_FOUND} 를 내지 않는다.</b> Financial 은 {@code core.business} 를
 * 읽지 않아 "사업장이 없다" 를 판정할 수단이 없다. 헤더가 온 시점에 존재는 이미 확인된
 * 것이고, 소스 0건은 정상 신규 사업장이므로 {@code 200} 빈 배열이다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL)
public class DataSourceController {

	/**
	 * DS-02·DS-04 가 요구하는 멱등 키 헤더.
	 *
	 * <p>누락 검사를 여기서 하지 않는다. {@code GlobalExceptionHandler} 가
	 * {@code MissingRequestHeaderException} 을 {@code 400 VALIDATION_ERROR} 로 바꾸고
	 * {@code details[0].field} 에 헤더 이름을 넣는다 (공통규약 §7·§8).
	 */
	private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	private final DataSourceQueryService queryService;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.ssafy.apseogage.financial.integration.domain.BusinessDemoPort demo;
    private final ProviderIdentityContext providerIdentity;
	private final DataSourceConnectService connectService;
	private final DataSourceReconnectService reconnectService;
	private final DataSourceDisconnectService disconnectService;

	public DataSourceController(ProviderIdentityContext providerIdentity, DataSourceQueryService queryService,
			DataSourceConnectService connectService,
			DataSourceReconnectService reconnectService,
			DataSourceDisconnectService disconnectService) {

		this.queryService = queryService;
        this.providerIdentity = providerIdentity;
		this.connectService = connectService;
		this.reconnectService = reconnectService;
		this.disconnectService = disconnectService;
	}

	// ── DS-01 ───────────────────────────────────────────────────

	/**
	 * 데이터 소스 목록.
	 *
	 * <p><b>일부 소스가 실패해도 {@code 200}</b> 이고 실패는 {@code error} 로 나간다.
	 * 이 경로는 제공자를 호출하지 않으므로 그 계약이 구조로 보장된다 ({@code OI-031}).
	 */
	@GetMapping("/data-sources")
	public DataSourceListResponse list(InternalContext context) {
		return DataSourceListResponse.of(queryService.list(context.businessId()));
	}

	// ── DS-03 ───────────────────────────────────────────────────

	@GetMapping("/data-sources/{dataSourceId}")
	public DataSourceResponse detail(InternalContext context,
			@PathVariable String dataSourceId) {

		return DataSourceResponse.detail(
				queryService.detail(context.businessId(), parse(dataSourceId)));
	}

	// ── DS-02 ───────────────────────────────────────────────────

	/**
	 * 데이터 소스 연결. {@code 201} + {@code Location}.
	 *
	 * <p>{@code Location} 은 <b>DS-03 으로 실제 조회되는 경로</b>를 가리켜야 한다.
	 * 헤더만 맞고 그 경로가 {@code 404} 면 계약 위반이다 —
	 * {@code DataSourceControllerTest.locationHeaderIsFetchable} 이 그 경로를 실제로 GET 한다.
	 *
	 * <p>Initial Sync 를 시작하지 않는다. {@code nextAction} 이 그 안내다.
	 */
	@PostMapping("/data-sources")
	public ResponseEntity<ConnectResponse> connect(InternalContext context, @RequestHeader(value="X-Business-Public-Id",required=false) String publicBusinessId,
			@RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
			@Valid @RequestBody ConnectRequest request) {

		providerIdentity.bind(context, publicBusinessId, request.provider() == ProviderCode.SSAFY_FINANCE);
		rejectFileAdapter(request.adapterMode());

		DataSourceConnectService.ConnectResult result =
				connectService.connect(new DataSourceConnectService.ConnectCommand(
						context.businessId(),
						context.userId(),
						context.storeId(),
						request.type(),
						request.adapterMode(),
						request.provider(),
						request.ownershipVerificationId() == null
								? null
								: parseVerification(request.ownershipVerificationId()),
						request.hasAuthorizationCode(),
						request.seedVersion(),
						idempotencyKey), request.authorizationCode());

		return ResponseEntity
				.created(URI.create(ApiPaths.INTERNAL + "/data-sources/" + result.dataSourceId()))
				.body(ConnectResponse.of(result,
						// 이 시점에는 financial_account 행이 없다 — 계좌 상세는 수집(SYNC-01)이
						// 채운다. 그래서 표시명이 유형 라벨로 떨어지는 것이 정상이다.
						SourceDisplayName.of(result.type(), SourceNaming.empty()).value(),
						result.adapterMode() == AdapterExposure.MOCK ? request.seedVersion() : null));
	}

	// ── DS-04 ───────────────────────────────────────────────────

	@PostMapping("/data-sources/{dataSourceId}/reconnect")
	public ReconnectResponse reconnect(InternalContext context, @RequestHeader(value="X-Business-Public-Id",required=false) String publicBusinessId,
			@PathVariable String dataSourceId,
			@RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
			@RequestBody(required = false) ReconnectRequest request) {

		providerIdentity.bind(context, publicBusinessId, false);
		ReconnectRequest body = request == null
				? new ReconnectRequest(null, null, null)
				: request;
		rejectFileAdapter(body.adapterMode());

		DataSourceReconnectService.ReconnectResult result =
				reconnectService.reconnect(new DataSourceReconnectService.ReconnectCommand(
						context.businessId(),
						context.userId(),
						parse(dataSourceId),
						body.ownershipVerificationId() == null
								? null
								: parseVerification(body.ownershipVerificationId()),
						body.hasAuthorizationCode(),
						body.adapterMode(),
						// 인가 코드 교환은 대출 REAL 경로의 제공자 호출이다. 이번 범위에
						// LOAN REAL 실연동이 없어(D-2) 교환 결과가 없다 — 그 경로는 BE-006 이
						// 붙일 때 여기 값을 채운다.
						null,
						idempotencyKey), body.authorizationCode());

		return ReconnectResponse.of(result,
				SourceDisplayName.of(result.type(), SourceNaming.empty()).value());
	}

	// ── DS-05 ───────────────────────────────────────────────────

	/**
	 * 데이터 소스 연결 해제.
	 *
	 * <p>{@code keepData} 를 받되 <b>보지 않는다</b> ({@code D-10}·{@code OI-028}).
	 * MVP 는 물리 삭제를 하지 않으므로 {@code keptTransactions} 에 실제 보존 건수를 낸다 —
	 * {@code keepData=false} 에 {@code 0} 을 돌려주면 거짓이 된다.
	 * 계약에 있는 파라미터를 {@code 400} 으로 거부하는 것이 더 크게 계약을 깨므로 받아만 둔다.
	 */
	@DeleteMapping("/data-sources/{dataSourceId}")
	public DisconnectResponse disconnect(InternalContext context,
			@PathVariable String dataSourceId,
			@RequestParam(name = "keepData", defaultValue = "true") boolean keepData) {

		return DisconnectResponse.of(
				disconnectService.disconnect(context.businessId(), parse(dataSourceId)));
	}

	// ── DS-06 ───────────────────────────────────────────────────

	/**
	 * 연결 가능 계좌 목록. <b>DS-01~06 중 외부를 호출하는 유일한 경로</b>다.
	 *
	 * <p>{@code provider} 가 없으면 {@code MissingServletRequestParameterException} 이
	 * {@code 400 VALIDATION_ERROR} 로 처리된다 — 공통 핸들러가 이미 다룬다.
	 */
	@GetMapping("/bank-accounts")
	public ConnectableAccountsResponse connectableAccounts(InternalContext context, @RequestHeader(value="X-Business-Public-Id",required=false) String publicBusinessId,
			@RequestParam ProviderCode provider) {

		if (demo != null && demo.matches(context.businessId())) provider = ProviderCode.MOCK;
		providerIdentity.bind(context, publicBusinessId, provider == ProviderCode.SSAFY_FINANCE);
		List<com.ssafy.apseogage.financial.datasource.application.ConnectableAccountView> accounts =
				queryService.connectableAccounts(context.businessId(), provider);
		return ConnectableAccountsResponse.of(accounts, provider.name(),
                provider == ProviderCode.MOCK ? "MOCK" : "REAL",
                demo != null && demo.matches(context.businessId()) ? demo.version(context.businessId()) : null,
                queryService.connectableLoans(context.businessId()));
	}

	// ── 공통 ────────────────────────────────────────────────────

	/**
	 * {@code FILE} 은 DS-02·DS-04 가 받지 않는다.
	 *
	 * <p>{@code ds.md} 의 두 API 는 {@code adapterMode} 를 {@code REAL | MOCK} 으로 정의한다.
	 * 정산 파일 소스는 업로드 경로({@code IMP})로 들어오고, 이 API 로 만들 수 없다.
	 */
	private static void rejectFileAdapter(AdapterExposure adapterMode) {
		if (adapterMode == AdapterExposure.FILE) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					List.of(ErrorResponse.FieldError.of("adapterMode", "REAL 또는 MOCK 이어야 합니다.")));
		}
	}

	/**
	 * 형식이 틀린 식별자는 DB 까지 가기 전에 막는다.
	 *
	 * <p>{@link PublicId#parse} 가 {@code IllegalArgumentException} 을 던지고 공통 핸들러가
	 * {@code 400} 으로 바꾼다. <b>형식 오류는 404 가 아니라 400 이다</b> — "없는 자원" 이 아니라
	 * "잘못된 요청" 이기 때문이다.
	 */
	private static String parse(String dataSourceId) {
		return PublicId.parse(PublicId.Prefix.DATA_SOURCE, dataSourceId).value();
	}

	private static String parseVerification(String verificationId) {
		return PublicId.parse(PublicId.Prefix.ACCOUNT_VERIFICATION, verificationId).value();
	}
}
