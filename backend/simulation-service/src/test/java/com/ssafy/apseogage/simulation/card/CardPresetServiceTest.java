package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.ssafy.apseogage.simulation.card.application.CardPresetService;
import com.ssafy.apseogage.simulation.card.domain.CardPreset;
import com.ssafy.apseogage.simulation.card.domain.PresetInput;
import com.ssafy.apseogage.simulation.card.domain.PresetSelection;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CardPresetServiceTest {

	private CardPresetService service;

	@BeforeEach
	void setUp() {
		service = new CardPresetService(new StaticCardPresetCatalog());
	}

	@Test
	@DisplayName("기본 카탈로그는 승인된 26개와 분류별 순서를 그대로 제공한다")
	void listsOnlyApprovedCatalogInStableOrder() {
		List<CardPreset> all = service.list(null, null);

		assertThat(all).extracting(CardPreset::presetId).containsExactly(
				"hire-staff", "hire-part-timer", "raise-pay", "change-work-hours", "use-outsourcing",
				"buy-coffee-machine", "rent-equipment", "interior-renovation", "expand-store", "maintenance",
				"run-ads", "join-delivery-app", "launch-new-menu", "raise-price", "membership-coupon",
				"repay-loan", "take-loan", "renegotiate-rent", "tidy-insurance-tax",
				"change-supplier", "bulk-purchase", "improve-inventory",
				"material-price-rise", "settlement-delay", "revenue-drop", "sudden-expense");
		assertThat(all).extracting(CardPreset::presetId, CardPreset::title, CardPreset::icon).containsExactly(
				tuple("hire-staff", "직원 채용", "people"),
				tuple("hire-part-timer", "알바 채용", "people"),
				tuple("raise-pay", "급여 인상 · 보너스", "people"),
				tuple("change-work-hours", "근무시간 변경", "people"),
				tuple("use-outsourcing", "외주 활용", "people"),
				tuple("buy-coffee-machine", "장비 구매", "store"),
				tuple("rent-equipment", "장비 렌탈", "store"),
				tuple("interior-renovation", "인테리어 공사", "store"),
				tuple("expand-store", "매장 확장 · 이전", "store"),
				tuple("maintenance", "리모델링 · 유지보수", "store"),
				tuple("run-ads", "광고비 집행", "megaphone"),
				tuple("join-delivery-app", "배달앱 입점", "megaphone"),
				tuple("launch-new-menu", "신메뉴 출시", "megaphone"),
				tuple("raise-price", "가격 인상", "megaphone"),
				tuple("membership-coupon", "멤버십 · 쿠폰", "megaphone"),
				tuple("repay-loan", "대출 상환", "money"),
				tuple("take-loan", "추가 대출", "money"),
				tuple("renegotiate-rent", "임대료 재계약", "money"),
				tuple("tidy-insurance-tax", "보험 · 세금 정리", "money"),
				tuple("change-supplier", "원재료 거래처 변경", "box"),
				tuple("bulk-purchase", "대량 선구매", "box"),
				tuple("improve-inventory", "재고 관리 개선", "box"),
				tuple("material-price-rise", "원재료비 상승", "megaphone"),
				tuple("settlement-delay", "정산 지연", "box"),
				tuple("revenue-drop", "매출 급감", "megaphone"),
				tuple("sudden-expense", "돌발 지출", "bolt"));

		Map<CardPreset.Category, Long> counts = all.stream().collect(Collectors.groupingBy(
				CardPreset::category, () -> new EnumMap<>(CardPreset.Category.class), Collectors.counting()));
		assertThat(counts).containsExactlyInAnyOrderEntriesOf(Map.of(
				CardPreset.Category.STAFF, 5L,
				CardPreset.Category.FACILITY, 5L,
				CardPreset.Category.MARKETING, 5L,
				CardPreset.Category.FINANCE, 4L,
				CardPreset.Category.OPERATION, 3L,
				CardPreset.Category.EXTERNAL, 4L));
		assertThat(all).extracting(CardPreset::title).contains("직원 채용", "매장 확장 · 이전", "매출 급감");
		assertThat(service.select("settlement-delay").preset().icon()).isEqualTo("box");
		assertThat(all).allSatisfy(
				preset -> assertThat(service.select(preset.presetId()).preset().presetId())
						.isEqualTo(preset.presetId()));
	}

	@Test
	@DisplayName("모든 관계 참조는 같은 26개 카탈로그 안에서 해석된다")
	void relationReferencesResolveWithinCatalog() {
		List<CardPreset> all = service.list(null, null);
		Set<String> ids = all.stream().map(CardPreset::presetId).collect(Collectors.toSet());

		assertThat(ids).hasSize(26);
		assertThat(all).allSatisfy(preset -> {
			assertThat(preset.relatedPresetIds()).allMatch(ids::contains);
			assertThat(preset.conflictPresetIds()).allMatch(ids::contains);
		});
	}

	@Test
	@DisplayName("분류와 제목 검색은 원본 순서를 바꾸지 않는다")
	void filtersWithoutMutatingCatalog() {
		List<String> before = service.list(null, null).stream().map(CardPreset::presetId).toList();

		assertThat(service.list(CardPreset.Category.EXTERNAL, "정산"))
				.extracting(CardPreset::presetId)
				.containsExactly("settlement-delay");
		assertThat(service.list(null, "  ")).extracting(CardPreset::presetId).containsExactlyElementsOf(before);
		assertThat(service.list(null, null)).extracting(CardPreset::presetId).containsExactlyElementsOf(before);
	}

	@Test
	@DisplayName("선택마다 값이 빈 새 입력을 만들고 한 선택의 수정은 다른 선택과 정의에 새지 않는다")
	void selectionUpdatesAreIsolatedAndDoNotCopyExamples() {
		PresetSelection first = service.select("hire-staff");
		PresetSelection second = service.select("hire-staff");
		PresetInput firstDirect = first.input("direct");

		assertThat(first.preset().title()).isEqualTo("직원 채용");
		assertThat(firstDirect.integerValue()).isNull();
		assertThat(firstDirect.rateValue()).isNull();
		assertThat(firstDirect.source()).isNull();
		assertThat(firstDirect.confirmed()).isNull();
		assertThat(firstDirect.period()).isNull();

		PresetSelection edited = first.withInput(firstDirect
				.withIntegerValue(15_000L)
				.withSource(PresetInput.Source.USER)
				.withConfirmed(true)
				.withPeriod(new PresetInput.Period(0, 1)));

		assertThat(edited.input("direct").integerValue()).isEqualTo(15_000L);
		assertThat(first.input("direct").integerValue()).isNull();
		assertThat(second.input("direct").integerValue()).isNull();
		assertThat(service.select("hire-staff").input("direct").integerValue()).isNull();
	}

	@Test
	@DisplayName("없는 프리셋은 공통 RESOURCE_NOT_FOUND 업무 오류를 낸다")
	void unknownPresetFailsWithExistingBusinessError() {
		assertThatThrownBy(() -> service.select("extra-industry-card"))
				.isInstanceOfSatisfying(BusinessException.class,
						error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
	}

	@Test
	@DisplayName("사용자 정의 제목은 효과를 추론하거나 빠진 값을 채우지 않는다")
	void customSelectionUsesOnlyExplicitInputSemantics() {
		PresetInput unresolved = new PresetInput(
				"custom-direct", true,
				CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.UNRESOLVED,
				CardPreset.ValueUnit.UNRESOLVED,
				CardPreset.AmountMeaning.UNRESOLVED,
				null, null, null,
				CardPreset.Direction.NONE,
				null, null, null);

		PresetSelection custom = service.custom("매출 급감", List.of(unresolved));

		assertThat(custom.preset().presetId()).isNull();
		assertThat(custom.preset().title()).isEqualTo("매출 급감");
		assertThat(custom.input("custom-direct").effectMeaning()).isEqualTo(CardPreset.EffectMeaning.UNRESOLVED);
		assertThat(custom.input("custom-direct").integerValue()).isNull();
		assertThat(custom.input("custom-direct").rateValue()).isNull();
	}

	@Test
	@DisplayName("프리셋 안내는 숫자 예시 없이 정성 문구와 PRESET 출처·한계만 제공한다")
	void guidanceHasPresetProvenanceWithoutNumericExamples() {
		CardPreset.Guidance guidance = service.select("hire-staff").preset().guidance();

		assertThat(guidance.provenance()).isEqualTo(CardPreset.GuidanceProvenance.PRESET);
		assertThat(guidance.text()).isEqualTo("업무 처리 여력 확대");
		assertThat(guidance.limitations()).isNotEmpty();
		assertThat(service.list(null, null))
				.extracting(preset -> preset.guidance().text())
				.allSatisfy(text -> assertThat(text).doesNotContainPattern("[0-9%+\\-]"));
	}
}
