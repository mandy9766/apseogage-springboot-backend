package com.ssafy.apseogage.financial.transaction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationRuleStore;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationRuleStore.Rule;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter;
import com.ssafy.apseogage.financial.transaction.presentation.ClassificationRuleResponse;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

class ClassificationRuleOriginTest {

	@ParameterizedTest
	@CsvSource(value = {
			"MERCHANT, NULL, ACTIVE, USER_INPUT, false",
			"DESCRIPTION, NULL, ACTIVE, USER_INPUT, false",
			"AMOUNT_RANGE, NULL, ACTIVE, USER_INPUT, false",
			"MERCHANT, 42, ACTIVE, USER_INPUT, false",
			"DESCRIPTION, 42, ACTIVE, USER_INPUT, false",
			"AMOUNT_RANGE, 42, ACTIVE, USER_INPUT, false",
			"MERCHANT, 42, ARCHIVED, USER_INPUT, false",
			"DESCRIPTION, 42, REVERTED, USER_INPUT, false",
			"AMOUNT_RANGE, 42, SOMETHING_NEW, USER_INPUT, false",
			"USER_INPUT, NULL, ACTIVE, USER_INPUT, false",
			"USER_INPUT, 42, ACTIVE, USER_INPUT, true",
			"USER_INPUT, 42, REVERTED, USER_INPUT, false",
			"USER_INPUT, 42, ARCHIVED, USER_INPUT, false",
			"MERCHANT_RULE, 42, ACTIVE, MERCHANT_RULE, false"
	}, nullValues = "NULL")
	void responseKeepsOriginSeparateFromRevertEligibility(String storedType, Long storeId,
			String status, String expectedOrigin, boolean expectedRevertible) throws Exception {
		Rule rule = readStoredRule(storedType, storeId, status);
		var rules = mock(ClassificationRuleStore.class);
		when(rules.list(77, 42, 0, 20)).thenReturn(List.of(rule));
		when(rules.count(77, 42)).thenReturn(1L);
		var view = new ClassificationRuleQuery(rules).list(77, 42, 0, 20).getContent().get(0);
		var response = ClassificationRuleResponse.from(view);

		assertThat(response.createdBy()).isEqualTo(expectedOrigin);
		assertThat(response.revertible()).isEqualTo(expectedRevertible);
		assertThat(rule.storedType()).as("적용 대상의 저장값을 잃지 않는다").isEqualTo(storedType);
	}

	@ParameterizedTest
	@CsvSource(value = {
			"MERCHANT, NULL", "DESCRIPTION, NULL", "AMOUNT_RANGE, NULL",
			"MERCHANT, 42", "DESCRIPTION, 42", "AMOUNT_RANGE, 42",
			"USER_INPUT, NULL", "MERCHANT_RULE, 42"
	}, nullValues = "NULL")
	void unsupportedRuleIsRejectedBeforeAnyRestoreOrStatusWrite(String storedType, Long storeId)
			throws Exception {
		Rule rule = readStoredRule(storedType, storeId, "ACTIVE");
		var rules = mock(ClassificationRuleStore.class);
		var writer = mock(TransactionClassificationWriter.class);
		when(rules.lockByPublicId(77, 42, "rule_legacy")).thenReturn(Optional.of(rule));

		assertThatThrownBy(() -> new ClassificationRuleRevert(rules, writer, Clock.systemUTC())
				.revert(77, 42, 9001, "review-origin", "rule_legacy"))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RULE_NOT_REVERTIBLE));
		verifyNoInteractions(writer);
		verify(rules, never()).markReverted(anyLong(), any());
	}

	/** DB 연결만 대체하고 실제 저장값 매퍼부터 응답·되돌리기 제한까지 검증한다. */
	@SuppressWarnings("unchecked")
	private Rule readStoredRule(String storedType, Long storeId, String status) throws Exception {
		var jdbc = mock(JdbcClient.class);
		var statement = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
		JdbcClient.MappedQuerySpec<Rule> query = mock(JdbcClient.MappedQuerySpec.class);
		var row = mock(ResultSet.class);
		when(row.getLong("classification_rule_id")).thenReturn(501L);
		when(row.getString("public_id")).thenReturn("rule_legacy");
		when(row.getString("merchant_name_normalized")).thenReturn("레거시상점");
		when(row.getString("direction")).thenReturn("OUT");
		when(row.getString("category")).thenReturn("RENT");
		when(row.getString("rule_type")).thenReturn(storedType);
		when(row.getString("rule_status")).thenReturn(status);
		when(row.getBoolean("is_excluded")).thenReturn(false);
		when(row.getString("exclude_reason")).thenReturn(null);
		when(row.getObject("store_id")).thenReturn(storeId);
		when(row.getObject("created_at", OffsetDateTime.class))
				.thenReturn(OffsetDateTime.parse("2026-09-01T00:00:00+09:00"));
		when(jdbc.sql(anyString())).thenReturn(statement);
		when(statement.query(any(RowMapper.class))).thenAnswer(invocation -> {
			RowMapper<Rule> mapper = invocation.getArgument(0);
			Rule mapped = mapper.mapRow(row, 0);
			when(query.list()).thenReturn(List.of(mapped));
			return query;
		});
		return new ClassificationRuleStore(jdbc).list(77, 42, 0, 20).get(0);
	}
}
