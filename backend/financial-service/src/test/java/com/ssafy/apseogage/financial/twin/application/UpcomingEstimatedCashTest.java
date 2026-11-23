package com.ssafy.apseogage.financial.twin.application;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.application.UpcomingEstimatedCash.Row;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineProjection.FutureCash;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 9/26 리허설 시드 모양: 기준일 9/26, 10/15 보험·10/20 대출·10/13 카드대금·10/27 세금·정산. */
class UpcomingEstimatedCashTest {
    static final LocalDate BASE=LocalDate.of(2026,9,26);
    static FutureCash cash(String key,String date,String direction,long amount,String category) {
        return new FutureCash(key,LocalDate.parse(date),direction,amount,category);
    }
    @Test void keepsMajorScheduledItemsInsideNextThirtyDaysInDateOrderAndMergesLoanPrincipalWithInterest() {
        var rows=UpcomingEstimatedCash.of(List.of(
                cash("loan-principal:loan-2026-10","2026-10-20","OUT",1_000_000,"LOAN_PRINCIPAL"),
                cash("loan-interest:loan-2026-10","2026-10-20","OUT",125_000,"LOAN_INTEREST"),
                cash("documented-other:plan-insurance","2026-10-15","OUT",560_000,"OPERATING_COST"),
                cash("card-bill:bill-2026-09","2026-10-13","OUT",1_234_567,"CARD_PAYMENT"),
                cash("card-unbilled:card_1:2026-10","2026-10-26","OUT",88_000,"CARD_PAYMENT"),
                cash("tax:tax-2026-10","2026-10-26","OUT",720_000,"TAX"),
                cash("settlement:stl-0928","2026-09-29","IN",1_170_000,"SALES"),
                // 매일·매주 추정 매출·계좌 구매는 "주요 예정" 이 아니다.
                cash("cash-sales:2026-09-27","2026-09-27","IN",300_000,"SALES"),
                cash("weekly-sales:CARD:2026-09-28","2026-10-06","IN",2_000_000,"SALES"),
                cash("purchase:p-1","2026-09-30","OUT",50_000,"MATERIAL_COST"),
                // 기준일 당일과 31일째는 창 밖이다.
                cash("tax:tax-today","2026-09-26","OUT",1,"TAX"),
                cash("loan-principal:loan-2026-11","2026-10-27","OUT",1_000_000,"LOAN_PRINCIPAL"),
                cash("unknown-prefix:x","2026-10-01","OUT",9,"OTHER")),BASE);
        assertThat(rows).containsExactly(
                new Row(LocalDate.parse("2026-09-29"),"IN",1_170_000,"SETTLEMENT","카드·배달 정산 입금"),
                new Row(LocalDate.parse("2026-10-13"),"OUT",1_234_567,"CARD_BILL","카드대금"),
                new Row(LocalDate.parse("2026-10-15"),"OUT",560_000,"SCHEDULED_EXPENSE","예정 지출"),
                new Row(LocalDate.parse("2026-10-20"),"OUT",1_125_000,"LOAN_REPAYMENT","대출 상환"),
                new Row(LocalDate.parse("2026-10-26"),"OUT",88_000,"CARD_BILL","카드대금"),
                new Row(LocalDate.parse("2026-10-26"),"OUT",720_000,"TAX","세금 납부"));
    }
    @Test void thirtiethDayIsInsideAndDifferentLoanInstallmentsOnTheSameDayStaySeparate() {
        var rows=UpcomingEstimatedCash.of(List.of(
                cash("loan-principal:a","2026-10-26","OUT",100,"LOAN_PRINCIPAL"),
                cash("loan-interest:b","2026-10-26","OUT",7,"LOAN_INTEREST")),BASE);
        assertThat(rows).extracting(Row::amount).containsExactly(7L,100L);
        assertThat(UpcomingEstimatedCash.of(List.of(),BASE)).isEmpty();
    }
}
