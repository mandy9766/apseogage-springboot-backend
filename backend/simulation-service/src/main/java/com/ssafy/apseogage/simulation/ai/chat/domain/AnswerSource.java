package com.ssafy.apseogage.simulation.ai.chat.domain;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 답변 근거 하나 ({@code AI-11} 응답의 {@code sources[]}).
 *
 * <p><b>내부 PK 를 담지 않는다.</b> {@code reference} 는 {@code public_id} 또는 버전
 * 번호다 (API 공통규약 §5) — 이 값이 사용자 화면의 "원본 보기"로 흘러간다.
 *
 * <p>{@code navigation} 의 링크를 서버가 만들지 않는다. 화면 경로는 프런트 라우팅이고,
 * 서버가 문자열로 만들면 라우팅을 바꿀 때마다 배포가 묶인다. 프런트가
 * {@code resourceType} + {@code referenceId} 로 만든다.
 *
 * @param sourceId     응답 안에서만 유효한 출처 ID. {@code metrics[].sourceIds} 가 이걸 가리킨다
 * @param type         근거 종류
 * @param label        화면 표시 이름
 * @param resourceType 원본 자원 종류 (`FINANCIAL_TWIN` / `SIMULATION_RESULT` / `SCENARIO`)
 * @param referenceId  원본 식별자. 공개 ID 또는 버전 번호. 외부 자료면 {@code null}
 * @param version      원본 버전. 없으면 {@code null}
 * @param external     외부 자료의 제공 기관·기준 지역·기간·갱신 시점.
 *                     {@code STORE}·{@code PLAN} 이면 {@code null}
 */
public record AnswerSource(
		String sourceId,
		SourceType type,
		String label,
		String resourceType,
		String referenceId,
		Long version,
		External external) {

	public AnswerSource {
		Objects.requireNonNull(sourceId, "sourceId");
		Objects.requireNonNull(type, "type");
		if (type == SourceType.EXTERNAL && external == null) {
			// 계약이 EXTERNAL 일 때 provider·dataset·region·period·updatedAt·retrievedAt 을
			// 필수로 정의한다 (ai.md §AI-11). 값 없이 EXTERNAL 을 만들면 그 필수 필드가
			// 조용히 null 로 나가고, 사용자는 어느 지역·어느 기간 자료인지 모른 채
			// 숫자만 본다 — BR-045 가 정확히 그것을 금지한다.
			throw new IllegalArgumentException("EXTERNAL 출처는 제공 기관·지역·기간이 있어야 한다");
		}
		if (type != SourceType.EXTERNAL && external != null) {
			throw new IllegalArgumentException("내부 출처에 외부 자료 증적을 붙이지 않는다");
		}
	}

	/**
	 * 외부 자료의 증적 ({@code BR-045}).
	 *
	 * <p>"제공 기관·지역·기간·갱신 시점을 표시하고 연결되지 않은 지표를 추정해 채우지
	 * 않는다" — 이 record 의 필드가 그 요구의 저장 형태다.
	 *
	 * <p>{@code navigationHref} 는 <b>적재 시 참조 테이블에 저장한 고정 URL</b>이다.
	 * 계약이 못박는다 — "{@code navigation.href} 는 Backend 가 생성한 허용된 내부 경로
	 * 또는 외부 제공기관 URL 만 반환하며 LLM 이 임의 URL 을 만들지 못하게 한다."
	 *
	 * @param provider       제공 기관
	 * @param dataset        자료명
	 * @param regionCode     기준 지역 코드 (행정동코드)
	 * @param regionName     기준 지역 이름
	 * @param periodFrom     기준 기간 시작일
	 * @param periodTo       기준 기간 종료일
	 * @param updatedAt      원자료 갱신 시각
	 * @param retrievedAt    조회 시각
	 * @param stale          기준 시점보다 오래된 자료인가. {@code freshness} 의 판정값
	 * @param navigationHref 원본 페이지 URL
	 */
	public record External(
			String provider,
			String dataset,
			String regionCode,
			String regionName,
			LocalDate periodFrom,
			LocalDate periodTo,
			OffsetDateTime updatedAt,
			OffsetDateTime retrievedAt,
			boolean stale,
			String navigationHref) {

		public External {
			Objects.requireNonNull(provider, "provider");
			Objects.requireNonNull(dataset, "dataset");
			Objects.requireNonNull(regionCode, "regionCode");
		}

		/** 계약의 {@code sources[].freshness}. */
		public String freshness() {
			return stale ? "STALE" : "CURRENT";
		}
	}

	/** 내 가게 금융 근거. Twin 버전이 식별자다. */
	public static AnswerSource store(String sourceId, long twinVersion) {
		return new AnswerSource(sourceId, SourceType.STORE, "내 가게 금융 데이터",
				"FINANCIAL_TWIN", null, twinVersion, null);
	}

	/**
	 * 계산 결과 근거. 프런트는 결과 화면으로 보낸다.
	 */
	public static AnswerSource plan(
			String sourceId, String label, String publicId, Long scenarioVersion) {
		return new AnswerSource(sourceId, SourceType.PLAN,
				label == null ? "저장 계획" : label,
				"SIMULATION_RESULT", publicId, scenarioVersion, null);
	}

	/**
	 * 계획 자체가 근거일 때. 프런트는 <b>계획 화면</b>으로 보낸다.
	 *
	 * <p>{@link #plan} 과 나눠 두는 이유: 둘 다 {@code SourceType.PLAN} 이지만
	 * {@code resourceType} 이 다르다. 하나로 묶어 {@code SIMULATION_RESULT} 로 고정하면,
	 * "겨울 확장 계획 기준입니다" 라는 근거를 눌렀을 때 존재하지 않는 결과 화면으로 간다.
	 */
	public static AnswerSource scenario(
			String sourceId, String label, String publicId, Long scenarioVersion) {
		return new AnswerSource(sourceId, SourceType.PLAN,
				label == null ? "저장 계획" : label,
				"SCENARIO", publicId, scenarioVersion, null);
	}

	/**
	 * 외부 상권 근거.
	 *
	 * <p>{@code resourceType}·{@code referenceId}·{@code version} 은 {@code null} 이다 —
	 * 계약이 "{@code sources[].reference} 는 EXTERNAL 이면 null" 로 정의한다. 우리
	 * 테이블의 PK 를 외부 자료의 식별자인 것처럼 내보내지 않는다.
	 *
	 * <p>{@code label} 은 사용자가 근거를 알아볼 문구다 — "성수2가3동 · 한식음식점" 처럼
	 * 지역과 업종을 담는다. 어느 동네·어느 업종과 비교했는지가 답변의 전제이기 때문이다.
	 */
	/**
	 * 최근 알림 ({@code ALERT_READ}, Spec C2). 알림은 내 가게에 대한 탐지 기록이다.
	 *
	 * <p>{@code referenceId} 를 두지 않는다 — 여러 알림을 한 출처로 묶었고, 화면은
	 * 알림 목록으로 보낸다.
	 */
	public static AnswerSource alerts(String sourceId) {
		return new AnswerSource(sourceId, SourceType.STORE, "최근 알림",
				"ALERT", null, null, null);
	}

	public static AnswerSource commercialArea(String sourceId, String label, External external) {
		Objects.requireNonNull(external, "external");
		return new AnswerSource(sourceId, SourceType.EXTERNAL,
				label == null ? "외부 상권 자료" : label,
				null, null, null, external);
	}
}
