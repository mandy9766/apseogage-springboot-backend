package com.ssafy.apseogage.financial.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import java.util.List;

class GeneralClassificationPolicyTest {
    @Test void posSourceIsSalesWithoutClaimingCashInflow() {
        assertThat(GeneralClassificationPolicy.rule("POS_SALE", "POS", "IN", List.of())).isEqualTo("SALES");
        assertThat(GeneralClassificationPolicy.rule("BANK_TRANSACTION", "BANK", "IN", List.of())).isNull();
    }
    @Test void clearExpenseHasDirectionAndSafeEvidence() {
        assertThat(GeneralClassificationPolicy.rule("BANK_TRANSACTION", "BANK", "OUT", List.of("월세"))).isEqualTo("FIXED_OPEX");
        assertThat(GeneralClassificationPolicy.rule("BANK_TRANSACTION", "BANK", "IN", List.of("월세"))).isNull();
        assertThat(GeneralClassificationPolicy.rule("BANK_TRANSACTION", "BANK", "OUT", List.of("대출", "상환"))).isNull();
        assertThat(GeneralClassificationPolicy.rule("BANK_TRANSACTION", "BANK", "OUT", List.of("월세", "식자재"))).isNull();
    }
    // 운영 카드대금 적요 "KB국민카드 대금(소모품)". AI 가 금융비용으로 고르던 행이다 (2026-09-26 리허설).
    @Test void suppliesAreVariableOperatingCost() {
        var words = GeneralClassificationPolicy.keywords("KB국민카드 대금(소모품)", null);
        assertThat(words).containsExactly("소모품");
        assertThat(GeneralClassificationPolicy.rule("BANK_TRANSACTION", "BANK", "OUT", words)).isEqualTo("VARIABLE_OPEX");
    }
    @Test void neverSendsRawDescriptionOrIdentity() {
        assertThat(GeneralClassificationPolicy.keywords("홍길동 123-456 월세", "010-9999-9999")).containsExactly("월세");
        assertThat(GeneralClassificationPolicy.keywords("홍길동1234", null)).isEmpty();
    }

    /**
     * 한국어 적요는 조사·접미사를 달고 온다. 단어 경계를 보면 임대료의 임대, 현금매출의 매출을
     * 놓쳐 미분류가 쌓인다 — 이 한 가지로 운영에서 67건이었다 ({@code a7ddea4d}). 그래서
     * <b>부분 일치가 의도된 동작</b>이고, 이 테스트가 그것을 고정한다.
     *
     * <p>대가로 월세환불 같은 합성어에서 월세 가 뽑힌다. 그래도 분류가 잘못 확정되지는 않는다 —
     * 방향이 막고({@code clearExpenseHasDirectionAndSafeEvidence} 가 고정), AI 제안도
     * {@code user_confirmed=false} 로만 남는다 (FR-NORM-008). 어휘는 여전히 고정 목록뿐이라
     * 적요 원문이 나가지 않는다는 보증은 그대로다.
     */
    @Test void matchesKoreanSuffixesAndAcceptsCompoundFalsePositives() {
        assertThat(GeneralClassificationPolicy.keywords("임대료", null)).containsExactly("임대");
        assertThat(GeneralClassificationPolicy.keywords("현금매출", null)).containsExactly("매출");
        assertThat(GeneralClassificationPolicy.keywords("월세환불", null)).containsExactly("월세");
        // 합성어 오탐이 규칙을 확정하지 못한다는 짝 보증. 환불은 입금이고 월세는 지출 어휘다.
        assertThat(GeneralClassificationPolicy.rule("BANK_TRANSACTION", "BANK", "IN", List.of("월세"))).isNull();
    }
}
