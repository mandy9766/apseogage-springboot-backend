package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.transaction.infrastructure.GeneralClassificationReader;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 사용자가 요청한 분석 직전 미분류 거래를 한 번에 분류한다 (FR-NORM-009 · FR-NORM-013).
 *
 * <h2>왜 필요한가</h2>
 * FR-NORM-009 는 "분류하지 <b>못한</b> 거래는 미분류로 보존" 을 요구한다. 시도가 선행해야
 * 성립하는 문장이다. 단건 제안만 있으면 사용자가 누르기 전까지 모든 거래가 "시도 안 함" 이고,
 * FR-NORM-013 이 요구하는 "낮은 신뢰도 우선 노출" 도 정렬 기준이 없어 성립하지 않는다.
 *
 * <h2>판정은 여기서 하지 않는다</h2>
 * 분류 판정은 {@link GeneralClassificationService#suggest} 가 전부 갖고 있다 —
 * 사용자 확정 우선(FR-NORM-008), 규칙 우선, 키워드 없으면 UNKNOWN, AI 신뢰도 하한 0.60.
 * 이 클래스는 <b>순회와 저장</b>만 한다. 임계값을 새로 정의하지 않는다.
 *
 * <h2>확인 상태를 바꾸지 않는다</h2>
 * 분류값만 채우고 {@code user_confirmed} 는 false 로 둔다. 미확인 AI 추정을 확정 현금흐름에
 * 반영하지 않기 위해서다 (FR-NORM-011).
 */
@Service
public class BulkClassificationPass {

	private static final Logger log = LoggerFactory.getLogger(BulkClassificationPass.class);

	private final GeneralClassificationReader reader;
	private final GeneralClassificationService service;
	private final OwnershipAuthText authText;
	private final Clock clock;

	/**
	 * 한 Job 에서 분류할 최대 건수.
	 *
	 * <p>상한이 없으면 대량 계정에서 이 루프가 Job lease 를 넘겨 워커가 회수된다.
	 * 건당 LLM 왕복이 약 1초다 (2026-09-21 운영 실측).
	 */
	private final int limit;

	public BulkClassificationPass(GeneralClassificationReader reader, GeneralClassificationService service,
			OwnershipAuthText authText, Clock clock,
			@Value("${apseogage.classification.bulk-limit:300}") int limit) {
		this.reader = reader;
		this.service = service;
		this.authText = authText;
		this.clock = clock;
		this.limit = limit;
	}

	/** {@code classified} 는 규칙 패스를 포함한 저장 건수, {@code ruled} 는 그중 규칙 패스 몫이다. */
	public record Result(int attempted, int classified, int leftUnclassified, int skipped, int excluded, int ruled) {}

	/**
	 * 분석의 고정 입력을 캡처하기 전에 호출한다.
	 *
	 * <p><b>LLM 호출을 트랜잭션으로 감싸지 않는다.</b> 건별로 조회 → 호출 → 짧은 쓰기로 끊는다.
	 * 224건을 한 트랜잭션에 묶으면 커넥션을 수 분간 점유한다.
	 *
	 * <p>건 하나가 실패해도 다음 건으로 넘어간다. 분류는 보조 기능이고, 실패한 건은
	 * 미분류로 남을 뿐 원장이 깨지지 않는다.
	 */
	public Result run(long businessId, long storeId) {
		return run(businessId, storeId, () -> {});
	}

	public Result run(long businessId, long storeId, Runnable checkpoint) {
		checkpoint.run();
		// 분류를 시도하기 전에 뺀다. 소유확인 1원 입금은 분류 대상이 아니라 시스템 거래다.
		int excluded = reader.excludeOwnershipVerificationDeposits(
				businessId, storeId, authText.value(), OffsetDateTime.now(clock));

		int ruled = rulePass(businessId, storeId, checkpoint);

		// 규칙이 답하지 못한 거래만 남아 있다. 상한은 LLM 왕복에만 건다.
		var targets = reader.unclassified(businessId, storeId, limit);
		int classified = ruled, left = 0, skipped = 0;

		for (String id : targets) {
			checkpoint.run();
			GeneralClassificationService.Proposal proposal;
			try {
				proposal = service.suggest(businessId, storeId, id);
			}
			catch (RuntimeException failed) {
				// AI 장애·스키마 오류·경합. 이 건만 포기한다.
				skipped++;
				checkpoint.run();
				continue;
			}
			checkpoint.run();
			if (proposal == null || "UNKNOWN".equals(proposal.category())) {
				// 분류하지 못했다. 원장을 건드리지 않고 미분류로 남긴다 (FR-NORM-009).
				left++;
				continue;
			}
			// 제안을 읽은 시점의 버전으로 조건부 갱신한다. 그 사이 사용자가 직접 분류했으면 0행이다.
			var current = reader.find(businessId, storeId, id);
			if (current.isEmpty() || current.get().confirmed()) { skipped++; continue; }
			int updated = reader.applyProposal(businessId, storeId, id, proposal.category(),
					proposal.source(), proposal.confidence(), current.get().version(),
					OffsetDateTime.now(clock), checkpoint);
			if (updated > 0) classified++; else skipped++;
		}

		log.info("bulk.classification businessId={} storeId={} ruled={} attempted={} classified={} left={} skipped={} excluded={}",
				businessId, storeId, ruled, targets.size(), classified, left, skipped, excluded);
		return new Result(targets.size(), classified, left, skipped, excluded, ruled);
	}

	/**
	 * 미분류 전체에 결정적 규칙만 적용한다 (Spec 2026-09-25-demo-rehearsal-fixes §2).
	 *
	 * <p>상한을 두지 않는다 — LLM 호출이 없어 건당 짧은 조회·조건부 갱신뿐이다. 보호 조건은 상한 루프와 같다:
	 * 사용자 확정·이미 채워진 출처는 건드리지 않고, 읽은 버전으로만 쓴다.
	 */
	private int rulePass(long businessId, long storeId, Runnable checkpoint) {
		int ruled = 0;
		for (String id : reader.unclassified(businessId, storeId, Integer.MAX_VALUE)) {
			checkpoint.run();
			var current = reader.find(businessId, storeId, id);
			if (current.isEmpty() || current.get().confirmed()
					|| current.get().source() != null && !"UNCLASSIFIED".equals(current.get().source())) continue;
			var proposal = service.ruleProposal(current.get());
			if (proposal == null) continue;
			if (reader.applyProposal(businessId, storeId, id, proposal.category(), proposal.source(),
					proposal.confidence(), current.get().version(), OffsetDateTime.now(clock), checkpoint) > 0) ruled++;
		}
		return ruled;
	}
}
