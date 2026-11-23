package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.transaction.application.PlannedCashFlowService;
import com.ssafy.apseogage.financial.transaction.domain.PlannedCashFlow;
import com.ssafy.apseogage.financial.transaction.domain.RecurrenceRule;
import com.ssafy.apseogage.financial.transaction.domain.TransactionCategory;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinInputStateReader;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 사용자 등록 예정 현금흐름 (BE-011 · FR-DATA-012 · TX-06~09).
 *
 * <p>분석 제외(FR-DATA-013)는 여기서 보지 않는다. TX-02 가 이미 구현했고
 * {@code TransactionClassificationIntegrationTest} 가 고정한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class PlannedCashFlowTest {

	private static final long BUSINESS = 9430L;
	private static final long OTHER_BUSINESS = 9431L;
	private static final long STORE = 9432L;
	private static final long OTHER_STORE = 9433L;

	@Autowired
	private PlannedCashFlowService service;

	@Autowired
	private TwinInputStateReader inputs;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void setUp() {
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			jdbc.update("DELETE FROM financial.financial_twin_cash_flow f USING financial.cash_flow_event e WHERE f.source_cash_flow_event_id=e.cash_flow_event_id AND e.business_id=?", business);
			jdbc.update("DELETE FROM financial.transaction_classification_change c USING financial.cash_flow_event e WHERE c.cash_flow_event_id=e.cash_flow_event_id AND e.business_id=?", business);
			jdbc.update("DELETE FROM financial.financial_twin_version v USING financial.financial_twin t WHERE v.financial_twin_id=t.financial_twin_id AND t.business_id=?", business);
			jdbc.update("DELETE FROM financial.financial_twin WHERE business_id=?", business);
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.planned_cash_flow_receipt WHERE business_id = ?", business);
		}
	}

	@Test
	@DisplayName("등록한 예정이 USER_PLANNED · PLANNED · USER 로 저장된다 (V1 컬럼 주석)")
	void storesContractVocabulary() {
		var view = service.create(BUSINESS, null, monthlyRent());

		Map<String, Object> row = rowOf(view.plannedId());
		assertThat(row.get("event_type")).isEqualTo("USER_PLANNED");
		assertThat(row.get("flow_status")).isEqualTo("PLANNED");
		assertThat(row.get("source_type")).isEqualTo("USER");
		// USER 가 아니라 USER_INPUT 이다. TX-02 와 BE-019 지문이 그 값을 쓴다 (OI-049).
		assertThat(row.get("classification_source")).isEqualTo("USER_INPUT");
	}

	@Test
	@DisplayName("원본 행이 없다 — source_record_id 가 NULL 이고 정규화 스윕이 집어가지 않는다")
	void hasNoSourceRecord() {
		var view = service.create(BUSINESS, null, monthlyRent());

		assertThat(rowOf(view.plannedId()).get("source_record_id")).isNull();
		// 스윕은 source_record 에서 출발한다. 원본이 없으면 그 조회에 등장할 수 없다.
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.source_record"
				+ " WHERE business_id = ?", Integer.class, BUSINESS)).isZero();
	}

	@Test
	@DisplayName("예정일은 expected_at 이다 — occurred_at 은 확정 이벤트의 자리다")
	void usesExpectedAtNotOccurredAt() {
		var view = service.create(BUSINESS, null, monthlyRent());

		Map<String, Object> row = rowOf(view.plannedId());
		assertThat(row.get("occurred_at")).isNull();
		assertThat(row.get("expected_at")).isNotNull();
		assertThat(view.plannedAt()).isEqualTo(LocalDate.of(2026, 10, 25));
	}

	@Test
	@DisplayName("반복 규칙이 recurrence_rule 에 남고 되읽힌다 — FIN-I01 필드 이름과 같다")
	void keepsRecurrenceRule() {
		var view = service.create(BUSINESS, null, monthlyRent());

		assertThat(view.recurrence()).isNotNull();
		assertThat(view.recurrence().dayOfMonth()).isEqualTo(25);
		assertThat(view.recurrence().frequency()).isEqualTo("MONTHLY");
		assertThat(view.recurrence().invalidDayPolicy()).isEqualTo("LAST_CALENDAR_DAY");
		assertThat(rowOf(view.plannedId()).get("is_one_time")).isEqualTo(false);

		// 필드 이름이 계약과 같아야 나중에 반복 흐름으로 낼 때 변환이 없다.
		String raw = (String) jdbc.queryForList("SELECT recurrence_rule::text AS r"
				+ " FROM financial.cash_flow_event WHERE public_id = ?", view.plannedId())
				.get(0).get("r");
		assertThat(raw).contains("dayOfMonth").contains("effectiveFrom").contains("invalidDayPolicy");
	}

	@Test
	@DisplayName("반복이 없으면 일회성이다 (FR-NORM-012 · BR-029)")
	void oneTimeWhenNoRecurrence() {
		var view = service.create(BUSINESS, null, oneTimePurchase());

		assertThat(view.recurrence()).isNull();
		assertThat(rowOf(view.plannedId()).get("is_one_time")).isEqualTo(true);
	}

	@Test
	@DisplayName("분류를 고르지 않으면 UNKNOWN 이다 — 추측하지 않는다 (FR-NORM-009)")
	void unknownCategoryWhenNotChosen() {
		var view = service.create(BUSINESS, null, new PlannedCashFlow(
				Direction.OUT, 100_000L, LocalDate.of(2026, 11, 1), null, null, null));

		assertThat(view.category()).isEqualTo("UNKNOWN");
	}

	@Test
	@DisplayName("수집 거래는 이 API 로 고칠 수 없다 — OBSERVED 원본 금액 변경 차단")
	void cannotTouchObservedEvent() {
		String observedId = insertObserved();

		assertThatThrownBy(() -> service.update(BUSINESS, STORE, observedId, monthlyRent()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
		assertThatThrownBy(() -> service.delete(BUSINESS, STORE, observedId))
				.isInstanceOf(BusinessException.class);

		// 금액이 그대로다. 막았다는 것과 바꾸고 되돌린 것은 다르다.
		assertThat(rowOf(observedId).get("amount")).hasToString("777000");
	}

	@Test
	@DisplayName("타 사업장의 예정은 404 다 — 403 이 아니다 (NFR-007)")
	void otherBusinessIsNotFound() {
		var theirs = service.create(OTHER_BUSINESS, null, monthlyRent());

		assertThatThrownBy(() -> service.find(BUSINESS, STORE, theirs.plannedId()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
		assertThat(service.list(BUSINESS, null)).isEmpty();
	}

	@Test
	@DisplayName("수정은 전체 교체다 — 반복을 빼면 일회성이 된다")
	void updateReplacesWholeItem() {
		var created = service.create(BUSINESS, null, monthlyRent());

		var updated = service.update(BUSINESS, null, created.plannedId(), oneTimePurchase());

		assertThat(updated.recurrence()).isNull();
		assertThat(updated.amount()).isEqualTo(450_000L);
		assertThat(rowOf(created.plannedId()).get("is_one_time")).isEqualTo(true);
	}

	@Test
	@DisplayName("삭제하면 행이 사라진다 — 원본이 없어 보존할 근거가 없다")
	void deleteRemovesRow() {
		var created = service.create(BUSINESS, null, monthlyRent());

		service.delete(BUSINESS, null, created.plannedId());

		assertThat(service.list(BUSINESS, null)).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Integer.class, created.plannedId())).isZero();
	}

	@Test
	@DisplayName("매장 목록은 그 매장과 공용 예정을 함께 본다")
	void storeListIncludesSharedPlans() {
		service.create(BUSINESS, STORE, monthlyRent());
		service.create(BUSINESS, null, oneTimePurchase());

		assertThat(service.list(BUSINESS, STORE)).hasSize(2);
		assertThat(service.list(BUSINESS, null)).hasSize(2);
	}

	@Test
	@DisplayName("같은 사업장 다른 매장의 예정은 조회·수정·삭제 404, 원본 불변")
	void otherStoreIsNotFoundAndUnchanged() {
		var other = service.create(BUSINESS, OTHER_STORE, monthlyRent());
		var common = service.create(BUSINESS, null, oneTimePurchase());

		assertThat(service.list(BUSINESS, STORE)).extracting(PlannedCashFlowService.View::plannedId)
				.containsExactly(common.plannedId());
		assertThatThrownBy(() -> service.find(BUSINESS, STORE, other.plannedId()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
		assertThatThrownBy(() -> service.update(BUSINESS, STORE, other.plannedId(), oneTimePurchase()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
		assertThat(rowOf(other.plannedId()).get("amount")).hasToString("2200000");
		assertThatThrownBy(() -> service.delete(BUSINESS, STORE, other.plannedId()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
		assertThat(rowOf(other.plannedId()).get("amount")).hasToString("2200000");
		assertThat(service.find(BUSINESS, STORE, common.plannedId()).plannedId())
				.isEqualTo(common.plannedId());
	}

	@Test
	@DisplayName("같은 생성 키의 의미상 동일 요청은 원래 응답을 재생하고 다른 요청은 409")
	void createReceiptIsAtomicAndStable() {
		UUID key=UUID.fromString("4e2b8c1a-90c5-4d73-b41a-f78a316b7821");
		var first=service.create(BUSINESS, STORE, 7L, key, monthlyRent());
		service.update(BUSINESS, STORE, first.plannedId(), oneTimePurchase());
		var replay=service.create(BUSINESS, STORE, 7L, key, monthlyRent());
		assertThat(replay).isEqualTo(first);
		assertThatThrownBy(() -> service.create(BUSINESS, STORE, 7L, key, oneTimePurchase()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
		assertThat(service.list(BUSINESS, STORE)).hasSize(1);
		assertThat(service.create(BUSINESS, STORE, 7L, UUID.randomUUID(), monthlyRent()).plannedId())
				.isNotEqualTo(first.plannedId());
	}

	@Test
	@DisplayName("삭제 후 같은 키 재시도는 삭제된 원래 응답을 재생하고 다시 만들지 않는다")
	void deletedCreateStillReplaysReceipt() {
		UUID key=UUID.fromString("4e2b8c1a-90c5-4d73-b41a-f78a316b7822");
		var original=service.create(BUSINESS, STORE, 7L, key, oneTimePurchase());
		service.delete(BUSINESS, STORE, original.plannedId());
		assertThat(service.create(BUSINESS, STORE, 7L, key, oneTimePurchase())).isEqualTo(original);
		assertThat(service.list(BUSINESS, STORE)).isEmpty();
		assertThat(service.create(BUSINESS, STORE, 8L, key, oneTimePurchase()).plannedId())
				.isNotEqualTo(original.plannedId());
	}

	@Test
	@DisplayName("동시 생성 재시도도 하나의 예정과 하나의 영수증만 남긴다")
	void concurrentCreateHasSingleEvent() throws Exception {
		UUID key=UUID.fromString("4e2b8c1a-90c5-4d73-b41a-f78a316b7823");
		CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
		try(var pool=Executors.newFixedThreadPool(2)){
			var requests=java.util.stream.IntStream.range(0,2).mapToObj(i->CompletableFuture.supplyAsync(()->{
				ready.countDown();
				try{start.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}
				return service.create(BUSINESS,STORE,7L,key,monthlyRent());
			},pool)).toList();
			ready.await();start.countDown();
			assertThat(requests.get(0).get().plannedId()).isEqualTo(requests.get(1).get().plannedId());
		}
		assertThat(service.list(BUSINESS,STORE)).hasSize(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.planned_cash_flow_receipt WHERE business_id=?",Integer.class,BUSINESS)).isEqualTo(1);
	}

	@Test
	@DisplayName("Twin 동결 행이 참조한 예정은 삭제 409이고 동결 행은 유지된다")
	void referencedPlanCannotBeDeleted() {
		var created=service.create(BUSINESS, STORE, monthlyRent());
		long eventPk=jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event WHERE public_id=?",Long.class,created.plannedId());
		jdbc.update("INSERT INTO financial.financial_twin(business_id,store_id,created_at,updated_at) VALUES(?,?,now(),now())",BUSINESS,STORE);
		long twinPk=jdbc.queryForObject("SELECT financial_twin_id FROM financial.financial_twin WHERE business_id=? AND store_id=?",Long.class,BUSINESS,STORE);
		jdbc.update("INSERT INTO financial.financial_twin_version(financial_twin_id,version_no,as_of_at,current_cash_balance,generation_reason,created_at,unclassified_transaction_count,unmatched_settlement_count,public_id) VALUES(?,1,now(),0,'INITIAL_SYNC',now(),0,0,?)",twinPk,"snv_planned_test_"+BUSINESS);
		long versionPk=jdbc.queryForObject("SELECT twin_version_id FROM financial.financial_twin_version WHERE financial_twin_id=?",Long.class,twinPk);
		jdbc.update("INSERT INTO financial.financial_twin_cash_flow(twin_version_id,source_cash_flow_event_id,event_type,direction,amount,flow_status,affects_cash_balance,created_at) VALUES(?,?,'USER_PLANNED','OUT',2200000,'PLANNED',true,now())",versionPk,eventPk);
		assertThatThrownBy(() -> service.delete(BUSINESS, STORE, created.plannedId()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> {
							assertThat(e.errorCode()).isEqualTo(ErrorCode.PLANNED_CASHFLOW_REFERENCED);
							assertThat(e.errorCode().message()).doesNotContain("거래 제외");
						});
		assertThat(rowOf(created.plannedId()).get("amount")).hasToString("2200000");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_cash_flow WHERE source_cash_flow_event_id=?",Integer.class,eventPk)).isEqualTo(1);
	}

	@Test
	@DisplayName("거래 분류 감사 행이 참조한 예정도 삭제 409, 감사 행 불변")
	void auditedPlanCannotBeDeleted() {
		var created=service.create(BUSINESS, STORE, oneTimePurchase());
		long eventPk=jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event WHERE public_id=?",Long.class,created.plannedId());
		jdbc.update("""
				INSERT INTO financial.transaction_classification_change
				(cash_flow_event_id,change_kind,before_is_excluded,before_classification_source,before_user_confirmed,
				 after_is_excluded,after_classification_source,after_user_confirmed,actor_user_id,changed_at)
				VALUES (?,'INDIVIDUAL_EDIT',false,'USER_INPUT',true,false,'USER_INPUT',true,7,now())
				""",eventPk);
		assertThatThrownBy(() -> service.delete(BUSINESS, STORE, created.plannedId()))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.PLANNED_CASHFLOW_REFERENCED));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.transaction_classification_change WHERE cash_flow_event_id=?",Integer.class,eventPk)).isEqualTo(1);
		assertThat(rowOf(created.plannedId()).get("amount")).hasToString("450000");
	}

	@Test
	@DisplayName("MVP 밖 주기는 거절한다 — 월간으로 바꾸거나 조용히 제외하지 않는다")
	void rejectsUnsupportedFrequency() {
		assertThatThrownBy(() -> new RecurrenceRule("WEEKLY", 1, 25,
				LocalDate.of(2026, 10, 1), null, RecurrenceRule.LAST_CALENDAR_DAY))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> RecurrenceRule.monthly(32, LocalDate.of(2026, 10, 1), null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("금액은 절댓값이다 — 방향은 direction 이 표현한다 (FR-NORM-003)")
	void rejectsNegativeAmount() {
		assertThatThrownBy(() -> new PlannedCashFlow(Direction.OUT, -1L,
				LocalDate.of(2026, 10, 25), null, null, null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("Twin 입력 지문이 바뀐다 — 켜면 반영된다는 근거 (BE-019 스위치는 꺼져 있다)")
	void changesTwinInputFingerprint() {
		String before = inputs.read(TwinScope.shared(BUSINESS)).fingerprint();

		var created = service.create(BUSINESS, null, monthlyRent());
		String afterCreate = inputs.read(TwinScope.shared(BUSINESS)).fingerprint();

		service.delete(BUSINESS, null, created.plannedId());
		String afterDelete = inputs.read(TwinScope.shared(BUSINESS)).fingerprint();

		assertThat(afterCreate).as("등록이 지문을 바꾼다").isNotEqualTo(before);
		assertThat(afterDelete).as("삭제도 지문을 바꾼다").isNotEqualTo(afterCreate);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private static PlannedCashFlow monthlyRent() {
		return new PlannedCashFlow(Direction.OUT, 2_200_000L, LocalDate.of(2026, 10, 25),
				TransactionCategory.FIXED_OPEX, "월세",
				RecurrenceRule.monthly(25, LocalDate.of(2026, 10, 1), null));
	}

	private static PlannedCashFlow oneTimePurchase() {
		return new PlannedCashFlow(Direction.OUT, 450_000L, LocalDate.of(2026, 11, 10),
				TransactionCategory.FACILITY, "냉장고 교체", null);
	}

	private String insertObserved() {
		String publicId = "cfe_observed_" + BUSINESS;
		jdbc.update("""
				INSERT INTO financial.cash_flow_event
				  (business_id, source_record_id, event_type, direction, amount, flow_status,
				   occurred_at, source_type, affects_cash_balance, is_excluded, is_one_time,
				   classification_source, user_confirmed, review_status, public_id,
				   created_at, updated_at)
				VALUES (?, NULL, 'POS_SALE', 'IN', 777000, 'OBSERVED',
				        now(), 'POS', false, false, false,
				        'UNCLASSIFIED', false, 'NONE', ?, now(), now())
				""", BUSINESS, publicId);
		return publicId;
	}

	private Map<String, Object> rowOf(String publicId) {
		return jdbc.queryForList("SELECT * FROM financial.cash_flow_event WHERE public_id = ?",
				publicId).get(0);
	}
}
