package com.ssafy.apseogage.financial.transaction.domain;

import java.util.Objects;

/**
 * 변환의 출처가 되는 {@code source_record} 한 행 — 변환기가 알아야 하는 것만.
 *
 * <p>{@code cash_flow_event} 가 원본으로 되짚어갈 수 있어야 한다는 완료 기준을 이 record 가
 * 들고 다닌다 (FR-NORM-001). 엔티티를 넘기지 않는 이유는 변환기가 JPA 를 모르게 두면
 * 컨테이너 없이 매핑을 검증할 수 있기 때문이다.
 *
 * @param businessId     사업장. 모든 조회·수정의 격리 기준이다
 * @param storeId        매장. 사업자 공용 원본이면 {@code null} (V1 {@code store_id} 주석)
 * @param sourceRecordId 원본 행의 내부 식별자. {@code cash_flow_event.source_record_id} 가 된다
 * @param recordType     원본 종류. 어느 변환기가 맡는지를 정한다
 */
public record SourceRecordRef(
		long businessId,
		Long storeId,
		long sourceRecordId,
		SourceRecordType recordType) {

	public SourceRecordRef {
		Objects.requireNonNull(recordType, "recordType");
		if (businessId <= 0L) {
			throw new IllegalArgumentException("businessId 가 없다: " + businessId);
		}
		if (sourceRecordId <= 0L) {
			throw new IllegalArgumentException("sourceRecordId 가 없다: " + sourceRecordId);
		}
	}
}
