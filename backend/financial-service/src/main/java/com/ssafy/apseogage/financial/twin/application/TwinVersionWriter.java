package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.event.Topics;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.datasource.domain.ConfidenceLevel;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions;
import com.ssafy.apseogage.financial.twin.domain.TwinCaptureContext;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinAssumptionRepository;
import com.ssafy.apseogage.financial.twin.infrastructure.CashBalanceReader;
import com.ssafy.apseogage.financial.twin.infrastructure.DebtBalanceReader;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinCoverageReader;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinRepository;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinInputStateReader;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Twin 버전 하나를 만든다 (BE-018 · FR-TWIN-001·002·003).
 *
 * <h2>한 트랜잭션이다</h2>
 * Twin 행 확보 · 버전 INSERT · 현금흐름 스냅샷 복사가 같이 커밋된다. 나뉘면 흐름이 없는
 * 빈 버전이 남고, 읽는 쪽은 그것을 "현금흐름이 0건인 사업장" 으로 읽는다.
 *
 * <h2>BE-019 — 입력 변경과 요청 재처리를 구분한다</h2>
 * 배치 refresh는 최신 입력 해시가 달라진 경우만 생성한다. 명시적 create는 같은 멱등 키를
 * 재사용하면 저장된 당시 버전을 반환한다. Twin 행의 동시 갱신 충돌은 새 트랜잭션에서
 * 재시도하며, 버전·입력 복사·멱등 기록·매장 이벤트 Outbox는 원자적으로 저장한다.
 *
 * <h2>지어내지 않는 값</h2>
 * <ul>
 *   <li>{@code debt_balance} — <b>부채 소스가 연결되지 않았을 때만</b> NULL 이다 (BE-006).
 *       연결돼 있고 부채가 0건이면 0 이다. 둘은 뜻이 다르다 — 앞은 "모른다", 뒤는 "확인했고
 *       없다" 다. 근거 없이 0 으로 채우면 BR-031 의 취지와 반대로 작동한다</li>
 *   <li>{@code unmatched_settlement_count} — {@code settlement_expectation} 을 세지만
 *       그 테이블을 채우는 코드는 BE-015 다. 머지 전까지 0 이고, 그 0 은 "대사가 끝났다"
 *       가 아니라 "아직 예정이 없다" 는 뜻이다</li>
 * </ul>
 */
@Service
public class TwinVersionWriter {

	private static final Logger log = LoggerFactory.getLogger(TwinVersionWriter.class);

	/** FR-TWIN-008 — 3개월 미만은 확정 표현을 쓸 수 없다. */
	private static final int MEDIUM_MIN_DAYS = 90;

	/** 12개월 이상이어야 연간 비교·전망의 근거가 된다. */
	private static final int HIGH_MIN_DAYS = 365;

	private final TwinRepository twins;
	private final CashBalanceReader cash;
	private final DebtBalanceReader debt;
	private final TwinCoverageReader coverage;
	private final Clock clock;
	private final TwinBaselineWriter baseline;
	private final TwinInputStateReader inputs;
	private final TwinAssumptionRepository assumptions;
	private final OutboxAppender outbox;
	private final com.ssafy.apseogage.financial.anomaly.application.AnomalyDetectionService anomalies;
	private final TransactionTemplate transaction;
	private static final Set<String> REASONS = Set.of("INITIAL_SYNC", "INCREMENTAL_SYNC",
			"RECONCILIATION", "USER_CORRECTION", "ASSUMPTION_CHANGE");

	public TwinVersionWriter(TwinRepository twins, CashBalanceReader cash, DebtBalanceReader debt,
			TwinCoverageReader coverage, Clock clock, TwinInputStateReader inputs,
			OutboxAppender outbox, PlatformTransactionManager transactions, TwinBaselineWriter baseline,
			TwinAssumptionRepository assumptions, com.ssafy.apseogage.financial.anomaly.application.AnomalyDetectionService anomalies) {
		this.anomalies = anomalies;
		this.twins = twins;
		this.cash = cash;
		this.debt = debt;
		this.coverage = coverage;
		this.clock = clock;
		this.baseline = baseline;
		this.inputs = inputs;
		this.assumptions = assumptions;
		this.outbox = outbox;
		this.transaction = new TransactionTemplate(transactions);
		this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		// 각 재시도는 새 MVCC Snapshot에서 시작한다. 실패한 트랜잭션 안에서는 재시도하지 않는다.
		this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	/** 만들어진 버전. 부르는 쪽이 번호와 내부 PK 를 모두 알아야 한다 (OQ-014). */
	public record CreatedVersion(long twinVersionId, long versionNo, long currentCashBalance,
			int cashFlowCount, ConfidenceLevel confidenceLevel) {}

	/**
	 * 지금 시점의 Twin 버전을 만든다.
	 *
	 * @param reason {@code financial_twin_version.generation_reason} 허용값 하나
	 */
	public CreatedVersion create(TwinScope scope, String reason) {
		return create(scope, reason, UUID.randomUUID());
	}

	public CreatedVersion create(TwinScope scope, String reason, UUID key) {
		return create(scope,reason,key,null);
	}

	public CreatedVersion create(TwinScope scope, String reason, UUID key, TwinCaptureContext context) {
        return create(scope, reason, key, context, () -> {});
    }

    /** Recovery after capture committed must not classify a newer live ledger for this frozen generation. */
    public Optional<CreatedVersion> existing(TwinScope scope, String reason, UUID key) {
        return twins.findTwinId(scope).flatMap(id -> twins.requested(id, key)).map(prior -> {
            if (!prior.reason().equals(reason)) throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            return prior.version();
        });
    }
    public CreatedVersion create(TwinScope scope, String reason, UUID key, TwinCaptureContext context, Runnable checkpoint) {
		if (!REASONS.contains(reason) || key == null) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		return retry(() -> {
            checkpoint.run();
			long twinId = lockedTwin(scope);
			var prior = twins.requested(twinId, key);
			if (prior.isPresent()) {
				if (!prior.get().reason().equals(reason)) throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
				return prior.get().version();
			}
			var created = capture(scope, twinId, reason, inputs.read(scope, clock.instant()), assumptions.latest(twinId).orElse(null), context,false);
			twins.rememberRequest(twinId, key, reason, created.twinVersionId(), clock.instant());
			return created;
		});
	}

	/** Replay, optimistic comparison, set selection and capture share the writer's retry transaction. */
	public TwinAssumptionService.Saved saveAssumptions(TwinScope scope,long expectedVersion,UUID key,
			ApprovedBaselineAssumptions selected,TwinCaptureContext context) {
		String contentHash=assumptions.hash(selected);
		String requestHash=TwinAssumptionRepository.digest(expectedVersion+":"+contentHash);
		return retry(()->{
			long twinId=lockedTwin(scope);
			var replay=assumptions.replay(twinId,key);
			if(replay.isPresent()) {
				if(replay.get().actorId()!=context.userId() || !replay.get().hash().equals(requestHash))
					throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
				return assumptions.response(replay.get(),TwinAssumptionService.Saved.class);
			}
			var current=twins.latest(twinId);
			if(current.isEmpty() || current.get().version().versionNo()!=expectedVersion) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
			var approval=new TwinAssumptionRepository.Approval(selected,contentHash,context.userId(),
					clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
			var created=capture(scope,twinId,"ASSUMPTION_CHANGE",inputs.read(scope, clock.instant()),approval,context,true);
			var frozen=baseline.approved(created.twinVersionId()).orElseThrow();
			var result=new TwinAssumptionService.Saved(created.versionNo(),selected,true,null,
					new TwinAssumptionService.Calculation(frozen.readiness().monthly()?"PENDING":"NOT_REQUESTED",false),frozen.readiness());
			assumptions.remember(twinId,key,context.userId(),requestHash,created.twinVersionId(),result);
			return result;
		});
	}

	/** batch 순회: 최신 저장 입력과 다를 때만 생성한다. 같은 원본 재처리는 변화가 없다. */
	public Optional<CreatedVersion> refresh(TwinScope scope) {
		return retry(() -> {
			if (twins.syncRunning(scope.businessId())) return Optional.empty();
			long twinId = lockedTwin(scope);
			var state = inputs.read(scope, clock.instant());
			var previous = twins.latest(twinId);
			if (previous.isPresent() && previous.get().components() != null
					&& state.fingerprint().equals(previous.get().fingerprint())) return Optional.empty();
			String reason = inputs.reason(previous.map(TwinRepository.StoredVersion::components).orElse(null), state);
			return Optional.of(capture(scope, twinId, reason, state, assumptions.latest(twinId).orElse(null), null,false));
		});
	}

	private long lockedTwin(TwinScope scope) {
		long twinId = twins.ensureTwin(scope, clock.instant());
		twins.lockVersionSequence(twinId, clock.instant());
		return twinId;
	}

	private <T> T retry(Supplier<T> operation) {
		for (int attempt = 0; ; attempt++) {
			try {
				return transaction.execute(status -> operation.get());
			} catch (ConcurrencyFailureException conflict) {
				if (attempt >= 7) throw conflict;
				// 잠금을 모두 반납한 뒤 짧게 양보한다. 외부 호출 재시도와 실행 자원을 공유하지 않는다.
				try {
					Thread.sleep(10L * (attempt + 1));
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					throw conflict;
				}
			}
		}
	}

	private CreatedVersion capture(TwinScope scope, long twinId, String reason, TwinInputStateReader.State input,
			TwinAssumptionRepository.Approval approval,TwinCaptureContext context,boolean newlyApproved) {
		// Use the same evidence cutoff for input fingerprint and the frozen baseline.
		Instant now = input.asOf();
		long versionNo = twins.nextVersionNo(twinId);

		CashBalanceReader.CashBalance balance = cash.read(scope);
		DebtBalanceReader.Debt debts = debt.read(scope);
		if(approval!=null && debts.total()!=null && debts.total()>0
				&& approval.assumptions().confirmations().debtPayments()==ApprovedBaselineAssumptions.Confirmation.NONE)
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		TwinCoverageReader.Coverage cov = coverage.read(scope);

		ConfidenceLevel confidence = confidenceOf(cov.coverageDays());

		long twinVersionId = twins.insertVersion(new TwinRepository.NewTwinVersion(
				twinId, versionNo, now,
				cov.dataStart(), cov.dataEnd(),
				balance.total(),
				// 근거가 있을 때만 값이다. 없으면 NULL — 0 으로 채우지 않는다 (BR-031).
				debts.total(),
				confidence.name(),
				cov.coverageDays(),
				reason,
				cov.sourceSyncedAt(),
				cov.unclassifiedCount(),
				cov.unmatchedSettlementCount(),
				PublicId.generate(PublicId.Prefix.SNAPSHOT).value()));

		// 합계는 insertVersion 이 넣었고 여기는 그 근거 목록이다. 같은 Debt 하나에서 나온다.
		twins.recordDebt(twinVersionId, debts.snapshot());

		int copied = twins.copyCashFlows(twinVersionId, scope, now);
		twins.copyRecurringPatterns(twinVersionId, scope, now);
		twins.markRecurringSnapshotComplete(twinVersionId);
		if(approval!=null) assumptions.insert(twinVersionId,approval);
		baseline.create(twinVersionId, scope, now, reason, balance.total(), balance.hasNoAccount(),approval,context,newlyApproved);
		twins.recordInput(twinVersionId, approval==null?input:inputs.withApproved(input,approval.assumptionVersion()), reason);
		anomalies.capture(scope, twinVersionId, versionNo, now);
		if (!scope.isShared()) {
			var payload=new java.util.LinkedHashMap<String,Object>();
			payload.put("storeId",scope.storeId());payload.put("twinVersion",versionNo);payload.put("changeReason",reason);
            if(context!=null) {
                var frozenApproval=baseline.approved(twinVersionId).orElse(null);
                var estimated=baseline.estimated(twinVersionId).orElse(null);
                if(frozenApproval!=null && estimated!=null)throw new IllegalArgumentException("Conflicting baseline envelopes");
                if(frozenApproval!=null && frozenApproval.readiness().monthly())
                    payload.put("baselineCalculation",Map.of("userId",context.userId(),"requestId",context.requestId(),"inputVersion",2));
                if(estimated!=null) {
                if(estimated.userId()!=context.userId() || !estimated.requestId().equals(context.requestId())
                        || estimated.minimumReserveAmount()!=context.minimumReserveAmount())
                    throw new IllegalArgumentException("Estimated capture context mismatch");
                if(estimated.readiness().monthly()) payload.put("baselineCalculation",
                        Map.of("userId",estimated.userId(),"requestId",estimated.requestId(),"inputVersion",3));
                }
            }
			outbox.append("FINANCIAL_TWIN", Long.toString(twinId), Topics.FINANCIAL_TWIN_UPDATED,
					scope.businessId(), payload, now);
		}

		log.info("Twin 버전 생성 businessId={} storeId={} versionNo={} 현금={} 흐름={} 신뢰={}",
				scope.businessId(), scope.storeId(), versionNo, balance.total(), copied, confidence);

		if (balance.hasNoAccount()) {
			// 잔액 0 과 계좌 없음은 다르다. 후자는 현금을 아직 알 수 없다는 뜻이다.
			log.warn("소유 확인된 계좌가 없어 현금 잔액을 0 으로 기록했다 businessId={} versionNo={}",
					scope.businessId(), versionNo);
		}
		return new CreatedVersion(twinVersionId, versionNo, balance.total(), copied, confidence);
	}

	/**
	 * 보유 일수 → 신뢰 수준.
	 *
	 * <p>경계값은 {@link ConfidenceLevel} javadoc 이 정해 둔 것을 그대로 쓴다 —
	 * 12개월 이상 {@code HIGH}, 3~11개월 {@code MEDIUM}, 3개월 미만 {@code LOW}.
	 * 같은 값 집합을 두 곳에서 다르게 판정하면 연결 화면과 Twin 이 어긋난다.
	 */
	private static ConfidenceLevel confidenceOf(Integer coverageDays) {
		int days = coverageDays == null ? 0 : coverageDays;
		if (days >= HIGH_MIN_DAYS) {
			return ConfidenceLevel.HIGH;
		}
		return days >= MEDIUM_MIN_DAYS ? ConfidenceLevel.MEDIUM : ConfidenceLevel.LOW;
	}
}
