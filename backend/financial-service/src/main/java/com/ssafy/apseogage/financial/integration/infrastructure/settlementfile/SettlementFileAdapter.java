package com.ssafy.apseogage.financial.integration.infrastructure.settlementfile;

import com.ssafy.apseogage.financial.integration.domain.NormalizedSettlementExpectation;
import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportPort;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportResult;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportResult.InvalidRow;
import com.ssafy.apseogage.financial.integration.domain.Won;
import com.ssafy.apseogage.financial.integration.infrastructure.config.SettlementColumnProfile;
import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 카드·배달 정산 파일 파서 (real Adapter) — FR-DATA-008, FR-DATA-009, FR-DATA-010.
 *
 * <p>열 이름을 코드에 박지 않는다. {@link SettlementColumnProfile} 로 주입받아
 * 헤더가 맞는 프로파일을 고른다. 실제 샘플을 확보하기 전이라 프로파일 목록이
 * <b>비어 있고</b>, 그 상태에서는 "알려진 정산 파일 형식이 아니다" 로 되돌린다
 * (open-issues OI-002, OI-003).
 *
 * <p>이것이 이 Adapter 의 현재 정직한 상태다. 열 이름을 추측해 넣어 두면 헤더가 우연히
 * 맞는 순간 잘못된 열을 금액으로 읽고, 그 값이 Twin 과 Simulation 으로 흘러간다.
 *
 * <h2>형식</h2>
 * 지금은 UTF-8 CSV 만 읽는다. 실제 정산 내역은 {@code .xlsx} 로 내려오는 경우가 많고
 * 그때는 Apache POI 의존성 추가가 필요하다 — 샘플을 보고 정한다 (OI-016).
 */
public class SettlementFileAdapter implements SettlementImportPort {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final String DEFAULT_DATE_FORMAT = "yyyy-MM-dd";

	private final PaymentChannel channel;
	private final List<SettlementColumnProfile> profiles;

	public SettlementFileAdapter(PaymentChannel channel, List<SettlementColumnProfile> profiles) {
		this.channel = channel;
		this.profiles = profiles.stream().filter(p -> p.channel() == channel).toList();
	}

	@Override
	public ProviderCode provider() {
		return channel == PaymentChannel.DELIVERY
				? ProviderCode.DELIVERY_SETTLEMENT_FILE
				: ProviderCode.CARD_SETTLEMENT_FILE;
	}

	@Override
	public boolean real() {
		return true;
	}

	@Override
	public PaymentChannel channel() {
		return channel;
	}

	@Override
	public List<String> requiredColumns() {
		// 프로파일이 없으면 필수 열도 말할 수 없다. 빈 목록이 곧 "이 채널의 파일을 아직 못 읽는다" 다.
		return profiles.stream().flatMap(p -> p.requiredColumns().stream()).distinct().toList();
	}

	@Override
	public SettlementImportResult parse(Long businessId, String originalFileName, InputStream content) {
		if (businessId == null) {
			throw new IllegalArgumentException("businessId 는 필수다 — 데이터 격리는 조회 시점에 강제한다");
		}

		try (BufferedReader reader = new BufferedReader(new InputStreamReader(content, StandardCharsets.UTF_8))) {
			String headerLine = reader.readLine();
			if (headerLine == null) {
				return new SettlementImportResult(List.of(), List.of(new InvalidRow(0, null, "빈 파일이다")), 0);
			}
			Map<String, Integer> index = headerIndex(headerLine);

			SettlementColumnProfile profile = selectProfile(index);
			if (profile == null) {
				return new SettlementImportResult(List.of(), List.of(new InvalidRow(0, null, noProfileReason())), 0);
			}

			return parseRows(businessId, profile, index, reader);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private String noProfileReason() {
		if (profiles.isEmpty()) {
			return "이 채널의 정산 파일 형식이 아직 등록되지 않았다 "
					+ "(apseogage.integration.settlement.profiles 가 비어 있다 — open-issues OI-002/OI-003)";
		}
		return "알려진 정산 파일 형식이 아니다 — 등록된 프로파일: "
				+ profiles.stream().map(SettlementColumnProfile::name).toList();
	}

	private SettlementColumnProfile selectProfile(Map<String, Integer> index) {
		return profiles.stream()
				.filter(p -> p.requiredColumns().stream().allMatch(c -> index.containsKey(normalize(c))))
				.findFirst()
				.orElse(null);
	}

	private SettlementImportResult parseRows(Long businessId, SettlementColumnProfile profile,
			Map<String, Integer> index, BufferedReader reader) throws IOException {
		DateTimeFormatter dateFormat = strictFormatter(
				profile.dateFormat() == null || profile.dateFormat().isBlank()
						? DEFAULT_DATE_FORMAT
						: profile.dateFormat());

		List<NormalizedSettlementExpectation> valid = new ArrayList<>();
		List<InvalidRow> invalid = new ArrayList<>();
		int total = 0;
		int rowNumber = 0;
		String line;

		while ((line = reader.readLine()) != null) {
			if (line.isBlank()) {
				continue;
			}
			rowNumber++;
			total++;
			String[] cells = StandardPosFileParser.splitCsv(line);
			try {
				valid.add(toRow(businessId, profile, index, cells, dateFormat, rowNumber));
			}
			catch (RowException e) {
				invalid.add(new InvalidRow(rowNumber, e.column, e.getMessage()));
			}
		}
		return new SettlementImportResult(valid, invalid, total);
	}

	private NormalizedSettlementExpectation toRow(Long businessId, SettlementColumnProfile profile,
			Map<String, Integer> index, String[] cells, DateTimeFormatter dateFormat, int rowNumber) {

		long gross = amount(cell(index, cells, profile.grossColumn()), profile.grossColumn());
		long net = amount(cell(index, cells, profile.netColumn()), profile.netColumn());

		Map<String, Long> breakdown = new LinkedHashMap<>();
		long deduction = 0;
		for (String column : profile.deductionColumns() == null ? List.<String>of() : profile.deductionColumns()) {
			long value = amount(cell(index, cells, column), column);
			breakdown.put(column, value);
			deduction += value;
		}

		LocalDate settlementDate = date(cell(index, cells, profile.settlementDateColumn()),
				profile.settlementDateColumn(), dateFormat);
		LocalDate salesDate = optionalDate(index, cells, profile.salesDateColumn(), dateFormat);
		LocalDate periodStart = optionalDate(index, cells, profile.periodStartColumn(), dateFormat);
		LocalDate periodEnd = optionalDate(index, cells, profile.periodEndColumn(), dateFormat);

		NormalizedSettlementExpectation row = new NormalizedSettlementExpectation(
				businessId, provider(), channel,
				// 제공자가 정산 건 식별자를 주지 않는 경우가 많다. 없으면 null 로 두고
				// source_fingerprint 가 중복을 막는다 (field-mapping §1.2).
				null,
				salesDate, periodStart, periodEnd,
				gross, deduction, net,
				settlementDate.atTime(LocalTime.NOON).atZone(KST).toOffsetDateTime(),
				breakdown);

		if (gross < 0 || deduction < 0 || net < 0) {
			throw new RowException("금액", "음수 금액이 있다");
		}
		if (!row.amountsConsistent()) {
			// 어느 쪽도 보정하지 않는다. 셋 중 무엇이 맞는지 우리가 알 수 없다 (BR-045).
			throw new RowException(profile.netColumn(), "총액 - 공제액 이 실정산액과 다르다");
		}
		return row;
	}

	// ────────────────────────────────────────────────────────────

	private static Map<String, Integer> headerIndex(String headerLine) {
		String stripped = headerLine.startsWith("﻿") ? headerLine.substring(1) : headerLine;
		String[] cells = StandardPosFileParser.splitCsv(stripped);
		Map<String, Integer> index = new HashMap<>();
		for (int i = 0; i < cells.length; i++) {
			index.putIfAbsent(normalize(cells[i]), i);
		}
		return index;
	}

	private static String normalize(String raw) {
		return raw == null ? "" : raw.trim().toLowerCase().replaceAll("[\\s_-]", "");
	}

	private static String cell(Map<String, Integer> index, String[] cells, String column) {
		Integer position = index.get(normalize(column));
		if (position == null || position >= cells.length) {
			return null;
		}
		return cells[position].trim();
	}

	private static long amount(String raw, String column) {
		if (raw == null || raw.isBlank()) {
			// 비어 있는 값을 0 으로 읽지 않는다. 열을 잘못 잡았거나 파일이 잘린 것일 수 있다.
			throw new RowException(column, "금액이 비어 있다");
		}
		try {
			return Won.fromText(raw);
		}
		catch (NumberFormatException e) {
			throw new RowException(column, "금액이 원 단위 정수가 아니다");
		}
	}

	/**
	 * 존재하지 않는 날짜를 <b>거절하는</b> 포매터를 만든다.
	 *
	 * <p>{@link DateTimeFormatter#ofPattern(String)} 의 기본 해석은 {@code SMART} 다.
	 * {@code 2026-02-30} 을 오류로 보지 않고 <b>2026-02-28 로 조용히 당긴다.</b> 그러면
	 * 사용자가 파일에 적은 정산 예정일과 다른 현금 일정이 만들어진다 — 추정값을 확정
	 * 정산일처럼 쓰는 것이라 BR-045 위반이다.
	 *
	 * <p>그래서 {@code STRICT} 로 바꾸는데, 그냥 붙이면 <b>정상 날짜까지 거절한다.</b>
	 * {@code STRICT} 에서 {@code yyyy} 는 연대(era)와 함께 와야 하는 "연대 기준 연도" 라
	 * 연대 필드가 없는 {@code 2026-08-01} 이 파싱되지 않는다. 실제 연도를 뜻하는 패턴은
	 * {@code uuuu} 다.
	 *
	 * <p>프로파일 설정에는 사람이 익숙한 {@code yyyy-MM-dd} 를 그대로 쓰게 두고,
	 * 여기서 {@code u} 로 바꿔 컴파일한다. 설정을 쓰는 사람이 이 차이를 알 필요가 없다.
	 */
	/** 패턴 안의 리터럴 구간을 여는·닫는 문자. */
	private static final char QUOTE = "'".charAt(0);

	static DateTimeFormatter strictFormatter(String pattern) {
		return DateTimeFormatter.ofPattern(toProlepticYear(pattern))
				.withResolverStyle(ResolverStyle.STRICT);
	}

	/**
	 * 패턴의 {@code y} 를 {@code u} 로 바꾼다. 작은따옴표로 묶인 리터럴은 건드리지 않는다 —
	 * {@code "yyyy'년' MM'월'"} 같은 패턴에서 리터럴 안의 글자까지 바꾸면 안 된다.
	 */
	private static String toProlepticYear(String pattern) {
		StringBuilder out = new StringBuilder(pattern.length());
		boolean inLiteral = false;
		for (char c : pattern.toCharArray()) {
			if (c == QUOTE) {
				inLiteral = !inLiteral;
				out.append(c);
			}
			else {
				out.append(!inLiteral && c == 'y' ? 'u' : c);
			}
		}
		return out.toString();
	}

	private static LocalDate date(String raw, String column, DateTimeFormatter format) {
		if (raw == null || raw.isBlank()) {
			// expected_settlement_at 은 NOT NULL 이고, 없다고 우리가 계산해 채우면
			// 추정값이 확정 정산일처럼 보인다 (BR-045).
			throw new RowException(column, "정산 예정일이 비어 있다 — 추정해 채우지 않는다");
		}
		try {
			return LocalDate.parse(raw.trim(), format);
		}
		catch (DateTimeParseException e) {
			throw new RowException(column, "날짜를 읽을 수 없다 — 형식이 프로파일의 date-format 과 다르거나 존재하지 않는 날짜다");
		}
	}

	private static LocalDate optionalDate(Map<String, Integer> index, String[] cells, String column,
			DateTimeFormatter format) {
		if (column == null || column.isBlank()) {
			return null;
		}
		String raw = cell(index, cells, column);
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(raw.trim(), format);
		}
		catch (DateTimeParseException e) {
			throw new RowException(column, "날짜를 읽을 수 없다 — 형식이 프로파일의 date-format 과 다르거나 존재하지 않는 날짜다");
		}
	}

	private static class RowException extends RuntimeException {
		private final String column;

		RowException(String column, String message) {
			super(message);
			this.column = column;
		}
	}
}
