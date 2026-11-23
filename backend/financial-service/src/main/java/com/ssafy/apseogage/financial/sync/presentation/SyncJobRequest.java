package com.ssafy.apseogage.financial.sync.presentation;

import com.ssafy.apseogage.financial.sync.domain.SyncType;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * SYNC-01 요청 본문.
 *
 * <h2>{@code businessId} 가 여기 없다</h2>
 * 범위는 헤더가 정본이다 ({@code InternalContext}, {@code OQ-013}). 본문에서 받으면
 * 클라이언트가 남의 사업장을 지정할 수 있고, 1~4단계가 DB 조건절까지 끌고 내려간 격리가
 * <b>제일 바깥에서 뚫린다.</b>
 *
 * <h2>{@code enum} 으로 받는다</h2>
 * 모르는 {@code syncType} 이 오면 Jackson 이 {@code HttpMessageNotReadableException} 을 던지고
 * {@code GlobalExceptionHandler} 가 {@code 400 VALIDATION_ERROR} 로 바꾼다 (sync.md §4).
 * {@code String} 으로 받아 직접 파싱하면 그 처리를 또 써야 한다.
 *
 * @param syncType {@code INITIAL} 또는 {@code INCREMENTAL}
 * @param dataSourceIds 대상 소스의 공개 식별자. <b>미지정 시 전체</b> (sync.md §1).
 *     빈 배열도 미지정과 같게 다룬다 — 클라이언트가 "전체" 를 두 가지로 표현할 수 있게 두면
 *     한쪽만 처리하는 코드가 생긴다
 */
public record SyncJobRequest(
		@NotNull SyncType syncType,
		List<String> dataSourceIds) {
}
