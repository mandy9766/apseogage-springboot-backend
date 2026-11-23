package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StandardPosFileParserSafetyTest {

	private final StandardPosFileParser parser = new StandardPosFileParser();
	@Test
	void negativeOrderCountCannotReachStorage() {
		var result = parse("salesDate,paymentMethod,grossSalesAmount,orderCount\n2026-09-01,CARD,100,-1\n");
		assertThat(result.validRows()).isEmpty();
		assertThat(result.invalidRows()).singleElement().satisfies(e -> assertThat(e.column()).isEqualTo("주문건수"));
	}

	@Test
	void misspelledBusinessDayIsNotAssumedOpen() {
		var result = parse("salesDate,paymentMethod,grossSalesAmount,orderCount,isBusinessDay\n2026-09-01,CARD,100,1,TYPO\n");
		assertThat(result.validRows()).isEmpty();
		assertThat(result.invalidRows()).singleElement().satisfies(e -> assertThat(e.column()).isEqualTo("영업여부"));
	}

	@Test
	void ambiguousAliasHeaderIsRejected() {
		var result = parse("salesDate,paymentMethod,grossSalesAmount,총매출금액,orderCount\n2026-09-01,CARD,100,999,1\n");
		assertThat(result.validRows()).isEmpty();
		assertThat(result.invalidRows()).singleElement().satisfies(e -> assertThat(e.rowNumber()).isZero());
	}

	@ParameterizedTest
	@ValueSource(strings = {"2026-09-01,CARD,100,\"1", "2026-09-01,CARD,1\"00\",1", "2026-09-01,CARD,\"100\"junk,1"})
	void brokenQuotesAreNotSilentlyReinterpreted(String row) {
		var result = parse("salesDate,paymentMethod,grossSalesAmount,orderCount\n" + row + "\n");
		assertThat(result.validRows()).isEmpty();
		assertThat(result.invalidRows()).hasSize(1);
	}

	@Test
	void extraColumnsInDataAreNotSilentlyDropped() {
		var result = parse("salesDate,paymentMethod,grossSalesAmount,orderCount\n2026-09-01,CARD,100,1,5000\n");
		assertThat(result.validRows()).isEmpty();
		assertThat(result.invalidRows()).hasSize(1);
	}

	@Test
	void overflowingDeductionsCannotBecomePositiveNetSales() {
		var result = parse("salesDate,paymentMethod,grossSalesAmount,cancelAmount,refundAmount,orderCount\n"
			+ "2026-09-01,CARD,0,9223372036854775807,9223372036854775807,1\n");
		assertThat(result.validRows()).isEmpty();
		assertThat(result.invalidRows()).hasSize(1);
	}

	@Test
	void originalLineIsTraceableAfterBlankAndInvalidRows() {
		String original = "2026-09-02,CARD,\"1,000\",1";
		var result = parse("salesDate,paymentMethod,grossSalesAmount,orderCount\n\n2026-09-01,CARD,bad,1\n" + original + "\n");
		assertThat(result.sourceRows()).singleElement().satisfies(row -> {
			assertThat(row.rowNumber()).isEqualTo(2);
			assertThat(row.sourceLineNumber()).isEqualTo(4);
			assertThat(row.rawLine()).isEqualTo(original);
			assertThat(row.value().grossSalesAmount()).isEqualTo(1000L);
		});
	}

	private StandardPosFileParser.Result parse(String text) {
		return parser.parse(11L, "S1", new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
	}
}
