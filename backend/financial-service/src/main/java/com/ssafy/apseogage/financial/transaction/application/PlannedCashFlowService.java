package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.domain.PlannedCashFlow;
import com.ssafy.apseogage.financial.transaction.domain.RecurrenceRule;
import com.ssafy.apseogage.financial.transaction.infrastructure.PlannedCashFlowRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 사용자 등록 예정 현금흐름 CRUD (BE-011 · FR-DATA-012 · TX-06~09).
 *
 * <h2>분석 제외는 여기서 하지 않는다</h2>
 * 티켓 문장은 "등록·수정·삭제하고 <b>원본 거래의 분석 제외 여부를 관리한다</b>" 지만,
 * 뒤쪽은 <b>TX-02 가 이미 한다</b> (박상은, BE-012-1 머지됨). 그쪽 계약의 요구사항 목록에
 * FR-DATA-013 이 적혀 있고 {@code excluded}·{@code excludeReason}·{@code applyScope} 에
 * 규칙 생성·되돌리기·감사 이력까지 구현돼 있다.
 *
 * <p>제외만 떼어 여기서 또 만들면 같은 컬럼을 두 경로가 갱신하고 그 감사 이력이 갈린다.
 * 이 클래스는 <b>사용자가 만든 예정</b>만 다룬다.
 *
 * <h2>수집 거래를 고칠 수 없다</h2>
 * 티켓의 처리·권한·예외가 "OBSERVED 원본 금액 변경은 차단한다" 다. 리포지터리의 모든
 * 문장에 {@code source_type = 'USER' AND flow_status = 'PLANNED'} 가 붙어 있어 수집 이벤트의
 * 공개 ID 를 넣어도 0행이 되고, 여기서 404 로 낸다.
 *
 * <h2>Twin 반영</h2>
 * 예정을 등록·수정·삭제하면 {@code TwinInputStateReader} 의 입력 지문이 바뀐다 — 그쪽
 * {@code flows} 성분에 {@code flow_status} 필터가 없어 {@code PLANNED} 도 들어간다.
 * <b>다만 새 Twin 버전이 자동으로 만들어지지는 않는다.</b>
 * {@code apseogage.twin.refresh.enabled} 가 api·batch 모두 {@code false} 이고, 그 스위치는
 * BE-019 소유다(시스템 FIN-I01 인증 계약 미결).
 *
 * <p>여기서 버전을 직접 만들지 않는다. 예정 하나 등록할 때마다 버전이 생기면
 * {@code version_no} 가 의미를 잃고, BE-019 가 만든 멱등·잠금 구조를 우회하게 된다
 * (BE-018 이 스케줄러를 두지 않은 것과 같은 이유).
 */
@Service
public class PlannedCashFlowService {

	/** 전 구간 KST. 예정일은 날짜라 시각으로 바꿀 때 시간대가 필요하다. */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final PlannedCashFlowRepository planned;
	private final ObjectMapper json;
	private final Clock clock;

	public PlannedCashFlowService(PlannedCashFlowRepository planned, ObjectMapper json,
			Clock clock) {
		this.planned = planned;
		this.json = json;
		this.clock = clock;
	}

	/** 조회·응답용 한 건. 반복 규칙은 저장된 JSON 을 그대로 되돌린 값이다. */
	public record View(String plannedId, String direction, long amount, LocalDate plannedAt,
			String category, String description, RecurrenceRule recurrence, boolean excluded,
			Instant createdAt, Instant updatedAt) {}

	/** TX-07 등록. */
	@Transactional
	public View create(long businessId, Long storeId, PlannedCashFlow command) {
		Instant now = clock.instant();
		String publicId = PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();

		planned.insert(businessId, storeId, publicId,
				command.direction().name(), command.amount(),
				atStartOfDay(command.plannedAt()),
				command.categoryOrUnknown().name(), command.description(),
				toJson(command.recurrence()), command.oneTime(), now);

		return find(businessId, storeId, publicId);
	}

	/** Durable TX-07 replay, serialized per actor/business/store/key and committed with the event. */
	@Transactional
	public View create(long businessId, long storeId, long actorUserId, UUID key, PlannedCashFlow command) {
		if(actorUserId<=0||key==null)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		PlannedCashFlow normalized=new PlannedCashFlow(command.direction(),command.amount(),command.plannedAt(),
				command.categoryOrUnknown(),command.description(),command.recurrence());
		String hash=hash(json.writeValueAsString(normalized));
		planned.lockCreate(businessId,storeId,actorUserId,key);
		var existing=planned.receipt(businessId,storeId,actorUserId,key);
		if(existing.isPresent()){
			if(!existing.get().requestHash().equals(hash))throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			return json.readValue(existing.get().responseSnapshot(),View.class);
		}
		View created=create(businessId,storeId,normalized);
		planned.saveReceipt(businessId,storeId,actorUserId,key,hash,json.writeValueAsString(created),clock.instant());
		return created;
	}

	private static String hash(String value){
		try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
		catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
	}

	/**
	 * TX-08 수정.
	 *
	 * <p>전체 교체다. 부분 수정을 지원하지 않는 이유는 반복 규칙 때문이다 — 반복을 없애는
	 * 것과 "이번 요청에 반복을 안 보냈다" 를 구분하려면 별도 표식이 필요한데, 그 규약을
	 * 계약에 새로 만들기보다 항목 전체를 다시 보내게 하는 편이 단순하다.
	 */
	@Transactional
	public View update(long businessId, Long storeId, String plannedId, PlannedCashFlow command) {
		Instant now = clock.instant();
		int updated = planned.update(businessId, storeId, plannedId,
				command.direction().name(), command.amount(),
				atStartOfDay(command.plannedAt()),
				command.categoryOrUnknown().name(), command.description(),
				toJson(command.recurrence()), command.oneTime(), now);

		if (updated == 0) {
			// 없거나 · 타 사업장이거나 · 수집 거래다. 셋을 구분해 알려주지 않는다 (NFR-007).
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		return find(businessId, storeId, plannedId);
	}

	/** TX-09 삭제. */
	@Transactional
	public void delete(long businessId, Long storeId, String plannedId) {
		try{
			if (planned.delete(businessId, storeId, plannedId) == 0) {
				throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
			}
		}catch(DataIntegrityViolationException e){
			Throwable root=e.getMostSpecificCause();
			if(root instanceof SQLException sql && "23503".equals(sql.getSQLState()))
				throw new BusinessException(ErrorCode.PLANNED_CASHFLOW_REFERENCED);
			throw e;
		}
	}

	/** TX-06 목록. 없으면 빈 배열이다. */
	@Transactional(readOnly = true)
	public List<View> list(long businessId, Long storeId) {
		return planned.findAll(businessId, storeId).stream().map(this::toView).toList();
	}

	/** 한 건. 범위에 없으면 404 다 — 403 은 그 행이 존재한다는 사실을 알려준다. */
	@Transactional(readOnly = true)
	public View find(long businessId, Long storeId, String plannedId) {
		return planned.find(businessId, storeId, plannedId)
				.map(this::toView)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
	}

	private View toView(PlannedCashFlowRepository.Row row) {
		return new View(row.publicId(), row.direction(), row.amount(),
				row.plannedAt() == null ? null : LocalDate.ofInstant(row.plannedAt(), KST),
				row.category(), row.description(), fromJson(row.recurrence()),
				row.excluded(), row.createdAt(), row.updatedAt());
	}

	/**
	 * 예정일을 그날 0시(KST)로 읽는다.
	 *
	 * <p>{@code expected_at} 이 {@code TIMESTAMPTZ} 인데 사용자는 날짜만 고른다. 시각을
	 * 지어내지 않고 그날의 시작으로 고정한다. UTC 로 잡으면 KST 기준 하루 전으로 보인다.
	 */
	private static Instant atStartOfDay(LocalDate date) {
		return date == null ? null : date.atStartOfDay(KST).toInstant();
	}

	private String toJson(RecurrenceRule rule) {
		return rule == null ? null : json.writeValueAsString(rule);
	}

	private RecurrenceRule fromJson(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		Map<String, Object> map = json.readValue(raw, new tools.jackson.core.type.TypeReference<>() {});
		return new RecurrenceRule(
				(String) map.get("frequency"),
				((Number) map.get("interval")).intValue(),
				((Number) map.get("dayOfMonth")).intValue(),
				date(map.get("effectiveFrom")),
				date(map.get("effectiveTo")),
				(String) map.get("invalidDayPolicy"));
	}

	private static LocalDate date(Object value) {
		return value == null ? null : LocalDate.parse(value.toString());
	}
}
