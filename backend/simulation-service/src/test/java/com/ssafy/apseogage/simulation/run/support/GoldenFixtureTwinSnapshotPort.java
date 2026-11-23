package com.ssafy.apseogage.simulation.run.support;

import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA-003 Phase B — INF-003 골든 Fixture(seedVersion=1.0.0)를 Worker 의 Twin 입력으로 그대로
 * 돌려주는 스텁 (docs/specs/2026-09-15-simulation-card-wiring-and-result-regression.md §구현범위 4,
 * 원안 docs/specs/2026-09-11-golden-regression-phase-b.md).
 *
 * <p>{@link com.ssafy.apseogage.simulation.engine.domain.GoldenScenarioRegressionTest}(Phase A)가
 * Engine 을 직접 호출해 검증한 것과 <b>같은 golden 파일</b>을 이번엔 Worker→DB 경로로 흘려보내
 * 저장값을 대조한다. Fixture 를 고치지 않는다(INF-003 동결 범위) — 이 클래스는 읽기만 한다.
 *
 * <p>{@link #useCase(String)}로 SCENARIO 케이스를 고르면, 그 다음 {@code fetchProjectionInputs}
 * 호출부터 twin 기본 흐름 + 그 케이스의 엔트리를 합쳐 돌려준다.
 */
public class GoldenFixtureTwinSnapshotPort implements TwinSnapshotPort {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static final JsonNode TWIN = read("golden/financial-twin.json");
	private static final JsonNode CASE_INPUTS = read("golden/scenario-inputs.json").path("cases");
	private static final JsonNode BASELINE = read("golden/baseline-result.json");

	/** Phase A(GoldenScenarioRegressionTest)와 같은 기준일 — {@code baseline-result.json.engineContract.baseDate}. */
	public static final LocalDate BASE_DATE =
			LocalDate.parse(BASELINE.path("engineContract").path("baseDate").asText());

	public static final long STORE_ID = TWIN.path("storeId").asLong();
	public static final long TWIN_VERSION_ID = 90_001L;
	public static final Money MINIMUM_RESERVE = Money.of(TWIN.path("minimumReserve").asLong());
	public static final Money OPENING_BALANCE = Money.of(TWIN.path("openingBalance").asLong());
	private static final LocalDate BALANCE_AS_OF = LocalDate.parse(TWIN.path("asOfDate").asText());

	private volatile List<CashflowEntry> caseEntries = List.of();
	private final AtomicInteger fetchCount = new AtomicInteger();

	/** SCENARIO 케이스 하나를 고른다. 이후 조회는 twin 기본 흐름 + 이 케이스 엔트리를 합친다. */
	public void useCase(String caseId) {
		JsonNode input = caseOf(CASE_INPUTS, caseId);
		caseEntries = entriesOf(input.path("entries"));
	}

	public int fetchCount() {
		return fetchCount.get();
	}

	/** 케이스마다 독립적으로 "1 Run = 1 Twin fetch"(CLAUDE.md §6)를 확인하려면 호출 전에 0으로 되돌린다. */
	public void resetFetchCount() {
		fetchCount.set(0);
	}

	@Override
	public ProjectionInputs fetchProjectionInputs(
			long businessId, long storeId, long twinVersion, Money minimumReserve, String requestId,
			Long requestedByUserId) {
		fetchCount.incrementAndGet();

		List<CashflowEntry> entries = new ArrayList<>(entriesOf(TWIN.path("entries")));
		entries.addAll(caseEntries);

		DailyLedgerInput daily = new DailyLedgerInput(storeId, twinVersion, BASE_DATE, BALANCE_AS_OF,
				OPENING_BALANCE, minimumReserve, "HIGH", List.of(), entries);

		YearMonth baseMonth = YearMonth.from(BASE_DATE);
		MonthlyProjectionInput monthly = new MonthlyProjectionInput(storeId, twinVersion, BASE_DATE, BALANCE_AS_OF,
				OPENING_BALANCE, OPENING_BALANCE, Money.ZERO, Money.ZERO,
				minimumReserve, null, baseMonth.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries);

		return new ProjectionInputs(daily, monthly, TWIN_VERSION_ID);
	}

	private static List<CashflowEntry> entriesOf(JsonNode node) {
		List<CashflowEntry> entries = new ArrayList<>();
		for (JsonNode entry : node) {
			entries.add(new CashflowEntry(
					LocalDate.parse(entry.path("date").asText()),
					Money.of(entry.path("amount").asLong()),
					CashflowEntry.Origin.valueOf(entry.path("origin").asText())));
		}
		return entries;
	}

	private static JsonNode caseOf(JsonNode cases, String caseId) {
		for (JsonNode node : cases) {
			if (caseId.equals(node.path("caseId").asText())) {
				return node;
			}
		}
		throw new AssertionError("골든 파일에 사례가 없다: " + caseId);
	}

	private static JsonNode read(String relativePath) {
		String location = "seed/1.0.0/" + relativePath;
		try (InputStream in = GoldenFixtureTwinSnapshotPort.class.getClassLoader().getResourceAsStream(location)) {
			Objects.requireNonNull(in, "classpath 에 골든 픽스처가 없다: " + location);
			return MAPPER.readTree(in);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	@TestConfiguration
	public static class Config {

		@Bean
		@Primary
		public GoldenFixtureTwinSnapshotPort goldenFixtureTwinSnapshotPort() {
			return new GoldenFixtureTwinSnapshotPort();
		}
	}
}
