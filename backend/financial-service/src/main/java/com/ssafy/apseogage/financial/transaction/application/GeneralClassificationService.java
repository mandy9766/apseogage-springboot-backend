package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.domain.GeneralClassificationPolicy;
import com.ssafy.apseogage.financial.transaction.domain.TransactionCategory;
import com.ssafy.apseogage.financial.transaction.infrastructure.GeneralClassificationReader;
import java.math.BigDecimal;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** Read-only proposals. TX-02 remains the only confirmation/write path. No long DB transaction around LLM. */
@Service
public class GeneralClassificationService {
    public record Proposal(String transactionId, String category, BigDecimal confidence, String source,
        String reason, boolean needsConfirmation) {}
    private final GeneralClassificationReader reader;
    private final ObjectProvider<GeneralClassificationGateway> gateway;
    public GeneralClassificationService(GeneralClassificationReader reader, ObjectProvider<GeneralClassificationGateway> gateway) {
        this.reader = reader; this.gateway = gateway;
    }
    public Proposal suggest(long business, long store, String id) {
        var evidence = reader.find(business, store, id).orElseThrow(() -> new BusinessException(ErrorCode.TRANSACTION_NOT_FOUND));
        boolean userDecision = evidence.confirmed() || java.util.Set.of("USER", "USER_INPUT").contains(evidence.source());
        boolean storedRule = java.util.Set.of("RULE", "MERCHANT_RULE").contains(evidence.source())
            && evidence.category() != null && !"UNKNOWN".equals(evidence.category());
        if (userDecision || storedRule) {
            return new Proposal(id, evidence.category() == null ? "UNKNOWN" : evidence.category(), BigDecimal.ONE,
                userDecision ? "USER_INPUT" : "MERCHANT_RULE",
                userDecision ? "사용자가 확정한 분류를 유지합니다." : "기존 규칙 분류를 유지합니다.", true);
        }
        var byRule = ruleProposal(evidence);
        if (byRule != null) return byRule;
        var text = com.ssafy.apseogage.financial.transaction.domain.ClassificationText.retain(
            java.util.Arrays.asList(evidence.merchant(), evidence.description(), evidence.memo()));
        if (text.isEmpty()) return unknown(id, "거래 목적을 판단할 근거가 부족합니다. 직접 분류해 주세요.");
        var ai = gateway.getIfAvailable();
        if (ai == null) throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        var result = ai.suggest(evidence.direction(), text);
        if (!reader.find(business, store, id).filter(evidence::equals).isPresent())
            throw new BusinessException(ErrorCode.CLASSIFICATION_SCOPE_CHANGED);
        if (result == null || result.confidence() == null || result.confidence().signum() < 0
            || result.confidence().compareTo(BigDecimal.ONE) > 0 || result.reason() == null
            || result.reason().isBlank() || result.reason().length() > 500)
            throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
        try { TransactionCategory.valueOf(result.category()); }
        catch (RuntimeException invalid) { throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR); }
        if ("UNKNOWN".equals(result.category()) || result.confidence().compareTo(new BigDecimal("0.60")) < 0
            || !GeneralClassificationPolicy.compatible(result.category(), evidence.direction()))
            return unknown(id, "AI 제안의 근거 또는 신뢰도가 부족합니다. 직접 분류해 주세요.");
        return new Proposal(id, result.category(), result.confidence().setScale(4, java.math.RoundingMode.DOWN), "AI_INTERPRETED", result.reason(), true);
    }
    /** 결정적 키워드 규칙만 본다. AI 를 부르지 않는다. 규칙이 답하지 않으면 {@code null}. */
    public Proposal ruleProposal(GeneralClassificationReader.Evidence evidence) {
        var words = GeneralClassificationPolicy.keywords(evidence.description(), evidence.memo());
        var category = GeneralClassificationPolicy.rule(evidence.eventType(), evidence.sourceType(), evidence.direction(), words);
        if (category == null) return null;
        return new Proposal(evidence.id(), category, BigDecimal.ONE, "MERCHANT_RULE",
            "POS_SALE".equals(evidence.eventType()) ? "POS 매출 원본에 따른 매출 분류입니다. 계좌 입금과는 별개입니다."
                : "거래 방향과 일반 용어(" + String.join(", ", words) + ")에 따른 규칙 제안입니다.", true);
    }
    private static Proposal unknown(String id, String reason) {
        return new Proposal(id, "UNKNOWN", BigDecimal.ZERO, "UNCLASSIFIED", reason, true);
    }
}
