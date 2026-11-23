package com.ssafy.apseogage.financial.integration.infrastructure.posfile;

import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import com.ssafy.apseogage.financial.integration.domain.PosPaymentMethod;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportResult.InvalidRow;
import com.ssafy.apseogage.financial.integration.domain.Won;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 표준 POS 파일 파서 — 실제 POS 연동이 불가할 때의 대체 경로 (FR-DATA-005).
 *
 * <p>"실제 연동이 불가해도 표준 파일로 전체 흐름을 수행할 수 있다" 를 만족시키는 경로다.
 * 스키마는 우리가 정의하므로 제공자 사정과 무관하게 확정되어 있다
 * ({@code docs/integration/capability-matrix.md} §3.2).
 *
 * <p>{@code import_file.file_type = POS_SALES} 로 적재한다.
 *
 * <h2>파일 형식</h2>
 * UTF-8 CSV (BOM 허용). 헤더는 한국어가 정본이고 영문 별칭도 받는다.
 * 열 순서는 상관하지 않는다 — 사용자가 엑셀에서 열을 옮길 수 있기 때문이다.
 *
 * <h2>검증 (FR-DATA-010)</h2>
 * 부분 실패를 전체 실패로 바꾸지 않는다. 정상 행과 오류 행을 함께 돌려준다.
 * 값을 보정하지 않는다 — 순매출이 계산과 다르면 <b>파일 값을 보존</b>하고 오류로 남긴다.
 */
public class StandardPosFileParser {

	/** 정본(한국어) → 별칭 목록. 별칭에 영문 camelCase 를 넣는다. */
	private static final Map<String, List<String>> COLUMNS = Map.of(
			"영업일자", List.of("salesdate", "date"),
			"결제수단", List.of("paymentmethod", "method"),
			"총매출금액", List.of("grosssalesamount", "gross"),
			"취소금액", List.of("cancelamount", "cancel"),
			"환불금액", List.of("refundamount", "refund"),
			"순매출금액", List.of("netsalesamount", "net"),
			"주문건수", List.of("ordercount", "orders"),
			"영업여부", List.of("isbusinessday", "businessday"),
			"매장코드", List.of("storecode", "store"));

	private static final List<String> REQUIRED = List.of("영업일자", "결제수단", "총매출금액", "주문건수");

	public List<String> requiredColumns() {
		return REQUIRED;
	}

	/**
	 * @param defaultStoreCode 파일에 매장코드 열이 없을 때 쓸 값.
	 *                         {@code pos_daily_sales.store_id} 가 NOT NULL 이라 필수다
	 */
	public Result parse(Long businessId, String defaultStoreCode, InputStream content) {
		return parse(businessId, defaultStoreCode, content, false);
	}

	/** Public file scope comes only from the selected authorized store, never from a merchant code. */
	public Result parsePublicFile(Long businessId, InputStream content) {
		return parse(businessId, "SELECTED_STORE", content, true);
	}

	public record Columns(List<String> missing, List<String> unknown) {}
	public Columns columns(String headerLine) {
		String[] header = strictCsv(stripBom(headerLine));
		Map<String, Integer> index = headerIndex(header);
		Set<Integer> known = new HashSet<>(index.values());
		List<String> unknown = new ArrayList<>();
		for (int i=0; i<header.length; i++) if (!known.contains(i)) unknown.add(header[i].trim());
		return new Columns(REQUIRED.stream().filter(c -> !index.containsKey(c)).toList(), List.copyOf(unknown));
	}

	private Result parse(Long businessId, String defaultStoreCode, InputStream content, boolean publicFile) {
		if (businessId == null) {
			throw new IllegalArgumentException("businessId 는 필수다 — 데이터 격리는 조회 시점에 강제한다");
		}

		List<NormalizedPosDailySales> valid = new ArrayList<>();
		List<ParsedRow> sourceRows = new ArrayList<>();
		List<InvalidRow> invalid = new ArrayList<>();
		int total = 0;
		// DB 의 유일 키는 pos_daily_sales_daily_uq
		// (data_source_id, store_id, sales_date, payment_method) 다.
		// data_source_id 는 Import 한 건 안에서 고정이므로 여기서는 나머지 셋으로 본다.
		//
		// 매장을 빼고 (일자, 결제수단) 만 보면 매장이 다른 행이 중복으로 지워진다 —
		// 한 파일에 여러 매장이 들어오는 것은 정상이고, DB 는 그 둘을 서로 다른 행으로 받는다.
		Set<String> seen = new HashSet<>();

		try (BufferedReader reader = new BufferedReader(new InputStreamReader(content, StandardCharsets.UTF_8))) {
			String headerLine = reader.readLine();
			if (headerLine == null) {
				return new Result(valid, List.of(new InvalidRow(0, null, "빈 파일이다")), 0);
			}
			Map<String, Integer> index;
			int columnCount;
			try {
				String[] header = strictCsv(stripBom(headerLine));
				columnCount = header.length;
				index = headerIndex(header);
			}
			catch (RowException e) {
				return new Result(List.of(), List.of(new InvalidRow(0, e.column, e.getMessage())), 0);
			}

			List<String> missing = REQUIRED.stream().filter(c -> !index.containsKey(c)).toList();
			if (!missing.isEmpty()) {
				return new Result(List.of(),
						List.of(new InvalidRow(0, String.join(", ", missing), "필수 열이 없다")), 0);
			}

			String line;
			int rowNumber = 0;
			int sourceLineNumber = 1;
			while ((line = reader.readLine()) != null) {
				sourceLineNumber++;
				if (line.isBlank()) {
					continue;
				}
				rowNumber++;
				total++;
				int resultRowNumber=publicFile?sourceLineNumber:rowNumber;
				try {
					String[] cells = strictCsv(line);
					if (cells.length != columnCount) {
						throw new RowException(null, "헤더와 데이터의 열 수가 다르다");
					}
					String merchant = cell(index, cells, "매장코드");
					if (publicFile && merchant != null && !merchant.isBlank()) {
						throw new RowException("매장코드", "매장 코드의 소유를 확인할 수 없습니다. 매장코드를 비우면 선택한 매장에 저장됩니다.");
					}
					NormalizedPosDailySales row = toRow(businessId, defaultStoreCode, index, cells);
					String key = row.storeCode() + "|" + row.salesDate() + "|" + row.paymentMethod();
					if (!seen.add(key) && !publicFile) {
						invalid.add(new InvalidRow(resultRowNumber, "매장코드, 영업일자, 결제수단",
								"같은 매장·일자·결제수단이 두 번 있다"));
						continue;
					}
					valid.add(row);
					sourceRows.add(new ParsedRow(resultRowNumber, sourceLineNumber, line, row));
				}
				catch (RowException e) {
					invalid.add(new InvalidRow(resultRowNumber, e.column, e.getMessage()));
				}
			}
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		return new Result(valid, invalid, total, sourceRows);
	}

	private NormalizedPosDailySales toRow(Long businessId, String defaultStoreCode, Map<String, Integer> index,
			String[] cells) {
		LocalDate salesDate = date(cell(index, cells, "영업일자"));
		PosPaymentMethod method = paymentMethod(cell(index, cells, "결제수단"));
		long gross = amount(cell(index, cells, "총매출금액"), "총매출금액");
		long cancel = optionalAmount(cell(index, cells, "취소금액"), "취소금액");
		long refund = optionalAmount(cell(index, cells, "환불금액"), "환불금액");
		int orderCount = count(cell(index, cells, "주문건수"));
		boolean businessDay = businessDay(cell(index, cells, "영업여부"));

		String storeCode = cell(index, cells, "매장코드");
		if (storeCode == null || storeCode.isBlank()) {
			storeCode = defaultStoreCode;
		}
		if (storeCode == null || storeCode.isBlank()) {
			// pos_daily_sales.store_id 가 NOT NULL 이다. 매장을 못 정하면 적재할 수 없다.
			throw new RowException("매장코드", "매장을 정할 수 없다 — 파일에 매장코드 열이 없고 연결에 매장이 여럿이다");
		}

		long computedNet;
		try {
			computedNet = Math.subtractExact(Math.subtractExact(gross, cancel), refund);
		}
		catch (ArithmeticException e) {
			throw new RowException("금액", "차감 금액이 원 단위 정수 범위를 벗어난다");
		}
		String netCell = cell(index, cells, "순매출금액");
		long net = computedNet;
		if (netCell != null && !netCell.isBlank()) {
			net = amount(netCell, "순매출금액");
			if (net != computedNet) {
				// 파일 값을 고치지 않는다. 어느 쪽이 맞는지 우리가 알 수 없다 (FR-DATA-006).
				throw new RowException("순매출금액", "순매출금액이 총매출-취소-환불 과 다르다");
			}
		}
		if (gross < 0 || cancel < 0 || refund < 0 || net < 0) {
			throw new RowException("금액", "음수 금액이 있다");
		}

		return new NormalizedPosDailySales(businessId, ProviderCode.MOCK, storeCode, salesDate, method,
				gross, cancel, refund, net, orderCount, businessDay);
	}

	// ────────────────────────────────────────────────────────────

	private Map<String, Integer> headerIndex(String[] cells) {
		Map<String, String> aliasToCanonical = new HashMap<>();
		COLUMNS.forEach((canonical, aliases) -> {
			aliasToCanonical.put(normalize(canonical), canonical);
			aliases.forEach(alias -> aliasToCanonical.put(normalize(alias), canonical));
		});

		Map<String, Integer> index = new HashMap<>();
		for (int i = 0; i < cells.length; i++) {
			String canonical = aliasToCanonical.get(normalize(cells[i]));
			if (canonical != null) {
				if (index.putIfAbsent(canonical, i) != null) {
					throw new RowException(canonical, "같은 항목의 헤더가 두 번 있다");
				}
			}
		}
		return index;
	}

	private static String normalize(String raw) {
		return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s_-]", "");
	}

	private static String stripBom(String line) {
		return line.startsWith("﻿") ? line.substring(1) : line;
	}

	/** POS 집계의 한 행은 한 물리 줄이다. 깨진 인용부를 제거해 다른 값으로 읽지 않는다. */
	private static String[] strictCsv(String line) {
		boolean quoted = false;
		boolean closed = false;
		boolean start = true;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (quoted) {
				if (c == '"') {
					if (i + 1 < line.length() && line.charAt(i + 1) == '"') i++;
					else { quoted = false; closed = true; }
				}
			}
			else if (c == ',') { start = true; closed = false; }
			else if (c == '"' && start) { quoted = true; start = false; }
			else if (c == '"' || closed) { throw new RowException(null, "CSV 따옴표 형식이 올바르지 않다"); }
			else { start = false; }
		}
		if (quoted) throw new RowException(null, "CSV 따옴표가 닫히지 않았다");
		return splitCsv(line);
	}

	/** 따옴표 안의 쉼표를 지킨다. 엑셀이 내보낸 CSV 를 그대로 받기 위해서다. */
	public static String[] splitCsv(String line) {
		List<String> cells = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (c == '"') {
				if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
					current.append('"');
					i++;
				}
				else {
					quoted = !quoted;
				}
			}
			else if (c == ',' && !quoted) {
				cells.add(current.toString());
				current.setLength(0);
			}
			else {
				current.append(c);
			}
		}
		cells.add(current.toString());
		return cells.toArray(new String[0]);
	}

	private static String cell(Map<String, Integer> index, String[] cells, String column) {
		Integer position = index.get(column);
		if (position == null || position >= cells.length) {
			return null;
		}
		return cells[position].trim();
	}

	private static LocalDate date(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new RowException("영업일자", "영업일자가 비어 있다");
		}
		String value = raw.trim();
		try {
			// YYYY-MM-DD 가 정본이고 YYYYMMDD 도 받는다. 엑셀에서 서식이 풀려 나오는 형태다.
			return value.length() == 8 && value.chars().allMatch(Character::isDigit)
					? LocalDate.parse(value.substring(0, 4) + "-" + value.substring(4, 6) + "-" + value.substring(6))
					: LocalDate.parse(value);
		}
		catch (DateTimeParseException e) {
			throw new RowException("영업일자", "날짜 형식이 아니다 (YYYY-MM-DD)");
		}
	}

	private static PosPaymentMethod paymentMethod(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new RowException("결제수단", "결제수단이 비어 있다");
		}
		return switch (raw.trim().toUpperCase(Locale.ROOT)) {
			case "CARD", "카드" -> PosPaymentMethod.CARD;
			case "CASH", "현금" -> PosPaymentMethod.CASH;
			case "EASY_PAY", "EASYPAY", "간편결제" -> PosPaymentMethod.EASY_PAY;
			case "DELIVERY_APP", "DELIVERY", "배달", "배달앱" -> PosPaymentMethod.DELIVERY_APP;
			case "OTHER", "기타" -> PosPaymentMethod.OTHER;
			// 모르는 값을 OTHER 로 삼키지 않는다. 사용자가 오타를 알아야 한다.
			default -> throw new RowException("결제수단", "알 수 없는 결제수단이다");
		};
	}

	private static long amount(String raw, String column) {
		try {
			return Won.fromText(raw);
		}
		catch (NumberFormatException e) {
			throw new RowException(column, "금액이 원 단위 정수가 아니다");
		}
	}

	private static long optionalAmount(String raw, String column) {
		return raw == null || raw.isBlank() ? 0L : amount(raw, column);
	}

	private static int count(String raw) {
		try {
			int count = Integer.parseInt(raw.trim());
			if (count < 0) throw new NumberFormatException();
			return count;
		}
		catch (RuntimeException e) {
			throw new RowException("주문건수", "주문건수가 0 이상의 정수가 아니다");
		}
	}

	private static boolean businessDay(String raw) {
		if (raw == null || raw.isBlank()) {
			return true;
		}
		return switch (raw.trim().toUpperCase(Locale.ROOT)) {
			case "N", "NO", "FALSE", "휴무" -> false;
			case "Y", "YES", "TRUE" -> true;
			default -> throw new RowException("영업여부", "영업 여부가 Y/N 형식이 아니다");
		};
	}

	/** 행 단위 실패. 파일 전체를 실패시키지 않는다. */
	private static class RowException extends RuntimeException {
		private final String column;

		RowException(String column, String message) {
			super(message);
			this.column = column;
		}
	}

	/** @param totalRowCount 헤더를 뺀 데이터 행 수 */
	public record Result(List<NormalizedPosDailySales> validRows, List<InvalidRow> invalidRows, int totalRowCount,
			List<ParsedRow> sourceRows) {
		public Result {
			validRows = List.copyOf(validRows);
			invalidRows = List.copyOf(invalidRows);
			sourceRows = List.copyOf(sourceRows);
		}

		public Result(List<NormalizedPosDailySales> validRows, List<InvalidRow> invalidRows, int totalRowCount) {
			this(validRows, invalidRows, totalRowCount, List.of());
		}
	}

	/** 원본 행 문자열에는 줄바꿈이 포함되지 않는다. 행 번호는 헤더/빈 줄을 포함한 파일 위치다. */
	public record ParsedRow(int rowNumber, int sourceLineNumber, String rawLine, NormalizedPosDailySales value) { }
}
