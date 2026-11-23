package com.ssafy.apseogage.simulation.ai.whatif.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 플래너가 이름만 넘겨도 카드 이름과 똑같으면 그 프리셋으로 채운다 (2026-09-27 리허설: 장비 렌탈). */
class PresetByTitleTest {

	@Test
	void 카드_이름과_같으면_그_프리셋이다() {
		assertThat(WhatIfSimulateTool.presetByTitle("장비 렌탈")).isEqualTo("rent-equipment");
		assertThat(WhatIfSimulateTool.presetByTitle("장비렌탈")).isEqualTo("rent-equipment");
	}

	@Test
	void 커피머신_구매는_장비_구매로_이름이_바뀌었다() {
		assertThat(WhatIfSimulateTool.presetByTitle("장비 구매")).isEqualTo("buy-coffee-machine");
		assertThat(WhatIfSimulateTool.presetByTitle("장비 렌탈")).isEqualTo("rent-equipment");
	}

	@Test
	void 비슷한_이름은_짐작하지_않는다() {
		assertThat(WhatIfSimulateTool.presetByTitle("주방 장비 렌탈료")).isNull();
		assertThat(WhatIfSimulateTool.presetByTitle(null)).isNull();
	}
}
