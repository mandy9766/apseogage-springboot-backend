package com.ssafy.apseogage.financial.integration.infrastructure.settlementfile;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** 쿠팡이츠 매출 파일의 사실 추출. 은행 입금이나 Import 반영 성공을 만들지 않는다. */
public final class CoupangEatsStatementParser {
	private static final String FORMAT = "COUPANG_EATS_IMAGE_V1";
	private static final Set<String> REQUIRED = Set.of("매출액/총금액", "매출액/주문금액", "매출액/결제금액",
		"서비스이용료/산정전/공급가액", "서비스이용료/산정전/부가세액", "서비스이용료/산정전/총액",
		"서비스이용료/산정후/공급가액", "서비스이용료/산정후/부가세액", "서비스이용료/산정후/총액",
		"광고비/공급가액", "광고비/부가세액", "광고비/총액",
		"정산금액/산정전/기본요금", "정산금액/산정전/프로모션", "정산금액/산정후", "환급액");
	private static final Set<String> MONEY_GROUPS = Set.of("매출액", "쿠폰", "중개이용료", "결제대행사수수료",
		"배달비", "즉시할인", "서비스이용료", "광고비", "정산금액");

	/** Date/시점 입력이 없는 파일 사실 추출 단계다. 결과를 EXPECTED/OBSERVED로 사용하면 안 된다. */
	public Result parse(byte[] content) {
		if (content == null || content.length == 0) return failure("", "UNSUPPORTED_FILE", "빈 파일입니다.");
		if (content.length > 20 * 1024 * 1024) return failure("", "LIMIT_EXCEEDED", "파일은 20 MiB까지 읽을 수 있습니다.");
		byte[] snapshot = content.clone();
		String hash = sha256(snapshot);
		try {
			XlsxImportGuard.check(snapshot);
			try (var book = new XSSFWorkbook(new ByteArrayInputStream(snapshot))) {
				checkResolvedText(book);
				List<Layout> layouts = new ArrayList<>();
				for (int i = 0; i < book.getNumberOfSheets(); i++) {
					if (book.isSheetHidden(i) || book.isSheetVeryHidden(i)) continue;
					Layout layout = findLayout(book.getSheetAt(i));
					if (layout != null) layouts.add(layout);
				}
				if (layouts.isEmpty()) return failure(hash, "UNSUPPORTED_HEADER", "이미지 기준 쿠팡이츠 매출 내역서 헤더가 필요합니다.");
				if (layouts.size() != 1) return failure(hash, "AMBIGUOUS_SHEET", "매출 내역서 시트를 하나로 구분해 주세요.");
				return readRows(hash, layouts.getFirst());
			}
		}
		catch (FormatProblem e) { return failure(hash, e.code, e.getMessage()); }
		catch (XlsxImportGuard.LimitExceeded e) { return failure(hash, "LIMIT_EXCEEDED", "엑셀의 크기·행·셀 제한을 초과했습니다."); }
		catch (Exception e) { return failure(hash, "UNSUPPORTED_FILE", "읽을 수 있는 XLSX 파일이 아닙니다. 암호화·매크로·손상된 파일은 지원하지 않습니다."); }
	}

	private static void checkResolvedText(XSSFWorkbook book) throws XlsxImportGuard.LimitExceeded {
		long characters = 0;
		// 작은 공유 문자열 테이블도 참조 횟수만큼 커질 수 있으므로 해석된 셀 전체를 제한한다.
		for (var sheet : book) for (var row : sheet) for (var cell : row) {
			String text = raw((XSSFCell) cell);
			if (text == null) continue;
			characters += text.length();
			if (text.length() > XlsxImportGuard.MAX_CELL_TEXT || characters > XlsxImportGuard.MAX_RESOLVED_TEXT) {
				throw new XlsxImportGuard.LimitExceeded();
			}
		}
	}

	private Layout findLayout(XSSFSheet sheet) {
		sheet.validateMergedRegions();
		for (int start = 0; start <= Math.min(29, sheet.getLastRowNum() - 2); start++) {
			Map<String, Integer> columns = new LinkedHashMap<>();
			boolean duplicate = false;
			for (int c = 0; c < 128; c++) {
				List<String> parts = new ArrayList<>();
				for (int r = start; r < start + 3; r++) {
					String text = headerText(sheet, r, c);
					if (!text.isEmpty() && (parts.isEmpty() || !parts.getLast().equals(text))) parts.add(text);
				}
				String path = String.join("/", parts);
				if (!path.isEmpty() && columns.putIfAbsent(path, c) != null) duplicate = true;
			}
			if (columns.keySet().containsAll(REQUIRED)) {
				if (duplicate) throw new FormatProblem("DUPLICATE_HEADER", "같은 상위/하위 헤더가 중복되어 열을 구분할 수 없습니다.");
				for (var merge : sheet.getMergedRegions()) {
					if (merge.getLastRow() >= start + 3) throw new FormatProblem("MERGED_DATA", "데이터 행의 병합 셀은 지원하지 않습니다.");
				}
				return new Layout(sheet, start + 3, columns);
			}
		}
		return null;
	}

	private static String headerText(XSSFSheet sheet, int row, int col) {
		int r = row; int c = col;
		for (CellRangeAddress merge : sheet.getMergedRegions()) {
			if (merge.isInRange(row, col)) { r = merge.getFirstRow(); c = merge.getFirstColumn(); break; }
		}
		XSSFCell cell = sheet.getRow(r) == null ? null : sheet.getRow(r).getCell(c);
		return cell != null && cell.getCellType() == CellType.STRING
			? cell.getStringCellValue().replaceAll("[\\s\\p{Z}]+", "") : "";
	}

	private Result readRows(String hash, Layout layout) {
		var sheet = layout.sheet();
		List<StatementRow> valid = new ArrayList<>();
		List<Problem> errors = new ArrayList<>();
		int count = 0;
		for (int r = layout.dataStart(); r <= sheet.getLastRowNum(); r++) {
			var row = sheet.getRow(r);
			if (row == null) continue;
			Map<String, String> source = new LinkedHashMap<>();
			MessageDigest canonical = sha256Digest();
			for (var cell : row) {
				String raw = raw((XSSFCell) cell);
				if (raw == null || raw.isBlank()) continue;
				String address = cell.getAddress().formatAsString();
				source.put(address, raw);
				canonical.update((address + ':' + cell.getCellType() + ':' + raw.length() + ':').getBytes(StandardCharsets.UTF_8));
				canonical.update(raw.getBytes(StandardCharsets.UTF_8));
				canonical.update((byte) ';');
			}
			if (source.isEmpty()) continue;
			if (++count > 10_000) return failure(hash, "LIMIT_EXCEEDED", "파일은 데이터 10,000행까지 읽을 수 있습니다.");
			Map<String, Long> amounts = new LinkedHashMap<>();
			try {
				if (source.values().stream().anyMatch(v -> Set.of("합계", "총계", "소계").contains(v.trim()))) {
					throw new RowProblem("", "SUMMARY_ROW", "합계 행은 개별 매출과 함께 반영하지 않습니다.");
				}
				for (var entry : layout.columns().entrySet()) {
					String key = entry.getKey();
					if (!moneyColumn(key)) continue;
					XSSFCell cell = row.getCell(entry.getValue());
					if (cell == null || cell.getCellType() == CellType.BLANK || (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank())) continue;
					amounts.put(key, money(cell, key));
				}
				if (!amounts.containsKey("매출액/주문금액")) throw new RowProblem("매출액/주문금액", "MISSING_AMOUNT", "매출 금액이 비어 있습니다.");
				if (!amounts.containsKey("정산금액/산정전/기본요금") && !amounts.containsKey("정산금액/산정전/프로모션")
					&& !amounts.containsKey("정산금액/산정후")) throw new RowProblem("정산금액", "MISSING_AMOUNT", "정산 금액이 모두 비어 있습니다.");
				checkTotal(amounts, "서비스이용료/산정전");
				checkTotal(amounts, "서비스이용료/산정후");
				checkTotal(amounts, "광고비");
				valid.add(new StatementRow(sheet.getSheetName(), r + 1, amounts, source,
					HexFormat.of().formatHex(canonical.digest()),
					List.of("BANK_DEPOSIT_DATE_REQUIRED", "SETTLEMENT_BASIS_REQUIRED")));
			}
			catch (RowProblem e) { errors.add(new Problem(sheet.getSheetName(), r + 1, e.column, e.code, e.getMessage())); }
		}
		if (count == 0) errors.add(new Problem(sheet.getSheetName(), 0, "", "EMPTY_DATA", "읽을 데이터 행이 없습니다."));
		return new Result(FORMAT, hash, valid, errors);
	}

	private static boolean moneyColumn(String key) {
		// 일회용컵처럼 이미지에 있으나 금액인지 확인되지 않은 필드는 sourceCells에만 보존한다.
		if (key.endsWith("/일회용컵")) return false;
		return key.equals("환급액") || MONEY_GROUPS.contains(key.split("/", 2)[0]);
	}

	private static String raw(XSSFCell cell) {
		return switch (cell.getCellType()) {
			case STRING -> cell.getStringCellValue();
			case FORMULA -> "=" + cell.getCellFormula();
			case BLANK, _NONE -> null;
			default -> cell.getRawValue();
		};
	}

	private static long money(XSSFCell cell, String column) {
		if (cell.getCellType() == CellType.FORMULA) throw new RowProblem(column, "FORMULA_NOT_ALLOWED", "금액 수식은 실행하거나 캐시 값으로 대체하지 않습니다.");
		try {
			long amount;
			if (cell.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(cell)) {
				amount = new BigDecimal(cell.getRawValue()).longValueExact();
			} else if (cell.getCellType() == CellType.STRING) {
				String text = cell.getStringCellValue().strip().replaceFirst("^[₩￦]\\s*", "").replaceFirst("\\s*원$", "");
				if (!text.matches("(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)")) throw new NumberFormatException();
				amount = Long.parseLong(text.replace(",", ""));
			} else throw new NumberFormatException();
			if (amount < 0) throw new NumberFormatException();
			return amount;
		} catch (NumberFormatException | ArithmeticException e) {
			throw new RowProblem(column, "INVALID_AMOUNT", "금액은 범위 내의 음수 아닌 원 단위 정수여야 합니다.");
		}
	}

	private static void checkTotal(Map<String, Long> amounts, String prefix) {
		Long supply = amounts.get(prefix + "/공급가액"), vat = amounts.get(prefix + "/부가세액"), total = amounts.get(prefix + "/총액");
		if (supply == null && vat == null && total == null) return;
		if (supply == null || vat == null || total == null) throw new RowProblem(prefix, "MISSING_AMOUNT", "비용의 공급가액·세액·합계 중 일부가 비어 있습니다.");
		try {
			if (Math.addExact(supply, vat) == total) return;
		} catch (ArithmeticException ignored) { }
		throw new RowProblem(prefix, "AMOUNT_MISMATCH", "비용의 공급가액과 세액 합계가 파일의 합계와 다릅니다.");
	}

	private static Result failure(String hash, String code, String message) {
		return new Result(FORMAT, hash, List.of(), List.of(new Problem("", 0, "", code, message)));
	}
	private static String sha256(byte[] data) {
		return HexFormat.of().formatHex(sha256Digest().digest(data));
	}
	private static MessageDigest sha256Digest() {
		try { return MessageDigest.getInstance("SHA-256"); }
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}
	private record Layout(XSSFSheet sheet, int dataStart, Map<String, Integer> columns) {}
	private static class FormatProblem extends RuntimeException {
		final String code;
		FormatProblem(String code, String message) { super(message); this.code = code; }
	}
	private static final class RowProblem extends FormatProblem {
		final String column;
		RowProblem(String column, String code, String message) { super(code, message); this.column = column; }
	}
	public record Result(String formatVersion, String fileSha256, List<StatementRow> rows, List<Problem> errors) {
		public Result { rows = List.copyOf(rows); errors = List.copyOf(errors); }
	}
	/** pendingReasons는 현금흐름 소비의 제한이다. 파일 읽기 오류나 날짜 입력 요구가 아니다. */
	public record StatementRow(String sheetName, int rowNumber, Map<String, Long> amounts,
			Map<String, String> sourceCells, String rowSha256, List<String> pendingReasons) {
		public StatementRow {
			amounts = Collections.unmodifiableMap(new LinkedHashMap<>(amounts));
			sourceCells = Collections.unmodifiableMap(new LinkedHashMap<>(sourceCells));
			pendingReasons = List.copyOf(pendingReasons);
		}
	}
	public record Problem(String sheetName, int rowNumber, String column, String code, String message) {}
}
