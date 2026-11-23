package com.ssafy.apseogage.simulation.backtest.infrastructure;

import com.ssafy.apseogage.simulation.backtest.domain.BusinessDayCalendar;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SEED 12개월 Fixture 읽기 (QA-009 Spec §핵심설계 5, FR-DATA-021).
 *
 * <p><b>이 클래스는 {@code infrastructure} 에 있다.</b> 파일을 직접 읽고 Spring 의
 * {@code ClassPathResource} 와 Jackson 에 의존하므로 도메인이 아니다 — {@code backtest.domain} 의
 * 다섯 계산 클래스는 이미 읽힌 값만 인자로 받는다({@code ArchitectureRulesTest} 가 강제한다).
 *
 * <p><b>Twin 을 거치지 않는다.</b> FIN-I01 서버 구현이 없고(financial-service {@code twin/} 은
 * {@code .gitkeep} 뿐), 골든 Twin({@code financial-twin.json})은 {@code asOfDate=2026-08-31}
 * 이후 값만 있어 학습·검증 구간(2025-09~2026-08)에 기여하지 않는다. 대신
 * {@code normalized/cash-flow-events.json}(이미 OBSERVED/EXPECTED/PLANNED 로 분류된 현금흐름,
 * BR-002)과 {@code calendar.json}·{@code raw/accounts.json} 을 직접 읽는다.
 *
 * <p><b>읽는 세 파일은 전부 manifest SHA-256 검증을 통과해야 한다</b>(INF-003, NFR-004).
 * financial-service 의 {@code SeedFixtureLoader} 는 {@code scope=INPUT} 만 검증하지만, 여기서는
 * {@code scope} 와 무관하게 <b>실제로 읽는 파일</b>을 검증한다 — 그 중
 * {@code normalized/cash-flow-events.json} 은 manifest 상 {@code GOLDEN} 이면서 이 서비스의
 * 런타임 입력이라는 어긋난 상태이고(OQ-052 미결), 검증까지 빠지면 "복사본도 SHA-256 을 통과한다"는
 * INF-003 의 담보가 이 경로에서만 사라진다.
 *
 * <p>{@code MonthlyProjectionInput} 을 이 클래스가 만들지 않는다. 이 클래스는 "이 Fixture 에
 * 무슨 데이터가 있는가" 만 답한다.
 */
public final class BacktestSeedDataset {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final YearMonth periodStart;
	private final YearMonth periodEnd;
	private final BusinessDayCalendar calendar;
	private final long combinedOpeningBalance;
	/**
	 * 파일에 적힌 순서 그대로의 현금흐름 사건. 날짜별로 미리 합치지 않는다 — 합치면
	 * {@code status}(BR-002)가 사라져 {@link #entriesUpTo} 가 분류를 다시 찍어야 한다.
	 */
	private final List<SeedEvent> events;

	private BacktestSeedDataset(YearMonth periodStart, YearMonth periodEnd, BusinessDayCalendar calendar,
			long combinedOpeningBalance, List<SeedEvent> events) {
		this.periodStart = periodStart;
		this.periodEnd = periodEnd;
		this.calendar = calendar;
		this.combinedOpeningBalance = combinedOpeningBalance;
		this.events = List.copyOf(events);
	}

	/** Fixture 한 줄. {@code origin} 은 Fixture 의 {@code status} 를 그대로 옮긴 것이다. */
	private record SeedEvent(LocalDate date, long amount, CashflowEntry.Origin origin) {
	}

	/**
	 * @param seedVersion 예: {@code "1.0.0"}. Fixture 가 없거나 형식이 다르거나 manifest 해시가
	 *     어긋나면 {@link IllegalStateException} — 접수 계층이 {@code INSUFFICIENT_DATA_PERIOD} 로 옮긴다
	 */
	public static BacktestSeedDataset load(String seedVersion) {
		JsonNode manifest = readJson(seedVersion, "manifest.json");
		JsonNode calendarJson = readVerifiedJson(seedVersion, manifest, "calendar.json");
		JsonNode accountsJson = readVerifiedJson(seedVersion, manifest, "raw/accounts.json");
		JsonNode eventsDoc = readVerifiedJson(seedVersion, manifest, "normalized/cash-flow-events.json");

		DayOfWeek weeklyClosedDay = DayOfWeek.valueOf(calendarJson.path("weeklyClosedDay").asText());
		Set<LocalDate> closedDates = new HashSet<>();
		for (JsonNode c : calendarJson.path("closedDates")) {
			closedDates.add(LocalDate.parse(c.path("date").asText()));
		}
		BusinessDayCalendar calendar = new BusinessDayCalendar(weeklyClosedDay, closedDates);

		long combinedOpeningBalance = 0L;
		for (JsonNode account : accountsJson.path("cashAccounts")) {
			combinedOpeningBalance = Math.addExact(combinedOpeningBalance, account.path("openingBalance").asLong());
		}

		LocalDate periodStartDate = LocalDate.parse(eventsDoc.path("period").path("start").asText());
		LocalDate periodEndDate = LocalDate.parse(eventsDoc.path("period").path("end").asText());

		List<SeedEvent> events = new ArrayList<>();
		for (JsonNode event : eventsDoc.path("events")) {
			events.add(new SeedEvent(
					LocalDate.parse(event.path("date").asText()),
					event.path("amount").asLong(),
					origin(event.path("status").asText())));
		}

		return new BacktestSeedDataset(YearMonth.from(periodStartDate), YearMonth.from(periodEndDate),
				calendar, combinedOpeningBalance, events);
	}

	/**
	 * Fixture 의 {@code status} 를 {@link CashflowEntry.Origin} 으로 옮긴다. 두 값 도메인은 철자까지
	 * 같다(CLAUDE.md §14) — 그래도 {@code valueOf} 를 그냥 부르지 않고 모르는 값을 명시적으로 거절한다.
	 * 분류는 Financial 이 하는 판정이고(BR-002), Simulation 이 여기서 임의로 덮어쓰면 같은 사건이
	 * 계층마다 다른 상태를 갖게 된다.
	 */
	private static CashflowEntry.Origin origin(String status) {
		try {
			return CashflowEntry.Origin.valueOf(status);
		} catch (IllegalArgumentException unknown) {
			throw new IllegalStateException("SEED Fixture 에 모르는 현금흐름 status 가 있다: " + status, unknown);
		}
	}

	public YearMonth periodStart() {
		return periodStart;
	}

	public YearMonth periodEnd() {
		return periodEnd;
	}

	public BusinessDayCalendar calendar() {
		return calendar;
	}

	/** {@code baseDate} 시점(기간 시작일) 잔액 — 계좌별 {@code openingBalance} 합계다. */
	public long combinedOpeningBalance() {
		return combinedOpeningBalance;
	}

	/**
	 * {@code cutoffInclusive} 까지의 현금흐름을 {@link CashflowEntry} 로 변환한다 — 학습 입력.
	 *
	 * <p>{@code eventId} 는 담지 않는다({@code null}) — 정규화 Fixture 의 {@code sourceRecordId} 를
	 * 그대로 옮기면 이 패키지가 원본 소스 식별자를 외부에 노출하는 통로가 된다. {@code
	 * MonthlyProjectionInput} 의 중복 검사는 {@code eventId} 가 {@code non-null} 일 때만 보므로
	 * 이 필드가 비어 있어도 계약을 어기지 않는다.
	 */
	public List<CashflowEntry> entriesUpTo(LocalDate cutoffInclusive) {
		Objects.requireNonNull(cutoffInclusive, "cutoffInclusive");
		List<CashflowEntry> entries = new ArrayList<>();
		for (SeedEvent event : events) {
			if (!event.date().isAfter(cutoffInclusive)) {
				entries.add(new CashflowEntry(event.date(), Money.of(event.amount()), event.origin()));
			}
		}
		return List.copyOf(entries);
	}

	/**
	 * {@code from}~{@code to}(포함) 구간의 일별 순현금흐름 — 벤치마크 계산의 입력.
	 *
	 * <p>반환 맵은 <b>날짜 오름차순으로 고정</b>한다. (2026-09-16 정정 — 이전 주석은 "HashMap 계열은
	 * JVM 실행마다 순회 순서가 SALT로 달라진다"고 적었으나 사실이 아니다. SALT 는
	 * {@code Map.of}/{@code Map.copyOf} 같은 {@code ImmutableCollections} 에만 적용되고, 일반
	 * {@code HashMap}·{@code LocalDate.hashCode()} 는 값 기반이라 순회 순서가 실행마다 바뀌지 않는다
	 * — 직접 3회 반복 실행해 확인했다. 이전 필드가 {@code Map.copyOf} 를 썼던 것은 실재하는 문제였고
	 * {@code TreeMap} 도 여전히 정당하다(순서를 코드 구조로 고정해 우연에 의존하지 않는다, NFR-001) —
	 * 다만 그 근거를 정확한 이유로 바꾼다.)</p>
	 */
	public Map<LocalDate, Long> dailyNetCashFlow(LocalDate from, LocalDate to) {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
		Map<LocalDate, Long> result = new java.util.TreeMap<>();
		for (SeedEvent event : events) {
			if (!event.date().isBefore(from) && !event.date().isAfter(to)) {
				result.merge(event.date(), event.amount(), Math::addExact);
			}
		}
		return Collections.unmodifiableMap(new LinkedHashMap<>(result));
	}

	/**
	 * 복사본이 정본과 같은 바이트인지 확인한 뒤 파싱한다 (INF-003, FR-DATA-022, NFR-004).
	 * manifest 에 항목이 없으면 거절한다 — 항목을 지운 manifest 가 검증을 통과하면 검증이 아니다.
	 */
	private static JsonNode readVerifiedJson(String seedVersion, JsonNode manifest, String relativePath) {
		String expected = null;
		for (JsonNode file : manifest.path("files")) {
			if (relativePath.equals(file.path("path").asText())) {
				expected = file.path("sha256").asText();
				break;
			}
		}
		if (expected == null || expected.isBlank()) {
			throw new IllegalStateException(
					"manifest 에 해시가 없는 SEED 파일은 읽지 않는다: " + relativePath);
		}

		byte[] bytes = readBytes(seedVersion, relativePath);
		String actual = sha256Hex(bytes);
		if (!expected.equals(actual)) {
			// 값 자체는 싣지 않는다 — 해시는 민감정보가 아니지만, 어긋난 사실과 어느 파일인지로 충분하다.
			throw new IllegalStateException(
					"SEED Fixture 가 manifest 해시와 다르다: " + relativePath);
		}
		return parse(seedVersion + "/" + relativePath, bytes);
	}

	private static JsonNode readJson(String seedVersion, String relativePath) {
		return parse(seedVersion + "/" + relativePath, readBytes(seedVersion, relativePath));
	}

	private static byte[] readBytes(String seedVersion, String relativePath) {
		String location = "seed/" + seedVersion + "/" + relativePath;
		try (InputStream in = new ClassPathResource(location).getInputStream()) {
			return in.readAllBytes();
		} catch (IOException e) {
			throw new IllegalStateException("SEED Fixture 를 읽을 수 없다: " + location, e);
		}
	}

	private static JsonNode parse(String label, byte[] bytes) {
		try {
			return JSON.readTree(bytes);
		} catch (UncheckedIOException | IllegalArgumentException e) {
			throw new IllegalStateException("SEED Fixture 형식이 올바르지 않다: seed/" + label, e);
		}
	}

	private static String sha256Hex(byte[] bytes) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
			StringBuilder hex = new StringBuilder(digest.length * 2);
			for (byte b : digest) {
				hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException("SHA-256 을 쓸 수 없다", impossible);
		}
	}
}
