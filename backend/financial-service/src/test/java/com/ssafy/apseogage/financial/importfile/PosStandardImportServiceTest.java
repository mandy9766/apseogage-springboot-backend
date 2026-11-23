package com.ssafy.apseogage.financial.importfile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.importfile.application.PosStandardImportService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class PosStandardImportServiceTest {

	private static final long BUSINESS = 236L;
	private static final long STORE = 7007L;
	private static final String HEADER = "salesDate,paymentMethod,grossSalesAmount,cancelAmount,refundAmount,netSalesAmount,orderCount,isBusinessDay,storeCode\n";
	private static final String ROW = "2026-09-01,CARD,1200,100,50,1050,3,Y,S1";
	@Autowired PosStandardImportService service;
	@Autowired JdbcTemplate jdbc;
	private long sourceId;

	@BeforeEach
	void setUp() {
		// PostgresTestSupport의 전용 컨테이너이며 공유/운영 DB에 연결하지 않는다.
		jdbc.execute("TRUNCATE financial.data_source RESTART IDENTITY CASCADE");
		sourceId = jdbc.queryForObject("""
			INSERT INTO financial.data_source
			(business_id,store_id,source_type,connection_status,provider,is_mock,provides_item_level_sales,public_id,created_at,updated_at)
			VALUES (?,?,'POS','CONNECTED','TOSS_PLACE',false,false,'ds_pos_test',now(),now()) RETURNING data_source_id
			""", Long.class, BUSINESS, STORE);
	}

	@Test
	void storesSalesAndOriginalWithoutCreatingCash() throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n");
		long file = register(bytes);
		var result = service.importFile(BUSINESS, STORE, file, "S1", bytes);
		assertThat(result.applied()).isTrue();
		assertThat(result.importedRows()).isEqualTo(1);
		var sale = jdbc.queryForMap("SELECT * FROM financial.pos_daily_sales");
		assertThat(sale).containsEntry("gross_sales_amount", 1200L).containsEntry("cancel_amount", 100L)
			.containsEntry("refund_amount", 50L).containsEntry("net_sales_amount", 1050L)
			.containsEntry("order_count", 3).containsEntry("day_of_week", "TUESDAY")
			.containsEntry("store_id", STORE).containsEntry("business_id", BUSINESS).containsEntry("item_sales", null);
		var source = jdbc.queryForMap("SELECT * FROM financial.source_record");
		assertThat(source).containsEntry("import_file_id", file).containsEntry("record_type", "POS_SALE")
			.containsEntry("record_status", "NORMALIZED").containsEntry("occurred_at", null)
			.containsEntry("payload_location", "imports/236/original.csv").containsEntry("payload_hash", hash(bytes(ROW)));
		assertThat(source.get("source_record_id")).isEqualTo(sale.get("source_record_id"));
		assertThat(count("cash_flow_event")).isZero();
		assertThat(jdbc.queryForObject("SELECT status FROM financial.import_file", String.class)).isEqualTo("IMPORTING");
		assertThat(jdbc.queryForObject("SELECT is_mock FROM financial.data_source", Boolean.class)).isFalse();
	}

	@Test
	void replayKeepsCountsAndOriginalReference() throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n");
		long first = register(bytes);
		service.importFile(BUSINESS, STORE, first, "S1", bytes);
		byte[] renamed = bytes(HEADER + "\n" + ROW + "\r\n");
		var result = service.importFile(BUSINESS, STORE, register(renamed), "S1", renamed);
		assertThat(result.applied()).isTrue();
		assertThat(result.importedRows()).isZero();
		assertThat(result.duplicateRows()).isEqualTo(1);
		assertThat(count("pos_daily_sales")).isEqualTo(1);
		assertThat(count("source_record")).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT import_file_id FROM financial.source_record", Long.class)).isEqualTo(first);
	}

	@Test
	void changedDailyTotalDoesNotOverwriteAndRollsBackEarlierRows() throws Exception {
		byte[] first = bytes(HEADER + ROW + "\n");
		service.importFile(BUSINESS, STORE, register(first), "S1", first);
		byte[] conflict = bytes(HEADER + ROW.replace("09-01", "09-02") + "\n" + ROW.replace("1200", "1300").replace("1050", "1150") + "\n");
		long file = register(conflict);
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", conflict)).isInstanceOf(BusinessException.class);
		assertThat(count("pos_daily_sales")).isEqualTo(1);
		assertThat(count("source_record")).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT net_sales_amount FROM financial.pos_daily_sales", Long.class)).isEqualTo(1050L);
	}

	@Test
	void invalidFileReturnsErrorsWithoutSilentlyImportingGoodRows() throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n" + ROW.replace("09-01", "09-02").replace(",3,Y", ",-1,Y") + "\n");
		var result = service.importFile(BUSINESS, STORE, register(bytes), "S1", bytes);
		assertThat(result.applied()).isFalse();
		assertThat(result.validRows()).isEqualTo(1);
		assertThat(result.errors()).hasSize(1);
		assertEmpty();
	}

	@Test
	void unverifiedStoreCodeCannotRedirectRows() throws Exception {
		byte[] bytes = bytes(HEADER + ROW.replace("S1", "S2") + "\n");
		var result = service.importFile(BUSINESS, STORE, register(bytes), "S1", bytes);
		assertThat(result.applied()).isFalse();
		assertThat(result.errors()).singleElement().satisfies(e -> assertThat(e.column()).isEqualTo("매장코드"));
		assertEmpty();
	}

	@Test
	void businessAndStoreMustMatchBothFileAndSource() throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n");
		long file = register(bytes);
		assertThatThrownBy(() -> service.importFile(BUSINESS + 1, STORE, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE + 1, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		jdbc.update("UPDATE financial.data_source SET business_id=? WHERE data_source_id=?", BUSINESS + 1, sourceId);
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		assertEmpty();
	}

	@Test
	void hashMismatchIsRejectedBeforeWriting() throws Exception {
		byte[] original = bytes(HEADER + ROW + "\n");
		long file = register(original);
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes(HEADER + ROW + "\n\n")))
			.isInstanceOf(BusinessException.class);
		assertEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"QUEUED", "VALIDATED", "SUCCEEDED", "FAILED"})
	void importMustBeExplicitlyStarted(String status) throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n");
		long file = register(bytes);
		jdbc.update("UPDATE financial.import_file SET status=?", status);
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		assertEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"CONNECTING", "DISCONNECTED", "FAILED"})
	void inactiveSourcesCannotReceiveData(String status) throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n");
		long file = register(bytes);
		jdbc.update("UPDATE financial.data_source SET connection_status=?", status);
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		assertEmpty();
	}

	@Test
	void wrongFileOrSourceTypeIsRejected() throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n");
		long file = register(bytes);
		jdbc.update("UPDATE financial.import_file SET file_type='CARD_SETTLEMENT'");
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		jdbc.update("UPDATE financial.import_file SET file_type='POS_SALES'");
		jdbc.update("UPDATE financial.data_source SET source_type='BANK_ACCOUNT'");
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		assertEmpty();
	}

	@Test
	void emptyFileDoesNotCountAsApplied() throws Exception {
		byte[] bytes = bytes(HEADER);
		var result = service.importFile(BUSINESS, STORE, register(bytes), "S1", bytes);
		assertThat(result.applied()).isFalse();
		assertThat(result.errors()).hasSize(1);
		assertEmpty();
	}

	@Test
	void malformedUtf8IsRejected() throws Exception {
		byte[] bytes = {(byte) 0xc3, (byte) 0x28};
		long file = register(bytes);
		assertThatThrownBy(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes)).isInstanceOf(BusinessException.class);
		assertEmpty();
	}

	@Test
	void oversizedRowCountIsRejectedBeforeBuildingPerRowResults() throws Exception {
		byte[] bytes = bytes(HEADER + (ROW + "\n").repeat(10_001));
		var result = service.importFile(BUSINESS, STORE, register(bytes), "S1", bytes);
		assertThat(result.applied()).isFalse();
		assertThat(result.validRows()).isZero();
		assertThat(result.errors()).singleElement().satisfies(e -> assertThat(e.reason()).contains("10,000"));
		assertEmpty();
	}

	@Test
	void simultaneousReplayCreatesOneRow() throws Exception {
		byte[] bytes = bytes(HEADER + ROW + "\n");
		long file = register(bytes);
		try (var pool = Executors.newFixedThreadPool(2)) {
			var one = pool.submit(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes));
			var two = pool.submit(() -> service.importFile(BUSINESS, STORE, file, "S1", bytes));
			assertThat(one.get(20, TimeUnit.SECONDS).importedRows() + two.get(20, TimeUnit.SECONDS).importedRows()).isEqualTo(1);
		}
		assertThat(count("pos_daily_sales")).isEqualTo(1);
		assertThat(count("source_record")).isEqualTo(1);
	}

	private long register(byte[] bytes) throws Exception {
		return jdbc.queryForObject("""
			INSERT INTO financial.import_file
			(file_type,original_file_name,storage_location,file_hash,total_row_count,valid_row_count,invalid_row_count,
			status,uploaded_at,created_at,updated_at,business_id,data_source_id,store_id,public_id)
			VALUES ('POS_SALES','original.csv','imports/236/original.csv',?,0,0,0,'IMPORTING',now(),now(),now(),?,?,?,?)
			RETURNING import_file_id
			""", Long.class, hash(bytes), BUSINESS, sourceId, STORE, "imp_" + hash(bytes).substring(0, 26));
	}

	private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM financial." + table, Integer.class); }
	private void assertEmpty() { assertThat(count("pos_daily_sales")).isZero(); assertThat(count("source_record")).isZero(); }
	private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
	private static String hash(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
}
