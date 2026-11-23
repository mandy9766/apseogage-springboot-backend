package com.ssafy.apseogage.financial.sync.application;

import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.NormalizedLoanAccount;
import com.ssafy.apseogage.financial.sync.infrastructure.LoanAccountCollectionRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 부채 계정을 제공자에게서 받아 {@code loan_account} 에 적재한다 (BE-006 · FR-DATA-020).
 *
 * <h2>왜 이 코드가 처음 생기나</h2>
 * {@link FinancialAccountPort#fetchLoanAccounts} 는 포트에 선언돼 있고 SSAFY·Mock 어댑터가
 * 둘 다 완전히 구현했는데 <b>부르는 코드가 서비스 전체에 없었다.</b> 그래서
 * {@code loan_account} 가 비어 있었고, 그것이 BE-018 이 {@code debt_balance} 를 NULL 로 둔
 * 이유다.
 *
 * <h2>현금성 계좌와 같은 목록에 담지 않는다</h2>
 * 포트가 {@code fetchAccounts} 와 {@code fetchLoanAccounts} 로 나뉘어 있는 것이 그 설계다.
 * 상계해 하나의 숫자로 보여주는 것을 구조적으로 막는다 (FR-DATA-020, BR-031).
 *
 * <h2>구간이 없다</h2>
 * 거래 수집과 다르다. 대출은 <b>시점 조회</b>라 "어느 구간을 받았는가" 가 없고, 그래서
 * {@code sync_job.range_start_at}·{@code range_end_at} 이 NULL 이며
 * {@code SliceOutcome}(계좌 × 구간)으로 표현하지 않는다. 진행 기록은
 * {@link Result} 를 {@code stage_progress} 에 싣는다.
 *
 * <h2>0건은 실패가 아니다</h2>
 * 목록 조회가 실패하면 {@code IntegrationException} 이 위로 올라가 워커가 실패로 처리한다.
 * 정상으로 받았는데 비어 있는 것은 <b>"물어봤고 부채가 없다"</b> 이고, 그 답도 수집 결과다.
 * 거래가 0건인 계좌를 성공으로 치는 것과 같다.
 */
@Component
public class LoanAccountCollector {

	private static final Logger log = LoggerFactory.getLogger(LoanAccountCollector.class);

	/** 전 구간 KST (컬럼 TIMESTAMPTZ · PostgreSQL · JVM · 컨테이너가 일치). */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final LoanAccountCollectionRepository loans;
	private final TransactionTemplate transaction;

	public LoanAccountCollector(LoanAccountCollectionRepository loans,
			TransactionTemplate transaction) {
		this.loans = loans;
		this.transaction = transaction;
	}

	/**
	 * 한 소스의 부채 수집 결과.
	 *
	 * <p>{@code fetched} 가 0 이면 "물어봤고 없었다" 다. 실패와 구분되는 자리이며
	 * {@code stage_progress} 에 이 값이 그대로 실린다.
	 *
	 * @param fetched 제공자가 준 부채 건수
	 * @param upserted 넣거나 갱신한 행 수
	 * @param unchanged 더 최근 값이 이미 있어 건너뛴 행 수. <b>정상 경로다</b>
	 */
	public record Result(int fetched, int upserted, int unchanged) {

		public static Result of(int fetched, int upserted) {
			return new Result(fetched, upserted, fetched - upserted);
		}
	}

	/**
	 * 이미 성공적으로 조회한 전체 목록을 한 트랜잭션으로 반영한다.
	 * 외부 조회는 호출자가 트랜잭션 밖에서 수행한다. fetchedAt은 조회 시작 시각이다.
	 * 워커가 연 트랜잭션에 참여하여 실행 자격 확인과 함께 커밋된다.
	 */
	public Result collect(long businessId, long dataSourceId, List<NormalizedLoanAccount> provided,
			Instant fetchedAt, Instant now) {
		Result result = transaction.execute(status -> {
			if (loans.claimSnapshot(businessId, dataSourceId, fetchedAt) == 0) {
				return Result.of(provided.size(), 0);
			}
			int upserted = 0;
			for (NormalizedLoanAccount loan : provided) {
				upserted += loans.upsert(businessId, dataSourceId,
						loan.externalLoanId(), loan.productName(), loan.outstandingBalance(),
						loan.interestRate(), loan.repaymentAmount(), loan.repaymentDay(),
						atStartOfDay(loan.nextRepaymentAt()), loan.repaymentType(),
						atStartOfDay(loan.maturityAt()), fetchedAt, now);
			}
			loans.deactivateMissing(businessId, dataSourceId, fetchedAt, now);
			return Result.of(provided.size(), upserted);
		});
		if (result.fetched() == 0) {
			log.info("부채 목록이 비어 있다 — 물어봤고 없다 businessId={} dataSourceId={}",
					businessId, dataSourceId);
		} else {
			log.info("부채 수집 businessId={} dataSourceId={} 받음={} 반영={} 변화없음={}",
					businessId, dataSourceId, result.fetched(), result.upserted(), result.unchanged());
		}
		return result;
	}

	/**
	 * 날짜를 그날 0시(KST)로 읽는다.
	 *
	 * <p>{@code next_repayment_at}·{@code maturity_at} 이 {@code TIMESTAMPTZ} 인데
	 * {@link NormalizedLoanAccount} 는 {@link LocalDate} 를 준다. 제공자가 시각을 주지 않아
	 * <b>시각을 지어내지 않고</b> 그날의 시작으로 고정한다. 시간대를 UTC 로 잡으면 KST 기준
	 * 하루 전으로 보인다.
	 */
	private static Instant atStartOfDay(LocalDate date) {
		return date == null ? null : date.atStartOfDay(KST).toInstant();
	}
}
