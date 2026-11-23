package com.ssafy.apseogage.financial.pattern;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.pattern.application.*;
import com.ssafy.apseogage.financial.pattern.domain.*;
import com.ssafy.apseogage.financial.pattern.infrastructure.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class RecurringDetectionPipelineTest {
    @Autowired RecurringDetectionPipeline pipeline;
    @Autowired RecurringCandidateAiClassification ai;
    @Autowired RecurringCandidateQuery query;
    @Autowired RecurringCandidateDecision decision;
    @Autowired RecurringPatternRepository patterns;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.ssafy.apseogage.financial.transaction.application.TransactionClassificationChange change;
    @Autowired RecurringCandidateBulkConfirm bulk;
    @MockitoBean TransactionClassificationGateway gateway;

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM financial.recurring_pattern_event");
        patterns.deleteAll();
        jdbc.update("UPDATE financial.cash_flow_event SET owning_change_id=NULL");
        jdbc.update("DELETE FROM financial.transaction_classification_change");
        jdbc.update("DELETE FROM financial.cash_flow_event");
        jdbc.update("DELETE FROM financial.classification_rule");
        reset(gateway);
        when(gateway.suggest(any())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(patterns.count()).isPositive();
            return new TransactionClassificationGateway.Suggestion(RecurringCategory.SUBSCRIPTION, 7800, "월 이용료 성격의 지출입니다.");
        });
    }

    @AfterEach void clearTransactionAuditFixtures() {
        jdbc.update("UPDATE financial.cash_flow_event SET owning_change_id=NULL");
        jdbc.update("DELETE FROM financial.transaction_classification_change");
    }

    void events(long business, Long store, String merchant, String description, int day) {
        for (int month = 6; month <= 8; month++) event(business, store, merchant, description, month, day, 100000);
    }

    void event(long business, Long store, String merchant, String description, int month, int day, long amount) {
        jdbc.update("""
            INSERT INTO financial.cash_flow_event
            (business_id, store_id, public_id, event_type, direction, amount, flow_status,
             occurred_at, source_type, affects_cash_balance, is_excluded, is_one_time,
             created_at, updated_at, classification_source, user_confirmed, review_status,
             counterparty_name_normalized, description, category)
            VALUES (?, ?, ?, 'OTHER', 'OUT', ?, 'OBSERVED', ?, 'BANK', true, false, false,
                    now(), now(), 'MERCHANT_RULE', false, 'NONE', ?, ?, 'UNCLASSIFIED')
            """, business, store, "cfe_" + UUID.randomUUID().toString().replace("-", ""), amount,
                OffsetDateTime.of(2026, month, day, 12, 0, 0, 0, ZoneOffset.ofHours(9)), merchant, description);
    }

    @Test void storesEvidenceCallsAiAfterCommitAndListsSuggestion() {
        events(77, 42L, "상대방A", "김개인 계좌110-222 월 이용료", 5);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        var listed = query.list(77, 42, null, 0, 20).getContent();
        assertThat(listed).hasSize(1);
        assertThat(listed.getFirst().pattern().getCategorySource()).isEqualTo(ClassificationSource.AI_INTERPRETED);
        assertThat(listed.getFirst().evidence()).hasSize(3);
        assertThat(listed.getFirst().pattern().getConfirmedCategory()).isNull();
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.recurring_pattern_event", Integer.class)).isEqualTo(3);
        verify(gateway, times(1)).suggest(any());
    }

    @Test void evidenceChangeDuringAiAndLaterDetectionRemainsForIndividualReview() {
        events(77,42L,"상대방A","월 이용료",5);
        String eventId = jdbc.queryForList("SELECT public_id FROM financial.cash_flow_event ORDER BY cash_flow_event_id",String.class).getFirst();
        doAnswer(call -> {
            markOneTime(eventId,true);
            return new TransactionClassificationGateway.Suggestion(RecurringCategory.SUBSCRIPTION,7800,"오래된 근거");
        }).when(gateway).suggest(any());
        pipeline.beforeAnalysis(77, 42L, () -> {});
        String candidateId = patterns.findAll().getFirst().getPublicId();
        assertThat(patterns.findAll().getFirst().getReviewReason()).isEqualTo(ReviewReason.EVIDENCE_CHANGED);
        assertThat(patterns.findAll().getFirst().getConfirmedCategory()).isNull();
        markOneTime(eventId,false);
        reset(gateway);
        event(77,42L,"상대방A","월 이용료",9,5,900000);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        var row = patterns.findAll().getFirst();
        assertThat(row.getReviewReason()).isEqualTo(ReviewReason.EVIDENCE_CHANGED);
        assertThat(row.getOccurrenceCount()).isEqualTo(3);
        assertThat(row.getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
        assertThatThrownBy(() -> ai.classify(77,42L,candidateId))
            .isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        verifyNoInteractions(gateway);
        var result = bulk.apply(77,42,"changed-evidence-key",PatternStatus.CONFIRMED,List.of(candidateId));
        assertThat(result.failedCount()).isEqualTo(1);
        assertThat(patterns.findAll().getFirst().getPatternStatus()).isEqualTo(PatternStatus.DETECTED);
        decision.apply(77,42,candidateId,PatternStatus.MODIFIED,RecurringCategory.SUPPLY,500L,null,null);
        assertThat(patterns.findAll().getFirst().getPatternStatus()).isEqualTo(PatternStatus.MODIFIED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.recurring_pattern_evidence_change",Integer.class)).isGreaterThanOrEqualTo(2);
    }

    private void markOneTime(String eventId, boolean value) {
        change.apply(77,42,1,"evidence-test",eventId,
            com.ssafy.apseogage.financial.transaction.domain.ApplyScope.THIS_ONLY,
            new com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision(null,null,null,null,value),null);
    }

    @Test void scopesDetectionAndRejectsNonEvidence() {
        events(77, 42L, "허용", "월 이용료", 5);
        events(77, 43L, "다른매장", "월 이용료", 6);
        events(78, 42L, "다른사업장", "월 이용료", 7);
        events(77, null, "공용", "월 이용료", 8);
        for (String merchant : List.of("일회성", "제외", "예측", "비현금", "유입")) events(77, 42L, merchant, "월 이용료", 10);
        events(77, 42L, null, "월 이용료", 11);
        jdbc.update("UPDATE financial.cash_flow_event SET is_one_time=true WHERE counterparty_name_normalized='일회성'");
        jdbc.update("UPDATE financial.cash_flow_event SET is_excluded=true, exclude_reason='PERSONAL' WHERE counterparty_name_normalized='제외'");
        jdbc.update("UPDATE financial.cash_flow_event SET flow_status='EXPECTED' WHERE counterparty_name_normalized='예측'");
        jdbc.update("UPDATE financial.cash_flow_event SET affects_cash_balance=false WHERE counterparty_name_normalized='비현금'");
        jdbc.update("UPDATE financial.cash_flow_event SET direction='IN' WHERE counterparty_name_normalized='유입'");
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll()).singleElement().satisfies(p -> assertThat(p.getMerchantNameNormalized()).isEqualTo("허용"));
        pipeline.beforeAnalysis(77, null, () -> {});
        assertThat(patterns.findAll()).hasSize(2);
    }

    @Test void refreshesUnansweredEvidenceButPreservesDecision() {
        events(77, 42L, "상대방A", "월 이용료", 5);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        String id = patterns.findAll().getFirst().getPublicId();
        event(77, 42L, "상대방A", "월 이용료", 9, 5, 300000);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findByPublicIdAndBusinessId(id, 77).orElseThrow().getOccurrenceCount()).isEqualTo(4);
        assertThat(query.list(77, 42, null, 0, 20).getContent().getFirst().evidence()).hasSize(4);
        decision.apply(77, 42, id, PatternStatus.MODIFIED, RecurringCategory.RENT, 123L, null, null);
        event(77, 42L, "상대방A", "월 이용료", 9, 6, 400000);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        var row = patterns.findByPublicIdAndBusinessId(id, 77).orElseThrow();
        assertThat(row.getConfirmedCategory()).isEqualTo(RecurringCategory.RENT);
        assertThat(row.getConfirmedAmount()).isEqualTo(123);
        assertThat(row.getOccurrenceCount()).isEqualTo(4);
    }

    @Test void boundedFailedAttemptsRotateOnNextCollection() {
        for (int i = 0; i < 7; i++) events(77, 42L, "상대방" + i, "월 이용료", i + 2);
        List<String> seen = new ArrayList<>();
        doAnswer(call -> { seen.add("attempt"); throw new IllegalStateException("private"); }).when(gateway).suggest(any());
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.count()).isEqualTo(7);
        assertThat(seen).hasSize(5);
        doReturn(new TransactionClassificationGateway.Suggestion(RecurringCategory.SUBSCRIPTION, 7800, "근거")).when(gateway).suggest(any());
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll().stream().filter(p -> p.getCategorySource() == ClassificationSource.AI_INTERPRETED)).hasSize(5);
    }

    @Test void userEvidenceDecisionDuringAiWins() {
        events(77, 42L, "상대방A", "월 이용료", 5);
        doAnswer(call -> {
            jdbc.update("UPDATE financial.cash_flow_event SET category='RENT', user_confirmed=true, classification_source='USER_INPUT', classification_version=classification_version+1");
            return new TransactionClassificationGateway.Suggestion(RecurringCategory.SUBSCRIPTION, 7800, "오래된 근거");
        }).when(gateway).suggest(any());
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll().getFirst().getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll().getFirst().getSuggestedCategory()).isEqualTo(RecurringCategory.RENT);
    }

    @Test void sameDayPayeesKeepUncertainty() {
        events(77, 42L, "사람A", "이체", 25);
        events(77, 42L, "사람B", "이체", 25);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll()).hasSize(2).allSatisfy(p -> {
            assertThat(p.getPayeeCount()).isEqualTo(2);
            assertThat(p.getReviewReason()).isEqualTo(ReviewReason.PAYEE_COUNT_UNCERTAIN);
            assertThat(p.getSuggestedCategory()).isEqualTo(RecurringCategory.PAYROLL);
        });
        verifyNoInteractions(gateway);
    }

    @Test void manualAiRejectsExcludedAndOneTimeEvidence() {
        events(77, 42L, "상대방A", "월 이용료", 5);
        doThrow(new IllegalStateException("unavailable")).when(gateway).suggest(any());
        pipeline.beforeAnalysis(77, 42L, () -> {});
        String id = patterns.findAll().getFirst().getPublicId();
        reset(gateway);
        jdbc.update("UPDATE financial.cash_flow_event SET is_one_time=true");
        assertThat(ai.classify(77, 42L, id).getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
        jdbc.update("UPDATE financial.cash_flow_event SET is_one_time=false, is_excluded=true, exclude_reason='PERSONAL'");
        assertThat(ai.classify(77, 42L, id).getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
        verifyNoInteractions(gateway);
    }

    void rule(long business, Long store, String type, String merchant, String category) {
        jdbc.update("""
            INSERT INTO financial.classification_rule
            (business_id, store_id, public_id, created_by_user_id, rule_type, merchant_name_normalized,
             direction, category, apply_scope, rule_status, is_excluded, created_at, updated_at)
            VALUES (?, ?, ?, 1, ?, ?, 'OUT', ?, 'SAME_MERCHANT', 'ACTIVE', false, now(), now())
            """, business, store, "rule_"+UUID.randomUUID().toString().replace("-", ""), type, merchant, category);
    }

    @Test void userRuleUsesExactMerchantScopeAndOverridesBuiltIn() {
        events(77, 42L, "월세업체", "월 이용료", 5);
        events(77, 42L, "큰월세업체", "월 이용료", 7);
        rule(77, 42L, "USER_INPUT", "월세업체", "LEASE");
        rule(78, 42L, "USER_INPUT", "큰월세업체", "PAYROLL");
        rule(77, 43L, "USER_INPUT", "큰월세업체", "PAYROLL");
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll()).anySatisfy(p -> {
            assertThat(p.getMerchantNameNormalized()).isEqualTo("월세업체");
            assertThat(p.getSuggestedCategory()).isEqualTo(RecurringCategory.LEASE);
        }).anySatisfy(p -> {
            assertThat(p.getMerchantNameNormalized()).isEqualTo("큰월세업체");
            assertThat(p.getSuggestedCategory()).isEqualTo(RecurringCategory.RENT);
        });
        verifyNoInteractions(gateway);
    }

    @Test void legacyUnknownCriteriaAndUserCategoryConflictRemainManual() {
        events(77, 42L, "상대방A", "월 이용료", 5);
        events(77, 42L, "상대방B", "월 이용료", 8);
        rule(77, null, "DESCRIPTION", "상대방A", "PAYROLL");
        jdbc.update("UPDATE financial.cash_flow_event SET user_confirmed=true, classification_source='USER_INPUT', category=CASE WHEN extract(month from occurred_at)=6 THEN 'RENT' ELSE 'LEASE' END WHERE counterparty_name_normalized='상대방B'");
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll()).hasSize(2).allSatisfy(p -> {
            assertThat(p.getSuggestedCategory()).isEqualTo(RecurringCategory.UNCLASSIFIED);
            assertThat(p.isNeedsReview()).isTrue();
            ai.classify(77, 42L, p.getPublicId());
        });
        verifyNoInteractions(gateway);
    }

    @Test void userDecisionAppearingAfterAiRefreshesEvenWhenCategoryAgrees() {
        events(77, 42L, "상대방A", "월 이용료", 5);
        pipeline.beforeAnalysis(77, 42L, () -> {});
        jdbc.update("UPDATE financial.cash_flow_event SET user_confirmed=true, classification_source='USER_INPUT', category='SUBSCRIPTION'");
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll().getFirst().getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
        assertThat(patterns.findAll().getFirst().getCategoryReason()).contains("사용자 분류");
    }

    @Test void highConfidenceUnclassifiedResponseIsDiscarded() {
        events(77, 42L, "상대방A", "월 이용료", 5);
        doReturn(new TransactionClassificationGateway.Suggestion(RecurringCategory.UNCLASSIFIED, 9500, "근거 없음")).when(gateway).suggest(any());
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll().getFirst().getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
    }

    @Test void singleTransactionUserChoiceDoesNotClassifyWholeRecurringGroup() {
        events(77, 42L, "상대방A", "월 이용료", 5);
        jdbc.update("UPDATE financial.cash_flow_event SET user_confirmed=true, classification_source='USER_INPUT', category='RENT' WHERE extract(month from occurred_at)=6");
        pipeline.beforeAnalysis(77, 42L, () -> {});
        assertThat(patterns.findAll().getFirst().getSuggestedCategory()).isEqualTo(RecurringCategory.UNCLASSIFIED);
        verifyNoInteractions(gateway);
    }

    @Test void concurrentDetectionDoesNotDuplicateCandidatesOrEvidence() throws Exception {
        events(77, 42L, "상대방A", "이체", 5);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> pipeline.beforeAnalysis(77, 42L, () -> {}));
            var b = pool.submit(() -> pipeline.beforeAnalysis(77, 42L, () -> {}));
            a.get(20, TimeUnit.SECONDS); b.get(20, TimeUnit.SECONDS);
        }
        assertThat(patterns.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.recurring_pattern_event", Integer.class)).isEqualTo(3);
    }
}
