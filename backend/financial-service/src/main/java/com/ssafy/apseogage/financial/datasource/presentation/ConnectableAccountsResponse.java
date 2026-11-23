package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.ConnectableAccountView;
import com.ssafy.apseogage.financial.datasource.application.ConnectableLoanView;
import java.util.List;

/**
 * DS-06 응답.
 *
 * @param accounts 제공자에서 조회한 계좌. 마스킹 계좌번호만 담는다 (NFR-006)
 * @param loanAccounts 시드 라우팅 사업장의 연결 가능 대출. 그 밖은 빈 배열
 */
public record ConnectableAccountsResponse(List<AccountResponse> accounts, String provider, String adapterMode, String seedVersion,
		List<ConnectableLoanView> loanAccounts) {

	public static ConnectableAccountsResponse of(List<ConnectableAccountView> views) {
		return of(views, null, null, null);
	}

    public static ConnectableAccountsResponse of(List<ConnectableAccountView> views, String provider, String mode, String version) {
        return of(views, provider, mode, version, List.of());
    }

    public static ConnectableAccountsResponse of(List<ConnectableAccountView> views, String provider, String mode, String version,
            List<ConnectableLoanView> loans) {
        return new ConnectableAccountsResponse(views.stream().map(AccountResponse::of).toList(), provider, mode, version, loans);
    }

	/**
	 * @param accountId 제공자 외부 식별자. 우리 {@code public_id} 도, 내부 PK 도 아니다.
	 *        {@code DS-07} 소유 확인 시작에 그대로 전달한다
	 * @param balance 원 단위 정수 (FR-NORM-003)
	 */
	public record AccountResponse(
			String accountId,
			String bankName,
			String accountNumberMasked,
			String accountType,
			long balance,
			boolean connected) {

		static AccountResponse of(ConnectableAccountView view) {
			return new AccountResponse(
					view.accountId(),
					view.bankName(),
					view.accountNumberMasked(),
					view.accountType() == null ? null : view.accountType().name(),
					view.balance(),
					view.connected());
		}
	}
}
