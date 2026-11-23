package com.ssafy.apseogage.financial.importfile.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportResult.InvalidRow;
import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser;
import com.ssafy.apseogage.financial.settlement.infrastructure.JdbcPosImportRepository;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * BE-007: 이미 업로드·실행 승인된 표준 POS 파일의 내부 Batch 처리.
 * 인증/소유 확인, 원본 저장, import_file 상태 전이는 BE-010 호출자의 책임이다.
 * 이 Bean은 HTTP API가 아니며 POS 연결이나 Sync 성공을 만들지 않는다.
 */
@Service
public class PosStandardImportService {

	private static final int MAX_BYTES = 20 * 1024 * 1024;
	private final StandardPosFileParser parser = new StandardPosFileParser();
	private final JdbcPosImportRepository repository;
	private final Clock clock;

	public PosStandardImportService(JdbcPosImportRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/** verifiedStoreCode는 호출자가 Auth/연결 정보로 확인한 단일 매장 코드다. */
	@Transactional
	public Result importFile(long businessId, long storeId, long importId, String verifiedStoreCode, byte[] content) {
		if (businessId <= 0 || storeId <= 0 || importId <= 0 || verifiedStoreCode == null
				|| verifiedStoreCode.isBlank() || content == null || content.length > MAX_BYTES) {
			throw invalid("매장 및 파일 입력이 올바르지 않습니다.");
		}
		byte[] snapshot = content.clone();
		var file = repository.lockFile(businessId, storeId, importId);
		if (!"POS_SALES".equals(file.fileType()) || !"POS".equals(file.sourceType())
				|| !"IMPORTING".equals(file.status())
				|| !("CONNECTED".equals(file.connectionStatus()) || "PARTIAL".equals(file.connectionStatus()))) {
			throw invalid("실행 중인 POS 파일과 연결된 POS 소스가 필요합니다.");
		}
		if (file.storageLocation().isBlank() || !sha256(snapshot).equalsIgnoreCase(file.fileHash())) {
			throw invalid("등록한 원본 파일과 내용이 다릅니다.");
		}
		try {
			var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(snapshot)).toString();
			// 정규화/행별 오류를 생성하기 전에 제한을 확인한다. 큰 오류 파일도 결과를 무한히 쌓지 않는다.
			long rowCount = text.lines().skip(1).filter(line -> !line.isBlank()).limit(10_001).count();
			if (rowCount > 10_000) {
				return new Result(false, 10_001, 0, 0, 0,
					List.of(new InvalidRow(0, null, "표준 파일은 10,000행까지 처리할 수 있습니다.")));
			}
		}
		catch (CharacterCodingException e) {
			throw invalid("표준 POS 파일은 UTF-8 CSV 형식이어야 합니다.");
		}

		var parsed = parser.parse(businessId, verifiedStoreCode, new ByteArrayInputStream(snapshot));
		List<InvalidRow> errors = new ArrayList<>(parsed.invalidRows());
		int validRows = parsed.validRows().size();
		for (var source : parsed.sourceRows()) {
			if (!verifiedStoreCode.equals(source.value().storeCode())) {
				errors.add(new InvalidRow(source.rowNumber(), "매장코드", "확인한 매장 코드와 다릅니다."));
				validRows--;
			}
		}
		if (parsed.totalRowCount() == 0 && errors.isEmpty()) {
			errors.add(new InvalidRow(0, null, "반영할 데이터 행이 없습니다."));
		}
		if (!errors.isEmpty()) {
			return new Result(false, parsed.totalRowCount(), validRows, 0, 0, errors);
		}

		int inserted = 0;
		OffsetDateTime now = OffsetDateTime.now(clock);
		for (var source : parsed.sourceRows()) {
			var row = source.value();
			// 업무 키/값만 사용한다. 파일명/ID/행 순서가 바뀌어도 같은 자료는 같은 지문이다.
			String canonical = String.join("|", "POS_SALE", Long.toString(file.dataSourceId()), Long.toString(storeId),
				row.salesDate().toString(), row.paymentMethod().name(), Long.toString(row.grossSalesAmount()),
				Long.toString(row.cancelAmount()), Long.toString(row.refundAmount()), Long.toString(row.netSalesAmount()),
				Integer.toString(row.orderCount()), Boolean.toString(row.businessDay()));
			if (repository.insertIfNew(file, businessId, storeId, importId, row,
					sha256(canonical.getBytes(StandardCharsets.UTF_8)),
					sha256(source.rawLine().getBytes(StandardCharsets.UTF_8)), now)) inserted++;
		}
		return new Result(true, parsed.totalRowCount(), validRows, inserted, validRows - inserted, List.of());
	}

	private static BusinessException invalid(String message) { return new BusinessException(ErrorCode.VALIDATION_ERROR, message); }

	private static String sha256(byte[] content) {
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)); }
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
	}

	/** applied는 이 단계의 반영 여부이며 Import/Sync/Twin 전체 완료 상태가 아니다. */
	public record Result(boolean applied, int totalRows, int validRows, int importedRows, int duplicateRows, List<InvalidRow> errors) {
		public Result { errors = List.copyOf(errors); }
	}
}
