package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.pattern.domain.*;
import com.ssafy.apseogage.financial.pattern.infrastructure.*;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit analysis: detection/evidence commit together, then bounded AI calls run without a transaction. */
@Service
public class RecurringDetectionPipeline {
    private static final Logger log = LoggerFactory.getLogger(RecurringDetectionPipeline.class);
    private static final int MAX_AI_ATTEMPTS = 5;
    private final RecurringDetectionReader reader;
    private final RecurringPatternRepository patterns;
    private final RecurringPatternEventRepository links;
    private final RecurringCandidateAiClassification ai;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public RecurringDetectionPipeline(RecurringDetectionReader reader, RecurringPatternRepository patterns,
            RecurringPatternEventRepository links, RecurringCandidateAiClassification ai,
            TransactionTemplate transactions, Clock clock) {
        this.reader = reader; this.patterns = patterns; this.links = links;
        this.ai = ai; this.transactions = transactions; this.clock = clock;
    }

    public void beforeAnalysis(long businessId, Long storeId, Runnable checkpoint) {
        checkpoint.run();
        List<String> pending = transactions.execute(status -> { checkpoint.run(); return detectAndStore(businessId, storeId); });
        // Failed or budget-deferred rows are reconsidered by later analysis, oldest attempt first.
        for (String id : pending.stream().limit(MAX_AI_ATTEMPTS).toList()) {
            checkpoint.run();
            try { ai.classify(businessId, storeId, id, checkpoint); }
            catch (RuntimeException failed) { log.warn("recurring.ai.skipped code=CLASSIFICATION_FAILED"); }
            checkpoint.run();
        }
    }

    private List<String> detectAndStore(long businessId, Long storeId) {
        reader.lockBusiness(businessId);
        var rules = reader.rules(businessId, storeId);
        var evidence = reader.read(businessId, storeId, LocalDate.now(clock));
        var byId = evidence.stream().collect(Collectors.toMap(e -> e.sample().cashFlowEventId(), e -> e));
        var detected = RecurringDetector.detect(evidence.stream().map(RecurringDetectionReader.Evidence::sample).toList(),
                LocalDate.now(clock));
        Map<CandidateKey, PayeeCluster> clusters = new HashMap<>();
        for (var cluster : PayeeClusterer.cluster(detected).clusters())
            for (var member : cluster.members()) clusters.put(member.key(), cluster);
        List<RecurringPatternEntity> pending = new ArrayList<>();
        for (var candidate : detected) {
            var group = candidate.key().group();
            var selected = candidate.evidenceEventIds().stream().map(byId::get).toList();
            var applicable = rules.stream().filter(r -> applies(r, group.merchantNameNormalized())).toList();
            if (applicable.stream().anyMatch(RecurringDetectionReader.Rule::excluded)) continue;
            boolean unsupported = rules.stream().anyMatch(r -> unsupported(r, group.merchantNameNormalized()));
            var judgement = judge(group.merchantNameNormalized(), selected, applicable, unsupported);
            var cluster = clusters.get(candidate.key());
            Integer payees = cluster == null ? null : cluster.payeeCount();
            if (cluster != null && judgement.category() == RecurringCategory.UNCLASSIFIED
                    && judgement.alternatives().isEmpty() && !unsupported
                    && selected.stream().noneMatch(RecurringDetectionReader.Evidence::userDecided))
                judgement = CategoryClassifier.classifyPayeeCluster(cluster);
            var review = CandidateReview.strongest(CandidateReview.of(candidate, judgement).reason(),
                    payees != null ? ReviewReason.PAYEE_COUNT_UNCERTAIN : null);
            var existing = patterns.findByCandidateKeyForUpdate(businessId, storeId, group.direction(),
                    group.merchantNameNormalized(), candidate.key().frequency());
            RecurringPatternEntity row;
            Instant now = clock.instant();
            boolean changed;
            if (existing.isPresent()) {
                row = existing.get();
                if (row.isProcessed() || row.isEvidenceChanged() || row.getConfirmedCategory() != null) continue;
                var oldEvidence = links.findByRecurringPatternIdOrderByCashFlowEventIdAsc(row.getRecurringPatternId())
                        .stream().map(RecurringPatternEventEntity::getCashFlowEventId).toList();
                changed = !new HashSet<>(oldEvidence).equals(new HashSet<>(candidate.evidenceEventIds()))
                        || row.getAverageAmount() != candidate.averageAmount()
                        || !Objects.equals(row.getPayeeCount(), payees)
                        || (selected.stream().anyMatch(RecurringDetectionReader.Evidence::userDecided)
                            && (row.getSuggestedCategory() != judgement.category()
                                || row.getCategorySource() == ClassificationSource.AI_INTERPRETED))
                        || (row.getCategorySource() == ClassificationSource.AI_INTERPRETED
                            && (unsupported || !applicable.isEmpty() || judgement.category() != RecurringCategory.UNCLASSIFIED))
                        || (row.getCategorySource() == ClassificationSource.MERCHANT_RULE
                            && (row.getSuggestedCategory() != judgement.category()
                                || !Objects.equals(row.getCategoryReason(), judgement.reason())));
                if (changed) {
                    row.refreshDetection(candidate, judgement, review, payees, now);
                    links.deleteByRecurringPatternId(row.getRecurringPatternId());
                    links.flush();
                }
            } else {
                row = patterns.saveAndFlush(RecurringPatternEntity.detected(
                        PublicId.generate(PublicId.Prefix.RECURRING_PATTERN).value(), candidate, judgement, review, payees, now));
                changed = true;
            }
            if (changed) links.saveAll(RecurringPatternEventEntity.linkAll(row.getRecurringPatternId(), candidate.evidenceEventIds(), now));
            if (!unsupported && selected.stream().noneMatch(RecurringDetectionReader.Evidence::userDecided)
                    && applicable.isEmpty() && row.getCategorySource() == ClassificationSource.MERCHANT_RULE
                    && row.getSuggestedCategory() == RecurringCategory.UNCLASSIFIED
                    && (row.getMerchantNameNormalized() != null && !row.getMerchantNameNormalized().isBlank() || !row.alternativeCategories().isEmpty() || !com.ssafy.apseogage.financial.transaction.domain.ClassificationText.retain(selected.stream()
                            .map(e -> e.sample().description()).filter(Objects::nonNull).toList()).isEmpty())) pending.add(row);
        }
        var selected = pending.stream().sorted(Comparator.comparing(RecurringPatternEntity::getUpdatedAt)
                .thenComparing(RecurringPatternEntity::getRecurringPatternId)).limit(MAX_AI_ATTEMPTS).toList();
        selected.forEach(row -> row.recordAiAttempt(clock.instant()));
        return selected.stream().map(RecurringPatternEntity::getPublicId).toList();
    }

    private static boolean applies(RecurringDetectionReader.Rule rule, String merchant) {
        if (rule.direction() != null && !"OUT".equals(rule.direction())) return false;
        if (rule.merchant() == null || rule.merchant().isBlank()) return false;
        return "USER_INPUT".equals(rule.type()) && "SAME_MERCHANT".equals(rule.scope())
                ? merchant.equals(rule.merchant())
                : "MERCHANT".equals(rule.type()) && merchant.contains(rule.merchant());
    }

    private static boolean unsupported(RecurringDetectionReader.Rule rule, String merchant) {
        if (rule.direction() != null && !"OUT".equals(rule.direction())) return false;
        if ("MERCHANT_RULE".equals(rule.type()) || applies(rule, merchant)) return false;
        if ("USER_INPUT".equals(rule.type()) || "MERCHANT".equals(rule.type())) return false;
        // Legacy DESCRIPTION/AMOUNT_RANGE rows carry no usable description/amount criteria in this schema.
        return rule.merchant() == null || merchant.equals(rule.merchant());
    }

    private static CategoryJudgement judge(String merchant, List<RecurringDetectionReader.Evidence> evidence,
            List<RecurringDetectionReader.Rule> rules, boolean unsupported) {
        var userCategories = evidence.stream().filter(RecurringDetectionReader.Evidence::userDecided)
                .map(RecurringDetectionReader.Evidence::userCategory).distinct().toList();
        if (!userCategories.isEmpty()) {
            if (userCategories.size() == 1 && userCategories.getFirst() != null
                    && evidence.stream().allMatch(RecurringDetectionReader.Evidence::userDecided)) {
                try {
                    var category = RecurringCategory.valueOf(userCategories.getFirst());
                    if (category != RecurringCategory.UNCLASSIFIED)
                        return new CategoryJudgement(category, ClassificationSource.MERCHANT_RULE, 10000,
                                "근거 거래의 사용자 분류를 유지합니다. 반복 여부는 확인이 필요합니다.", false, null, List.of(), null);
                } catch (IllegalArgumentException ignored) { }
            }
            return manual("근거 거래의 사용자 분류를 확인해야 합니다.");
        }
        if (unsupported) return manual("저장된 사용자 규칙의 적용 조건을 확인해야 합니다.");
        List<MerchantRule> userRules = new ArrayList<>();
        for (var rule : rules) {
            if (rule.category() == null) continue;
            try {
                userRules.add(MerchantRule.user(RecurringCategory.valueOf(rule.category()), merchant, MerchantRule.Target.MERCHANT));
            } catch (IllegalArgumentException invalid) { return manual("사용자 규칙의 분류를 확인해야 합니다."); }
        }
        return CategoryClassifier.classify(merchant, evidence.stream().map(e -> e.sample().description())
                .filter(Objects::nonNull).toList(), MerchantRuleSet.withUserRules(userRules));
    }

    private static CategoryJudgement manual(String reason) {
        return new CategoryJudgement(RecurringCategory.UNCLASSIFIED, ClassificationSource.MERCHANT_RULE,
                0, reason, true, ReviewReason.UNCLASSIFIED, List.of(), null);
    }
}
