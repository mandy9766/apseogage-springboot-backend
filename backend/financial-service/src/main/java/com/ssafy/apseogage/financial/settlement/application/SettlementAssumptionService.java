package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator.Estimate;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator.Status;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementAssumptionStore;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementEvidenceReader;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementEvidenceReader.Scope;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class SettlementAssumptionService {

	private final SettlementEvidenceReader evidence;
	private final SettlementAssumptionStore store;
	private final ObjectMapper json;
	private final Clock clock;
	private final SettlementEstimator estimator = new SettlementEstimator();

	public SettlementAssumptionService(SettlementEvidenceReader evidence, SettlementAssumptionStore store,
			ObjectMapper json, Clock clock) {
		this.evidence = evidence;
		this.store = store;
		this.json = json;
		this.clock = clock;
	}

	public record DecisionRequest(Long expectedVersion, String evidenceHash, String status,
			BigDecimal effectiveDeductionRate, Integer lagCalendarDays) {}
	public record Decision(long version, String status, BigDecimal effectiveDeductionRate,
			Integer lagCalendarDays, String evidenceHash, Instant decidedAt) {}
	public record View(String posSourceId, String bankSourceId, boolean isMock, String seedVersion,
			String algorithmVersion, String dayBasis, LocalDate from, LocalDate through, LocalDate salesThrough,
			int salesDayCount, int depositCount, String evidenceHash, Estimate estimate, Decision decision) {}
	public record Forecast(long salesAmount, long deductionAmount, long expectedNetAmount,
			LocalDate expectedOn, String flowStatus, long assumptionVersion, String dayBasis, boolean isMock) {}
	private record RequestFingerprint(DecisionRequest request, long userId) {}
	private record EvidenceFingerprint(Scope scope, String algorithm, SettlementEvidenceReader.Observations observations) {}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public View inspect(long businessId, long storeId, String posSourceId, String bankSourceId) {
		return analyze(evidence.resolve(businessId, storeId, posSourceId, bankSourceId));
	}

	private View analyze(Scope scope) {
		var observed = evidence.read(scope, clock.instant());
		String fingerprint = hash(new EvidenceFingerprint(scope, SettlementEstimator.ALGORITHM_VERSION, observed));
		Decision decision = store.read(scope).map(SettlementAssumptionStore.Stored::decision).orElse(null);
		return new View(scope.posPublicId(), scope.bankPublicId(), scope.isMock(), scope.seedVersion(),
				SettlementEstimator.ALGORITHM_VERSION, "CALENDAR_DAYS", observed.from(), observed.through(), observed.salesThrough(),
				observed.sales().size(), observed.deposits().size(), fingerprint,
				estimator.estimate(observed.sales(), observed.deposits()), decision);
	}

	@Transactional
	public Decision decide(long businessId, long storeId, String posSourceId, String bankSourceId,
			DecisionRequest request, long userId) {
		validate(request);
		if (userId <= 0) throw new BusinessException(ErrorCode.UNAUTHORIZED);
		Scope scope = evidence.resolve(businessId, storeId, posSourceId, bankSourceId);
		var locked = store.lock(scope);
		var canonical = new DecisionRequest(request.expectedVersion(), request.evidenceHash(), request.status(),
				request.effectiveDeductionRate() == null ? null : request.effectiveDeductionRate().setScale(6), request.lagCalendarDays());
		String requestHash = hash(new RequestFingerprint(canonical, userId));
		if (locked.decision().version() == request.expectedVersion() + 1 && requestHash.equals(locked.requestHash())) {
			return locked.decision();
		}
		if (locked.decision().version() != request.expectedVersion()) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		View current = analyze(scope);
		if (!current.evidenceHash().equals(request.evidenceHash())) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		BigDecimal rate = canonical.effectiveDeductionRate();
		Integer lag = canonical.lagCalendarDays();
		if (request.status().equals("CONFIRMED")) {
			if (current.estimate().status() != Status.ESTIMATED) {
				throw new BusinessException(ErrorCode.VALIDATION_ERROR, "확인할 추정값이 없습니다. 직접 입력하거나 나중에 확인해 주세요.");
			}
			rate = current.estimate().effectiveDeductionRate();
			lag = current.estimate().lagCalendarDays();
		}
		var decision = new Decision(locked.decision().version() + 1, request.status(), rate, lag, current.evidenceHash(), clock.instant());
		return store.save(scope, decision, userId, requestHash, json.writeValueAsString(current));
	}

	/** 미래 기준 매출 계산용. 과거 POS 매출이나 실제 입금을 다시 원장에 넣는 API가 아니다. */
	@Transactional(readOnly = true)
	public Optional<Forecast> forecast(long businessId, long storeId, String posSourceId, String bankSourceId,
			long futureSalesAmount, LocalDate futureSalesDate) {
		if (futureSalesAmount < 0 || futureSalesDate == null
				|| !futureSalesDate.isAfter(LocalDate.now(clock.withZone(SettlementEvidenceReader.ZONE)))) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "미래 매출 날짜와 0원 이상의 금액을 확인해 주세요.");
		}
		Scope scope = evidence.resolve(businessId, storeId, posSourceId, bankSourceId);
		return store.read(scope).map(SettlementAssumptionStore.Stored::decision)
				.filter(d -> "CONFIRMED".equals(d.status()) || "MODIFIED".equals(d.status()))
				.map(d -> {
					// 계산식은 SettlementEstimator.project 하나다 — BE-015 정산 예정 적재가
					// 같은 숫자를 내야 한다 (내부 계약 "순입금 = 매출 − HALF_UP(매출 × 공제율)").
					var p = SettlementEstimator.project(futureSalesAmount, d.effectiveDeductionRate(),
							d.lagCalendarDays(), futureSalesDate);
					return new Forecast(p.salesAmount(), p.deductionAmount(), p.expectedNetAmount(),
							p.expectedOn(), "EXPECTED", d.version(), "CALENDAR_DAYS", scope.isMock());
				});
	}

	private static void validate(DecisionRequest r) {
		if (r == null || r.expectedVersion() == null || r.expectedVersion() < 0 || r.expectedVersion() == Long.MAX_VALUE
				|| r.evidenceHash() == null || !r.evidenceHash().matches("[a-f0-9]{64}")
				|| r.status() == null || !List.of("CONFIRMED", "MODIFIED", "DEFERRED").contains(r.status())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		if (r.status().equals("MODIFIED")) {
			if (r.effectiveDeductionRate() == null || r.effectiveDeductionRate().signum() < 0
					|| r.effectiveDeductionRate().compareTo(BigDecimal.ONE) >= 0 || r.effectiveDeductionRate().stripTrailingZeros().scale() > 6
					|| r.lagCalendarDays() == null || r.lagCalendarDays() < 0 || r.lagCalendarDays() > 60) {
				throw new BusinessException(ErrorCode.VALIDATION_ERROR, "공제율과 달력일 기준 입금 지연을 확인해 주세요.");
			}
		} else if (r.effectiveDeductionRate() != null || r.lagCalendarDays() != null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "직접 수정할 때만 공제율과 지연일을 입력할 수 있습니다.");
		}
	}

	private String hash(Object value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}
}
