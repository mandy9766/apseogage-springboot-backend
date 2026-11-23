package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** 이미지의 헤더 구조를 재구성한 합성 workbook. 실제 쿠팡 다운로드 샘플이 아니다. */
class CoupangEatsStatementParserTest {
	private final CoupangEatsStatementParser parser = new CoupangEatsStatementParser();
	private static final String[] HEADERS = {
		"매출액/총금액", "매출액/주문금액", "매출액/결제금액", "쿠폰/쿠팡부담", "쿠폰/상점부담",
		"중개이용료/산정전/기본요금", "중개이용료/산정전/프로모션", "중개이용료/산정후",
		"결제대행사 수수료/기본요금", "결제대행사 수수료/프로모션",
		"배달비/산정전/기본요금", "배달비/산정전/프로모션", "배달비/산정후",
		"서비스이용료/산정전/공급가액", "서비스이용료/산정전/부가세액", "서비스이용료/산정전/총액",
		"서비스이용료/산정후/공급가액", "서비스이용료/산정후/부가세액", "서비스이용료/산정후/총액",
		"광고비/공급가액", "광고비/부가세액", "광고비/총액",
		"정산금액/산정전/기본요금", "정산금액/산정전/프로모션", "정산금액/산정후", "환급액"
	};
	private static final long[] AMOUNTS = {
		100000, 100000, 100000, 0, 0, 7800, 7300, 6800, 3000, 3000, 2000, 2000, 2000,
		10000, 1000, 11000, 9000, 900, 9900, 1000, 100, 1100, 87900, 88400, 89000, 1100
	};

	@Test
	void readsMergedHeadersWithoutMixingRepeatedTotalsOrSettlementStages() throws Exception {
		byte[] bytes = workbook(sheet -> {});
		var result = parser.parse(bytes);
		assertThat(result.errors()).isEmpty();
		assertThat(result.fileSha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
		assertThat(result.rows()).singleElement().satisfies(row -> {
			assertThat(row.sheetName()).isEqualTo("합성 매출내역");
			assertThat(row.rowNumber()).isEqualTo(6);
			assertThat(row.amounts()).containsEntry("매출액/주문금액", 100000L)
				.containsEntry("서비스이용료/산정전/총액", 11000L).containsEntry("광고비/총액", 1100L)
				.containsEntry("정산금액/산정전/기본요금", 87900L)
				.containsEntry("정산금액/산정전/프로모션", 88400L)
				.containsEntry("정산금액/산정후", 89000L).containsEntry("환급액", 1100L);
			assertThat(row.sourceCells()).containsEntry("B6", "100000");
			assertThat(row.pendingReasons()).contains("BANK_DEPOSIT_DATE_REQUIRED", "SETTLEMENT_BASIS_REQUIRED");
		});
	}

	@Test
	void keepsPhysicalRowsAndDoesNotFillBlankPostSettlementOrRefundWithZero() throws Exception {
		var result = parser.parse(workbook(sheet -> {
			for (int i : new int[]{16, 17, 18, 24, 25}) sheet.getRow(5).getCell(i).setBlank();
			sheet.createRow(6);
			dataRow(sheet, 7);
		}));
		assertThat(result.errors()).isEmpty();
		assertThat(result.rows()).extracting(CoupangEatsStatementParser.StatementRow::rowNumber).containsExactly(6, 8);
		assertThat(result.rows().get(0).amounts()).doesNotContainKeys("정산금액/산정후", "환급액");
	}

	@Test
	void rejectsFeeTotalMismatchWithoutDroppingTheFollowingValidRow() throws Exception {
		var result = parser.parse(workbook(sheet -> {
			sheet.getRow(5).getCell(15).setCellValue(11001);
			dataRow(sheet, 6);
		}));
		assertThat(result.errors()).anySatisfy(error -> {
			assertThat(error.rowNumber()).isEqualTo(6);
			assertThat(error.code()).isEqualTo("AMOUNT_MISMATCH");
		});
		assertThat(result.rows()).extracting(CoupangEatsStatementParser.StatementRow::rowNumber).containsExactly(7);
	}

	@Test
	void rejectsFormulaInsteadOfUsingCachedOrCalculatedMoney() throws Exception {
		var result = parser.parse(workbook(sheet -> sheet.getRow(5).getCell(1).setCellFormula("50000+50000")));
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("FORMULA_NOT_ALLOWED"));
	}

	@Test
	void rejectsDuplicateHierarchicalHeaderInsteadOfPickingFirstColumn() throws Exception {
		var result = parser.parse(workbook(sheet -> {
			sheet.getRow(2).createCell(26).setCellValue("환급액");
			sheet.addMergedRegion(new CellRangeAddress(2, 4, 26, 26));
			sheet.getRow(5).createCell(26).setCellValue(1);
		}));
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("DUPLICATE_HEADER"));
	}

	@Test
	void doesNotAcceptCsvWithXlsxFileAssumptions() {
		var result = parser.parse("매출액,정산금액\n100,90".getBytes(StandardCharsets.UTF_8));
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("UNSUPPORTED_FILE"));
	}

	@Test
	void rejectsMalformedMoneyAndPreservesIntegerPrecision() throws Exception {
		for (String invalid : List.of("1,00", "100.5", "-1", "9223372036854775808")) {
			var result = parser.parse(workbook(sheet -> sheet.getRow(5).getCell(1).setCellValue(invalid)));
			assertThat(result.rows()).as(invalid).isEmpty();
			assertThat(result.errors()).isNotEmpty();
		}
		var result = parser.parse(workbook(sheet -> sheet.getRow(5).getCell(1).setCellValue("9,007,199,254,740,993원")));
		assertThat(result.rows()).singleElement().satisfies(row ->
			assertThat(row.amounts()).containsEntry("매출액/주문금액", 9007199254740993L));
	}

	@Test
	void rejectsMissingOrderAmountAndIncompleteFeeComponents() throws Exception {
		for (int column : new int[]{1, 14}) {
			var result = parser.parse(workbook(sheet -> sheet.getRow(5).getCell(column).setBlank()));
			assertThat(result.rows()).isEmpty();
			assertThat(result.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("MISSING_AMOUNT"));
		}
	}

	@Test
	void readsRawNumericCellsExactlyAndRejectsFractionalNumericMoney() throws Exception {
		var exact = parser.parse(workbook(sheet -> {
			var cell = sheet.getRow(5).getCell(1);
			cell.setCellValue(1.0);
			cell.getCTCell().setV("9007199254740993");
		}));
		assertThat(exact.rows()).singleElement().satisfies(row ->
			assertThat(row.amounts()).containsEntry("매출액/주문금액", 9007199254740993L));
		var fraction = parser.parse(workbook(sheet -> sheet.getRow(5).getCell(1).setCellValue(100.5)));
		assertThat(fraction.rows()).isEmpty();
		assertThat(fraction.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("INVALID_AMOUNT"));
	}

	@Test
	void rejectsMultipleMatchingSheetsAndMissingHeaders() throws Exception {
		var ambiguous = parser.parse(workbook(sheet -> sheet.getWorkbook().cloneSheet(0)));
		assertThat(ambiguous.rows()).isEmpty();
		assertThat(ambiguous.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("AMBIGUOUS_SHEET"));
		var missing = parser.parse(workbook(sheet -> sheet.getRow(2).getCell(25).setCellValue("다른항목")));
		assertThat(missing.rows()).isEmpty();
		assertThat(missing.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("UNSUPPORTED_HEADER"));
	}

	@Test
	void doesNotCountSummaryRowsAsAdditionalSettlementMoney() throws Exception {
		var result = parser.parse(workbook(sheet -> {
			dataRow(sheet, 6);
			sheet.getRow(6).getCell(0).setCellValue("합계");
		}));
		assertThat(result.rows()).hasSize(1);
		assertThat(result.errors()).anySatisfy(error -> {
			assertThat(error.rowNumber()).isEqualTo(7);
			assertThat(error.code()).isEqualTo("SUMMARY_ROW");
		});
	}

	@Test
	void rejectsOverlappingHeaderMergesInsteadOfFollowingFirstMatch() throws Exception {
		var result = parser.parse(workbook(sheet ->
			sheet.addMergedRegionUnsafe(new CellRangeAddress(2, 2, 0, 1))));
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).isNotEmpty();
	}

	@Test
	void stopsSparseExcessiveRowAddressesBeforeWorkbookObjectLoading() throws Exception {
		var result = parser.parse(workbook(sheet -> sheet.createRow(1_000_000)));
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("LIMIT_EXCEEDED"));
	}

	@Test
	void rejectsTooManyDataRowsWithoutReturningAnImportablePartialPrefix() throws Exception {
		var result = parser.parse(workbook(sheet -> {
			for (int r = 6; r <= 10_005; r++) dataRow(sheet, r);
		}));
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).singleElement().satisfies(error -> assertThat(error.code()).isEqualTo("LIMIT_EXCEEDED"));
	}

	@Test
	void rejectsDoctypeWithoutFetchingExternalEntity() throws Exception {
		var requests = new java.util.concurrent.atomic.AtomicInteger();
		var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/entity", exchange -> {
			requests.incrementAndGet();
			exchange.sendResponseHeaders(200, 1);
			try (var out = exchange.getResponseBody()) { out.write('0'); }
		});
		server.start();
		try {
			byte[] bytes = rewritePart(workbook(sheet -> {}), "xl/worksheets/sheet1.xml", xml -> {
				String dtd = "<!DOCTYPE worksheet [<!ENTITY external SYSTEM 'http://127.0.0.1:"
					+ server.getAddress().getPort() + "/entity'>]>";
				return xml.replace("?>", "?>" + dtd).replaceFirst("<v>[^<]*</v>", "<v>&external;</v>");
			});
			var result = parser.parse(bytes);
			assertThat(result.rows()).isEmpty();
			assertThat(result.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("UNSUPPORTED_FILE"));
			assertThat(requests.get()).isZero();
		} finally { server.stop(0); }
	}

	@Test
	void boundsDecompressionBeforeLoadingWorkbookObjects() throws Exception {
		byte[] original = workbook(sheet -> {});
		try (var out = new ByteArrayOutputStream(); var zip = new ZipOutputStream(out);
			 var in = new ZipInputStream(new ByteArrayInputStream(original))) {
			for (var entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
				zip.putNextEntry(new ZipEntry(entry.getName())); in.transferTo(zip); zip.closeEntry();
			}
			zip.putNextEntry(new ZipEntry("oversized.txt"));
			byte[] block = new byte[1024 * 1024];
			for (int i = 0; i < 33; i++) zip.write(block);
			zip.closeEntry(); zip.finish();
			var result = parser.parse(out.toByteArray());
			assertThat(result.rows()).isEmpty();
			assertThat(result.errors()).anySatisfy(error -> assertThat(error.code()).isEqualTo("LIMIT_EXCEEDED"));
		}
	}

	@Test
	void rejectsOversizedSharedStringsBeforeResolvingRepeatedReferences() throws Exception {
		byte[] bytes = workbook(sheet -> {
			for (int c = 26; c < 128; c++) sheet.getRow(5).createCell(c).setCellValue("LONG_SHARED_TEXT");
		});
		bytes = rewritePart(bytes, "xl/sharedStrings.xml", xml ->
			xml.replace("LONG_SHARED_TEXT", "x".repeat(32_768)));
		var result = parser.parse(bytes);
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).singleElement().satisfies(error -> assertThat(error.code()).isEqualTo("LIMIT_EXCEEDED"));
	}

	@Test
	void boundsTotalResolvedTextEvenWhenEachSharedStringFitsInOneCell() throws Exception {
		var result = parser.parse(workbook(sheet -> {
			String text = "x".repeat(32_767);
			for (int r = 5; r < 8; r++) {
				if (r > 5) dataRow(sheet, r);
				for (int c = 26; c < 128; c++) sheet.getRow(r).createCell(c).setCellValue(text);
			}
		}));
		assertThat(result.rows()).isEmpty();
		assertThat(result.errors()).singleElement().satisfies(error -> assertThat(error.code()).isEqualTo("LIMIT_EXCEEDED"));
	}

	@Test
	void keepsEvidenceStableAcrossRepeatedReadsAndDefensivelyCopiesResults() throws Exception {
		byte[] bytes = workbook(sheet -> {});
		var first = parser.parse(bytes);
		var second = parser.parse(bytes);
		assertThat(second).isEqualTo(first);
		var row = first.rows().getFirst();
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> row.amounts().put("매출액/주문금액", 1L))
			.isInstanceOf(UnsupportedOperationException.class);
		assertThat(row.rowSha256()).hasSize(64);
		var changed = parser.parse(workbook(sheet -> sheet.getRow(5).getCell(1).setCellValue("100001")));
		assertThat(changed.rows().getFirst().rowSha256()).isNotEqualTo(row.rowSha256());
	}

	private static byte[] rewritePart(byte[] original, String path, UnaryOperator<String> rewrite) throws Exception {
		try (var out = new ByteArrayOutputStream(); var zip = new ZipOutputStream(out);
			 var in = new ZipInputStream(new ByteArrayInputStream(original))) {
			for (var entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
				byte[] bytes = in.readAllBytes();
				zip.putNextEntry(new ZipEntry(entry.getName()));
				zip.write(entry.getName().equals(path) ? rewrite.apply(new String(bytes, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8) : bytes);
				zip.closeEntry();
			}
			zip.finish(); return out.toByteArray();
		}
	}

	static byte[] workbook(Consumer<XSSFSheet> customize) throws Exception {
		try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
			var sheet = book.createSheet("합성 매출내역");
			sheet.createRow(0).createCell(0).setCellValue("이미지 기준 합성 파일 — 실제 정산 자료 아님");
			for (int r = 2; r <= 4; r++) sheet.createRow(r);
			for (int c = 0; c < HEADERS.length; c++) {
				String[] levels = HEADERS[c].split("/");
				for (int r = 0; r < levels.length; r++) sheet.getRow(r + 2).createCell(c).setCellValue(levels[r]);
				if (levels.length < 3) sheet.addMergedRegion(new CellRangeAddress(levels.length + 1, 4, c, c));
			}
			// 같은 상위 그룹은 이미지처럼 수평 병합한다.
			for (int r = 0; r < 2; r++) {
				int c = 0;
				while (c < HEADERS.length) {
					String[] path = HEADERS[c].split("/");
					int end = c;
					if (path.length > r + 1) {
						while (end + 1 < HEADERS.length && sameGroup(HEADERS[c], HEADERS[end + 1], r)) end++;
					}
					if (end > c) {
						for (int clear = c + 1; clear <= end; clear++) sheet.getRow(r + 2).getCell(clear).setBlank();
						sheet.addMergedRegion(new CellRangeAddress(r + 2, r + 2, c, end));
					}
					c = end + 1;
				}
			}
			dataRow(sheet, 5);
			customize.accept(sheet);
			book.write(out);
			return out.toByteArray();
		}
	}

	private static boolean sameGroup(String a, String b, int level) {
		var x = a.split("/"); var y = b.split("/");
		if (x.length <= level + 1 || y.length <= level + 1) return false;
		for (int i = 0; i <= level; i++) if (!x[i].equals(y[i])) return false;
		return true;
	}
	static void dataRow(XSSFSheet sheet, int r) {
		var row = sheet.createRow(r);
		for (int c = 0; c < AMOUNTS.length; c++) row.createCell(c).setCellValue(Long.toString(AMOUNTS[c]));
	}
}
