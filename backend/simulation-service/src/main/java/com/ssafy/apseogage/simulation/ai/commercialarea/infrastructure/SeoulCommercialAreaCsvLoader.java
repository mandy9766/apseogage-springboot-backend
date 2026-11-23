package com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 서울시 상권분석서비스 CSV 두 개를 참조 테이블로 적재한다 (Spec 2026-09-26 D).
 *
 * <p>OpenAPI 가 막혔을 때(키 발급 전·제공 기관 장애) 쓰는 <b>운영 1회 적재 경로</b>다.
 * 서울 열린데이터광장에서 내려받은 파일을 {@code csv-dir} 에 두고 적재 트리거를 부른다
 * ({@code docs/runbooks/commercial-area-load.md}).
 *
 * <p><b>파일 경로를 요청으로 받지 않는다.</b> 설정된 디렉터리의 고정 파일명 두 개만 읽는다 —
 * 경로를 받으면 서버의 아무 파일이나 읽히는 길이 된다.
 *
 * <p>CSV 의 열 이름은 OpenAPI 필드와 1:1 이다. 열을 OpenAPI 이름으로 바꿔
 * {@link CommercialAreaIngestor} 에 넘기므로 <b>매핑이 API 경로와 같다.</b>
 */
@Component
public class SeoulCommercialAreaCsvLoader {

	/** 점포-행정동 (OA-22172). 서울 열린데이터광장이 내려주는 파일명 그대로다. */
	public static final String STORE_FILE = "서울시 상권분석서비스(점포-행정동).csv";

	/** 추정매출-행정동 (OA-22175). */
	public static final String SALES_FILE = "서울시 상권분석서비스(추정매출-행정동).csv";

	/** 제공 기관 CSV 의 기본 인코딩. UTF-8 BOM 이 있으면 UTF-8 로 읽는다. */
	private static final Charset CP949 = Charset.forName("MS949");

	/** 두 파일 공통 열 → OpenAPI 필드. */
	private static final Map<String, String> COMMON = Map.of(
			"기준_년분기_코드", "STDR_YYQU_CD",
			"행정동_코드", "ADSTRD_CD",
			"행정동_코드_명", "ADSTRD_CD_NM",
			"서비스_업종_코드", "SVC_INDUTY_CD",
			"서비스_업종_코드_명", "SVC_INDUTY_CD_NM");

	/** 추정매출 열. */
	private static final Map<String, String> SALES = Map.of(
			"당월_매출_금액", "THSMON_SELNG_AMT",
			"당월_매출_건수", "THSMON_SELNG_CO");

	/**
	 * 점포 열. 평균의 분모는 API 와 같이 <b>유사업종 점포수</b>({@code SIMILR_INDUTY_STOR_CO})다.
	 *
	 * <p>판본에 따라 같은 값을 {@code 전체_점포_수} 로 적는다(일반 + 프랜차이즈). {@code 점포_수}
	 * 는 프랜차이즈를 빼므로 쓰지 않는다 — 분모가 작아져 평균이 부풀려진다.
	 */
	private static final List<String> STORE_COUNT_COLUMNS = List.of("유사_업종_점포_수", "전체_점포_수");

	private final CommercialAreaIngestor ingestor;
	private final Path directory;

	public SeoulCommercialAreaCsvLoader(
			CommercialAreaIngestor ingestor,
			@Value("${apseogage.commercial-area.csv-dir:/data/commercial-area}") String directory) {
		this.ingestor = ingestor;
		this.directory = Path.of(directory);
	}

	/**
	 * 한 분기를 CSV 로 적재한다. 파일에 여러 분기가 있어도 요청한 분기의 행만 읽는다.
	 *
	 * @return 반영된 행 수
	 * @throws IllegalArgumentException 파일이 없거나 필요한 열이 없다
	 */
	public int load(YearQuarter quarter) {
		List<JsonNode> stores = read(directory.resolve(STORE_FILE), quarter, storeColumns());
		List<JsonNode> sales = read(directory.resolve(SALES_FILE), quarter, salesColumns());
		return ingestor.ingest(quarter, stores, sales, "CSV");
	}

	private static Map<String, List<String>> salesColumns() {
		Map<String, List<String>> out = new LinkedHashMap<>();
		COMMON.forEach((k, v) -> out.put(v, List.of(k)));
		SALES.forEach((k, v) -> out.put(v, List.of(k)));
		return out;
	}

	private static Map<String, List<String>> storeColumns() {
		Map<String, List<String>> out = new LinkedHashMap<>();
		COMMON.forEach((k, v) -> out.put(v, List.of(k)));
		out.put("SIMILR_INDUTY_STOR_CO", STORE_COUNT_COLUMNS);
		return out;
	}

	/**
	 * CSV 를 OpenAPI 필드 이름의 행으로 읽는다.
	 *
	 * <p>줄 단위로 읽고 요청 분기만 남긴다 — 제공 파일은 여러 해 분기가 한 파일에 있어
	 * 수백 MB 다.
	 *
	 * @param columns OpenAPI 필드 → 그 값을 담은 CSV 열 이름 후보 (앞에서부터 찾는다)
	 */
	static List<JsonNode> read(Path file, YearQuarter quarter, Map<String, List<String>> columns) {
		if (!Files.isRegularFile(file)) {
			throw new IllegalArgumentException("상권 CSV 파일이 없습니다: " + file.getFileName());
		}
		try (InputStream raw = new BufferedInputStream(Files.newInputStream(file));
				BufferedReader reader = new BufferedReader(new InputStreamReader(raw, charset(raw)))) {

			String headerLine = reader.readLine();
			if (headerLine == null) {
				return List.of();
			}
			List<String> header = split(headerLine);
			Map<String, Integer> index = new LinkedHashMap<>();
			for (Map.Entry<String, List<String>> column : columns.entrySet()) {
				int found = -1;
				for (String candidate : column.getValue()) {
					found = header.indexOf(candidate);
					if (found >= 0) {
						break;
					}
				}
				if (found < 0) {
					throw new IllegalArgumentException(
							"상권 CSV 에 필요한 열이 없습니다: " + column.getValue().get(0)
									+ " (" + file.getFileName() + ")");
				}
				index.put(column.getKey(), found);
			}

			int quarterAt = index.get("STDR_YYQU_CD");
			List<JsonNode> out = new ArrayList<>();
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isBlank()) {
					continue;
				}
				List<String> cells = split(line);
				if (quarterAt >= cells.size() || !quarter.code().equals(cells.get(quarterAt).trim())) {
					continue;
				}
				ObjectNode row = JsonNodeFactory.instance.objectNode();
				index.forEach((field, at) -> row.put(field, at < cells.size() ? cells.get(at) : null));
				out.add(row);
			}
			return out;
		} catch (IOException e) {
			throw new UncheckedIOException("상권 CSV 를 읽지 못했습니다: " + file.getFileName(), e);
		}
	}

	/** UTF-8 BOM 이면 UTF-8(BOM 은 건너뛴다), 아니면 제공 기관 기본값 cp949. */
	private static Charset charset(InputStream in) throws IOException {
		in.mark(3);
		byte[] head = in.readNBytes(3);
		if (head.length == 3 && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB
				&& (head[2] & 0xFF) == 0xBF) {
			return StandardCharsets.UTF_8;
		}
		in.reset();
		return CP949;
	}

	/**
	 * CSV 한 줄. 큰따옴표로 감싼 칸과 그 안의 쉼표·{@code ""} 를 처리한다.
	 *
	 * <p>제공 파일은 칸 안에 줄바꿈을 두지 않는다. 그 경우까지 다루는 파서를 들이지 않는다.
	 */
	static List<String> split(String line) {
		List<String> out = new ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (quoted) {
				if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
					cell.append('"');
					i++;
				} else if (c == '"') {
					quoted = false;
				} else {
					cell.append(c);
				}
			} else if (c == '"') {
				quoted = true;
			} else if (c == ',') {
				out.add(cell.toString().trim());
				cell.setLength(0);
			} else {
				cell.append(c);
			}
		}
		out.add(cell.toString().trim());
		return out;
	}
}
