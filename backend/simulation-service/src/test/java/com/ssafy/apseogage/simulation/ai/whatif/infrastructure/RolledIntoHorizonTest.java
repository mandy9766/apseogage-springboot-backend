package com.ssafy.apseogage.simulation.ai.whatif.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import org.junit.jupiter.api.Test;

/** "내년 1월부터" 를 플래너가 지난 1월로 풀어도 계산 기간 안의 1월로 계산한다 (2026-09-27 리허설). */
class RolledIntoHorizonTest {

	private static final YearMonth BASE = YearMonth.of(2026, 9);

	@Test
	void 계산_기간보다_앞선_달은_1년_뒤가_기간_안이면_그_달이다() {
		assertThat(WhatIfSimulateTool.rolledIntoHorizon(YearMonth.of(2026, 1), BASE)).isEqualTo(YearMonth.of(2027, 1));
		assertThat(WhatIfSimulateTool.rolledIntoHorizon(YearMonth.of(2026, 8), BASE)).isEqualTo(YearMonth.of(2027, 8));
	}

	@Test
	void 기간_안이거나_뒤인_달은_그대로다() {
		assertThat(WhatIfSimulateTool.rolledIntoHorizon(YearMonth.of(2026, 12), BASE)).isNull();
		assertThat(WhatIfSimulateTool.rolledIntoHorizon(YearMonth.of(2027, 12), BASE)).isNull();
		assertThat(WhatIfSimulateTool.rolledIntoHorizon(null, BASE)).isNull();
	}

	@Test
	void 한_해_뒤에도_기간_밖이면_바꾸지_않는다() {
		assertThat(WhatIfSimulateTool.rolledIntoHorizon(YearMonth.of(2025, 5), BASE)).isNull();
	}
}
