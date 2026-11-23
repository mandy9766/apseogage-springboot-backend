package com.ssafy.apseogage.financial.sync.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * 수집 목표 구간. {@code sync_job.range_start_at ~ range_end_at} 이 된다.
 *
 * <p>{@code from}·{@code to} 모두 <b>포함</b>이다 (제공자 API 가 {@code startDate}·{@code endDate}
 * 를 포함 구간으로 다룬다 — {@code SsafyFinancialAccountAdapter} 참고).
 *
 * <h2>36개월은 달력 기준이다</h2>
 * {@code baseDate.minusMonths(36)} 을 쓴다. {@code 365 × 3} 일이 아니다 (연결 기준 §1).
 * 윤일은 {@link LocalDate#minusMonths} 가 해당 월의 마지막 유효일로 보정한다 —
 * 2월 29일에서 36개월을 빼면 2월 28일이다. 직접 보정 코드를 쓰지 않는 이유가 이것이다.
 *
 * <p><b>기준일은 주입받는다.</b> 여기서 {@code LocalDate.now()} 를 부르면 접수와 재시도가
 * 다른 구간을 쓰게 된다 — "기준일은 Job 접수 시 고정하고 재시도도 같은 범위를 사용한다"
 * (연결 기준 §1). 시계를 읽는 것은 application 레이어이고 {@code ClockConfig} 의 {@code Clock} 을 받는다.
 *
 * <h2>36개월을 요청해도 그만큼 오지 않는다</h2>
 * SSAFY 는 계좌 개설일 이후만 준다. 실제로 받은 구간은 {@code TransactionSlice.window()}
 * ({@code CollectionWindow}) 가 따로 들고 오고, 모자란 앞 구간은 DS-01 의
 * {@code collectionGaps[PROVIDER_LIMIT]} 가 된다. <b>이 값은 "달라고 한 범위" 일 뿐이고
 * "확보한 범위" 가 아니다.</b> 둘을 섞으면 화면이 36개월을 수집한 것처럼 보인다.
 */
public record CollectionRange(LocalDate from, LocalDate to) {

	/**
	 * 최초 수집 상한. 달력 기준 3년이다 (연결 기준 §1, sync.md §1).
	 *
	 * <p><b>이 값이 정본이다.</b> {@code DataSourceAssembler.MAX_COLLECTION_MONTHS} 는
	 * 여기를 가리키는 별칭이다. 36개월은 <b>수집 정책</b>이고 DS-01 은 그 결과를 표시할 뿐이라
	 * 정본이 수집 쪽에 있어야 한다.
	 *
	 * <p>두 곳에 숫자를 따로 두면 수집이 실제로 요청한 하한과 DS-01 이 부족 기간을 재는 하한이
	 * 갈리고, 그러면 {@code collectionGaps[PROVIDER_LIMIT]} 가 우리가 달라고 한 적도 없는 구간을
	 * "제공자가 주지 않은 기간" 으로 그린다.
	 */
	public static final int MAX_MONTHS = 36;

	public CollectionRange {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
		if (to.isBefore(from)) {
			throw new IllegalArgumentException("수집 구간의 to 가 from 보다 앞이다: from=%s, to=%s".formatted(from, to));
		}
	}

	/**
	 * 최초 수집 구간 — 기준일 이전 최대 36개월.
	 *
	 * <p>호출자가 범위를 줄이는 파라미터는 없다 (sync.md §1 "호출자가 목표 범위를 줄이는
	 * 파라미터는 제공하지 않는다"). 그래서 이 메서드는 개월 수를 받지 않는다.
	 *
	 * @param baseDate 수집 기준일. 접수 시점에 고정한다
	 */
	public static CollectionRange initial(LocalDate baseDate) {
		Objects.requireNonNull(baseDate, "baseDate");
		return new CollectionRange(baseDate.minusMonths(MAX_MONTHS), baseDate);
	}

	/**
	 * 저장된 구간 끝에서 <b>확보한 마지막 날</b>을 얻는다 (S15P21A308-472).
	 *
	 * <p>{@code sync_job.range_end_at} 과 {@code data_source.collection_end_at} 은 구간 끝을
	 * <b>exclusive</b> 로 담는다 — {@code SyncJobWriteEntity.endOfDay()} 가 "그 날 + 1일 0시" 를
	 * 넣는다. 반면 이 레코드의 {@code to} 와 화면의 {@code collectedTo} 는 <b>inclusive</b> 인
	 * "마지막 날" 이다. 두 뜻이 다른데 값을 그대로 옮기면 하루가 밀린다.
	 *
	 * <p>밀린 하루는 조용히 끝나지 않는다. 증분 수집이 {@link #incremental} 의 미래 지점 방어에
	 * 걸려 {@code 400} 이 되고, 수집이 성공할 때마다 끝이 다시 하루 앞서므로 <b>영구히 반복</b>된다.
	 *
	 * <p>1나노를 빼서 경계를 되돌린다. 대출처럼 끝이 하루 중 시각인 값({@code recordLoanCollection}
	 * 은 {@code now} 를 넣는다)에서는 날짜가 바뀌지 않는다 — 이 환원은 경계에만 작용한다.
	 *
	 * @param collectionEndAt 저장된 구간 끝. {@code null} 이면 {@code null}
	 * @param zone 날짜를 세는 기준 시간대
	 */
	public static LocalDate lastCollectedDate(Instant collectionEndAt, ZoneId zone) {
		Objects.requireNonNull(zone, "zone");
		return collectionEndAt == null ? null : collectionEndAt.minusNanos(1).atZone(zone).toLocalDate();
	}

	/**
	 * 증분 수집 구간 — 마지막 성공 지점 이후.
	 *
	 * <p>{@code lastCollectedTo} 를 <b>그대로 시작일로 쓴다</b> (하루 뒤가 아니다).
	 * 제공자가 그 날의 거래를 나중에 추가·정정할 수 있고, 겹치는 하루는
	 * {@code source_record} 의 유니크가 흡수한다 — V1 주석이 이 방식을 이미 정해뒀다
	 * ("기획서 §17 Watermark + Overlap Window. 마지막 성공 시각보다 앞으로 당겨 조회한다").
	 *
	 * <p>수집 지점이 아직 없으면(최초 연결) 증분이 성립하지 않는다. 호출자가
	 * {@link #initial} 로 보내야 한다.
	 */
	public static CollectionRange incremental(LocalDate lastCollectedTo, LocalDate baseDate) {
		Objects.requireNonNull(lastCollectedTo, "lastCollectedTo");
		Objects.requireNonNull(baseDate, "baseDate");
		if (lastCollectedTo.isAfter(baseDate)) {
			throw new IllegalArgumentException(
					"마지막 수집 지점이 기준일보다 미래다 — 시계나 저장값이 틀렸다: last=%s, base=%s"
							.formatted(lastCollectedTo, baseDate));
		}
		return new CollectionRange(lastCollectedTo, baseDate);
	}
}
