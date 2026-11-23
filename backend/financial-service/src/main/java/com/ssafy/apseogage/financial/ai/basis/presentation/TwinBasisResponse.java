package com.ssafy.apseogage.financial.ai.basis.presentation;

import com.ssafy.apseogage.financial.ai.basis.infrastructure.TwinBasisReader;
import java.time.OffsetDateTime;

/**
 * {@code FIN-I04} 응답 본문.
 *
 * <p><b>금액 필드가 하나도 없다.</b> 담을 자리가 없어야 실수로도 나가지 않는다 —
 * {@code FIN-I01}(계산 입력)·{@code FIN-I02}(설명 근거)와 책임이 겹치지 않게 하는
 * 유일한 구조적 장치다.
 *
 * <p>내부 PK({@code twin_version_id})도 담지 않는다. 소비자가 필요로 하는 것은
 * <b>버전 번호</b>다 ({@code OQ-014}) — PK 를 주면 그것이 계약을 넘나들기 시작한다.
 *
 * @param latest    최신 확정 Twin 의 기준. 없으면 응답 자체가 {@code 409} 다
 * @param requested 요청한 {@code versionId} 의 기준. 주지 않았으면 {@code null}
 */
public record TwinBasisResponse(Version latest, Version requested) {

	/**
	 * 한 Twin 버전의 기준.
	 *
	 * @param twinVersion    계약의 {@code twinVersion}. {@code version_no} 다
	 * @param asOf           데이터 기준 시각 ({@code +09:00})
	 * @param sourceSyncedAt 원천 동기화 시각. {@code requested} 에서는 항상 {@code null}
	 */
	public record Version(long twinVersion, OffsetDateTime asOf, OffsetDateTime sourceSyncedAt) {
	}

	public static TwinBasisResponse of(
			TwinBasisReader.Version latest, TwinBasisReader.Version requested) {

		return new TwinBasisResponse(version(latest), version(requested));
	}

	private static Version version(TwinBasisReader.Version source) {
		return source == null
				? null
				: new Version(source.versionNo(), source.asOf(), source.sourceSyncedAt());
	}
}
