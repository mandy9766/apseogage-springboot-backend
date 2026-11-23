package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.AccountIdentity;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 제공자 계좌 목록을 읽고 <b>우리가 아는 계좌로 바꾼다</b> — DS-06·DS-07·DS-08 공용.
 *
 * <h2>왜 DS-08 이 목록을 다시 읽는가 (BE-004 Q3-A)</h2>
 * {@code confirmOwnershipVerification} 은 <b>계좌번호 원문</b>을 요구한다. 그런데
 * {@code account_verification} 에는 원문 컬럼이 없고(NFR-006) {@code external_account_id} 는
 * HMAC 이라 되돌릴 수 없다. 원문을 어딘가에 보관하면 새는 경로가 하나 늘어난다.
 *
 * <p>그래서 <b>저장하지 않고 그때그때 제공자에게 다시 묻는다.</b> 목록 조회는 읽기 전용이고
 * 1원 입금 같은 부작용이 없다. 비용은 외부 호출 한 번이고, 그 대가로 원문이 프로세스 밖
 * 어디에도 남지 않는다.
 *
 * <p>이 결정의 부작용 — <b>제공자가 목록에 주지 않는 계좌는 소유 확인을 할 수 없다.</b>
 * 그래서 DS-07 의 직접 입력({@code bankCode + accountNumber}) 경로를 받지 않는다.
 * {@code ds.md} 가 "계좌 목록을 제공하지 않는 Adapter만 직접 입력을 허용한다" 고 적었고
 * SSAFY·MOCK 둘 다 목록을 주므로 계약 위반이 아니다. 목록을 주지 않는 Adapter 가
 * 생기면 이 판단을 다시 봐야 한다 (open-issues 에 기록).
 */
@Component
public class ProviderAccountLocator {

	private final List<FinancialAccountPort> ports;
	@org.springframework.beans.factory.annotation.Autowired(required=false)
	private com.ssafy.apseogage.financial.integration.domain.BusinessDemoPort demo;
	private final ProviderCredentialResolver credentials;

	public ProviderAccountLocator(List<FinancialAccountPort> ports, ProviderCredentialResolver credentials) {
		this.ports = ports;
		this.credentials = credentials;
	}

	/**
	 * provider 에 맞는 Adapter.
	 *
	 * <p>{@code ADAPTER_FINANCIAL} 배선으로 real 또는 mock 빈 <b>하나만</b> 올라온다
	 * (INF-001). 새 스위치를 만들지 않고 그 빈이 대표하는 provider 와 요청을 대조한다.
	 * 어긋나면 {@code 400} 이다 — 지금 이 환경이 붙을 수 없는 provider 를 요청한 것이다.
	 */
	public FinancialAccountPort portFor(ProviderCode provider) {
		return ports.stream()
				.filter(port -> port.provider() == provider)
				.findFirst()
				.orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_ERROR,
						"지원하지 않는 제공자입니다."));
	}

    public FinancialAccountPort portFor(long business, ProviderCode provider) {
        if (provider == ProviderCode.MOCK && demo != null && demo.matches(business))
            return demo.accounts(business);
        return portFor(provider);
    }

	/**
	 * 이 사업장·제공자의 자격증명.
	 *
	 * <p>호출부가 {@code ProviderCredentialResolver} 를 직접 잡지 않게 여기로 모은다.
	 * OI-033 이 해소되면 그 구현 하나만 갈아끼우면 되는데, 호출부마다 따로 잡고 있으면
	 * 그 전제가 깨진다 ({@code ArchitectureRulesTest} 가 같은 것을 막는다).
	 */
	public ProviderCredential credentialFor(long businessId, ProviderCode provider) {
		return credentials.resolve(businessId, provider);
	}

	public void requireBoundSource(long businessId, String reference) {
		credentials.requireBoundSource(businessId, reference);
	}

	/**
	 * 연결 가능한 계좌 전부.
	 *
	 * @throws BusinessException {@code 400} 미지원 provider · {@code 502} 제공자 장애
	 */
	public List<ResolvedProviderAccount> listAll(long businessId, ProviderCode provider) {
		FinancialAccountPort port = portFor(businessId, provider);
		List<NormalizedAccount> fetched;
		try {
			fetched = port.fetchAccounts(businessId, credentialFor(businessId, provider));
		}
		catch (IntegrationException e) {
			throw IntegrationExceptionTranslator.translate(e);
		}
		return fetched.stream().map(account -> resolve(provider, account)).toList();
	}

	/**
	 * DS-07 — 사용자가 DS-06 목록에서 고른 {@code accountId} 로 찾는다.
	 *
	 * <p>목록에 없다는 것이 곧 이 사업장에 속하지 않는다는 뜻이다 — 목록 자체가 그 사업장의
	 * 자격증명으로 조회한 결과다. 계약은 그것을 확인하라고 요구한다.
	 *
	 * <h2>{@code 404} 가 아니라 {@code 400} 이다</h2>
	 * {@code ds.md} DS-07 의 상태 표에 <b>404 가 없다.</b> 있는 것은
	 * "계좌 선택·계좌번호·은행 코드 형식 오류" 의 {@code 400} 이고, 클라이언트가 들고 있던
	 * DS-06 목록이 낡아 없는 계좌를 고른 상황이 정확히 그 범주다 — 사용자가 목록을
	 * 새로고침하면 해결된다.
	 *
	 * <p>{@code 404} 를 주면 "그 계좌는 어딘가에 있지만 당신 것이 아니다" 와
	 * "그런 계좌는 없다" 를 구분해 주는 셈이 되기도 한다. {@code 400} 은 아무것도 알려주지
	 * 않는다 (규약 §2).
	 */
	public ResolvedProviderAccount byExternalAccountId(long businessId, ProviderCode provider, String accountId) {
		return find(businessId, provider,
				resolved -> resolved.account().externalAccountId().equals(accountId),
				() -> new BusinessException(ErrorCode.VALIDATION_ERROR, "선택한 계좌를 찾을 수 없습니다."));
	}

	/**
	 * DS-08 — 저장해 둔 {@code account_identity_hash} 로 찾는다.
	 *
	 * <p>목록의 각 계좌에 대해 같은 규칙으로 해시를 다시 만들어 비교한다. 원문을 저장하지
	 * 않고도 "그때 그 계좌" 를 되찾는 방법이 이것뿐이다.
	 *
	 * <p>못 찾는 경우는 실제로 일어난다 — 사용자가 그 계좌를 해지했거나 제공자 계정에서
	 * 빠졌을 때다.
	 *
	 * <h2>세 가지 실패를 서로 다른 코드로 낸다</h2>
	 * <table>
	 *   <caption>DS-08 이 계좌를 못 찾는 세 경우</caption>
	 *   <tr><th>상황</th><th>코드</th><th>사용자가 할 일</th></tr>
	 *   <tr><td>확인 ID 가 없음·타 사업장</td><td>{@code 404 RESOURCE_NOT_FOUND}</td>
	 *       <td>잘못된 링크다. 확인 화면으로 돌아간다</td></tr>
	 *   <tr><td>목록 조회 실패</td><td>{@code 502 EXTERNAL_PROVIDER_UNAVAILABLE}</td>
	 *       <td><b>기다렸다 다시</b></td></tr>
	 *   <tr><td>목록에 그 계좌가 없음</td><td>{@code 404 BANK_ACCOUNT_NO_LONGER_AVAILABLE}</td>
	 *       <td><b>처음부터 다시.</b> 기다려도 소용없다</td></tr>
	 * </table>
	 * 뒤 둘을 합치면 사용자가 "인증은 됐는데 왜 안 되지" 만 보고 원인을 모른다.
	 */
	public ResolvedProviderAccount byIdentityHash(long businessId, ProviderCode provider,
			String accountIdentityHash) {

		return find(businessId, provider,
				resolved -> resolved.accountIdentityHash().equals(accountIdentityHash),
				() -> new BusinessException(ErrorCode.BANK_ACCOUNT_NO_LONGER_AVAILABLE));
	}

	/**
	 * @param notFound 못 찾았을 때 던질 예외. <b>호출자마다 다르다</b> — 위 두 메서드의
	 *        주석 참조. 공통으로 하나를 쓰면 "기다리면 되는 실패" 와 "다시 시작해야 하는
	 *        실패" 가 같은 코드로 나간다
	 */
	private ResolvedProviderAccount find(long businessId, ProviderCode provider,
			java.util.function.Predicate<ResolvedProviderAccount> match,
			java.util.function.Supplier<BusinessException> notFound) {

		Optional<ResolvedProviderAccount> found = listAll(businessId, provider).stream()
				.filter(match)
				.findFirst();
		return found.orElseThrow(notFound);
	}

	private static ResolvedProviderAccount resolve(ProviderCode provider, NormalizedAccount account) {
		return new ResolvedProviderAccount(
				account.account(),
				account.bankCode(),
				account.bankName(),
				account.accountType(),
				account.currentBalance(),
				AccountIdentity.of(provider, account.bankCode(), account.account().externalAccountId()));
	}
}
