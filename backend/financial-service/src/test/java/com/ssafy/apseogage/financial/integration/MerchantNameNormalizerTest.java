package com.ssafy.apseogage.financial.integration;
import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.common.text.MerchantNameNormalizer;
import org.junit.jupiter.api.Test;
class MerchantNameNormalizerTest {
    @Test void onlyNormalizesWidthAndWhitespace() {
        assertThat(MerchantNameNormalizer.normalize("  ＡＢＣ\t㈜  서울\u00a0 ")).isEqualTo("ABC (주) 서울");
        assertThat(MerchantNameNormalizer.normalize("AbC (주)-서울")).isEqualTo("AbC (주)-서울");
        String value = MerchantNameNormalizer.normalize("  합성  식자재 Ａ ");
        assertThat(MerchantNameNormalizer.normalize(value)).isEqualTo(value);
    }
    @Test void doesNotMakeUnknownOrOverlongMerchantsMatch() {
        assertThat(MerchantNameNormalizer.normalize(null)).isNull();
        assertThat(MerchantNameNormalizer.normalize(" \t\n\u2003")).isNull();
        assertThat(MerchantNameNormalizer.normalize("가".repeat(256))).isNull();
        assertThat(MerchantNameNormalizer.normalize("가".repeat(255))).hasSize(255);
    }
}
