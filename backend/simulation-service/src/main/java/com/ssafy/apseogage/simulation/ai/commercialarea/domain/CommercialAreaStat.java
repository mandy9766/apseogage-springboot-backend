package com.ssafy.apseogage.simulation.ai.commercialarea.domain;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 행정동 × 업종 × 분기의 상권 집계 하나.
 *
 * <p>{@code simulation.commercial_area_stat} 한 행이다. 서울시 상권분석서비스
 * 추정매출-행정동({@code VwsmAdstrdSelngW})과 점포-행정동({@code VwsmAdstrdStorW})을
 * 같은 기준 분기로 합친 결과다.
 *
 * <p><b>평균을 필드로 갖지 않는다.</b> {@link #averageMonthlySales()} 로 그때 계산한다 —
 * 저장하면 분모(점포수)가 바뀔 때 조용히 틀린 값이 남는다.
 *
 * @param adminDongCode             행정동코드
 * @param adminDongName             행정동 이름. {@code sources[].region.name}
 * @param serviceIndustryCode       서울시 서비스업종코드
 * @param serviceIndustryName       업종 이름
 * @param baseYearQuarter           매출의 기준 분기
 * @param totalSalesAmount          분기 총매출. 원 단위 정수
 * @param totalSalesCount           분기 매출건수
 * @param storeCount                동종업종 점포수. 평균의 분모. 자료가 없으면 {@code null}
 * @param storeCountBaseYearQuarter 점포수의 기준 분기. 매출과 다를 수 있다
 * @param sourceUpdatedAt           원자료 갱신 시각. {@code sources[].updatedAt}
 * @param dataset                   출처 메타데이터
 */
public record CommercialAreaStat(
		String adminDongCode,
		String adminDongName,
		String serviceIndustryCode,
		String serviceIndustryName,
		YearQuarter baseYearQuarter,
		long totalSalesAmount,
		long totalSalesCount,
		Integer storeCount,
		YearQuarter storeCountBaseYearQuarter,
		OffsetDateTime sourceUpdatedAt,
		CommercialAreaDataset dataset) {

	public CommercialAreaStat {
		Objects.requireNonNull(adminDongCode, "adminDongCode");
		Objects.requireNonNull(serviceIndustryCode, "serviceIndustryCode");
		Objects.requireNonNull(baseYearQuarter, "baseYearQuarter");
		Objects.requireNonNull(dataset, "dataset");
	}

	/**
	 * 점포 하나의 <b>월</b>평균 매출.
	 *
	 * <p>원자료는 분기 총액이므로 점포수와 3으로 나눈다. 월 단위로 맞추는 이유는
	 * 비교 대상인 내 가게 지표가 월별이기 때문이다 ({@code FIN-I02} {@code monthly[]}).
	 *
	 * <p><b>점포수가 0이거나 없으면 {@code null} 이다.</b> 0으로 나누지 않고 1로도
	 * 바꾸지 않는다 — 분모를 지어내면 근거 없는 확정값이 된다 ({@code BR-045}).
	 *
	 * <p>원 단위 정수로 내린다 (CLAUDE.md §14). 버림이라 평균이 실제보다 크지 않다.
	 */
	public Long averageMonthlySales() {
		if (storeCount == null || storeCount <= 0) {
			return null;
		}
		return totalSalesAmount / storeCount / YearQuarter.MONTHS_PER_QUARTER;
	}

	/**
	 * 점포당 월평균 매출을 <b>반올림</b>한 값 — 상권 인사이트(순위·추세·2호점)가 쓴다
	 * (Spec 2026-09-27-chat-agent-and-area-insights "정수 반올림").
	 *
	 * <p>점포수가 0이거나 없으면 {@code null} 이다 — {@link #averageMonthlySales()} 와 같은 이유.
	 */
	public Long roundedMonthlySalesPerStore() {
		if (storeCount == null || storeCount <= 0) {
			return null;
		}
		return java.math.BigDecimal.valueOf(totalSalesAmount)
				.divide(java.math.BigDecimal.valueOf((long) storeCount * YearQuarter.MONTHS_PER_QUARTER),
						0, java.math.RoundingMode.HALF_UP)
				.longValueExact();
	}

	/**
	 * 점포수 기준 분기가 매출 기준 분기와 다른가.
	 *
	 * <p>다르면 평균의 분자와 분모가 다른 시점이다. 숨기지 않고 답변의
	 * {@code limitations} 에 남긴다 (Spec §핵심 설계 4).
	 */
	public boolean hasQuarterMismatch() {
		return storeCountBaseYearQuarter != null
				&& !storeCountBaseYearQuarter.equals(baseYearQuarter);
	}
}
