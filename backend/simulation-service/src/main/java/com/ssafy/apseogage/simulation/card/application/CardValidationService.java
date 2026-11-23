package com.ssafy.apseogage.simulation.card.application;

import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.domain.CardExecutionValidator;
import com.ssafy.apseogage.simulation.card.domain.CardExecutionValidator.InputOrigin;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal input preflight. Requires verified scope, fixed Twin month and verified input provenance. */
@Service
public class CardValidationService {
    public record InputCheck(long scenarioVersion, YearMonth baseMonth,
            Map<String, List<CardExecutionValidator.Issue>> cardIssues) {
        public InputCheck { cardIssues = Map.copyOf(cardIssues); }
    }

    private final CardStorageService storage;

    public CardValidationService(CardStorageService storage) { this.storage = storage; }

    /** Does not grant execution permission or replace the atomic version check at Job acceptance. */
    @Transactional(readOnly = true)
    public InputCheck checkCurrentInputs(Scope scope, String scenarioId, long expectedVersion,
            YearMonth baseMonth, Map<String, InputOrigin> originsByCardId) {
        Objects.requireNonNull(baseMonth, "fixed Twin baseMonth");
        Objects.requireNonNull(originsByCardId, "verified input origins");
        var snapshot = storage.read(scope, scenarioId);
        if (snapshot.scenarioVersion() != expectedVersion) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        var issues = new LinkedHashMap<String, List<CardExecutionValidator.Issue>>();
        for (var card : snapshot.cards()) {
            var origin = originsByCardId.get(card.cardId());
            if (origin == null) throw new IllegalArgumentException("Verified input origin required for each card");
            issues.put(card.cardId(), CardExecutionValidator.validate(card, baseMonth, origin));
        }
        return new InputCheck(snapshot.scenarioVersion(), baseMonth, issues);
    }
}
