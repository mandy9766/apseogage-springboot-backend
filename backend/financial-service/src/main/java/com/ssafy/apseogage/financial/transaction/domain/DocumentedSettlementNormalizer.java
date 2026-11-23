package com.ssafy.apseogage.financial.transaction.domain;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import java.time.*;
import java.util.Map;

/** Statement amounts and dates, never POS-derived assumptions. Constructed by the import owner. */
public final class DocumentedSettlementNormalizer implements CashFlowNormalizer<DocumentedSettlementNormalizer.Statement> {
    public record Statement(String sourceRef,String channel,LocalDate from,LocalDate to,long gross,long deduction,long net,
            LocalDate dueDate,String version,String hash) {}
    private final SourceRecordType type;
    public DocumentedSettlementNormalizer(SourceRecordType type) {
        if(type!=SourceRecordType.CARD_SETTLEMENT && type!=SourceRecordType.DELIVERY_SETTLEMENT)throw new IllegalArgumentException("Invalid settlement source");
        this.type=type;
    }
    @Override public SourceRecordType supports(){return type;}
    @Override public NormalizationRule rule(){return NormalizationRule.SOURCE_SETTLEMENT;}
    @Override public NormalizedCashFlow normalize(SourceRecordRef ref,Statement s) {
        if(ref.recordType()!=type || s.gross()<0 || s.deduction()<0 || Math.subtractExact(s.gross(),s.deduction())!=s.net()
            || s.from().isAfter(s.to()))throw new IllegalArgumentException("Invalid statement");
        return new NormalizedCashFlow(ref.businessId(),ref.storeId(),ref.sourceRecordId(),CashFlowEventType.SETTLEMENT,
            Direction.IN,s.net(),FlowStatus.EXPECTED,null,s.dueDate().atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
            TransactionCategory.UNKNOWN,description(s),CashFlowSourceType.SETTLEMENT_FILE,
            true,false,false,null,null,ClassificationSource.UNCLASSIFIED,null,
            Map.of("basis","SOURCE_DOCUMENTED","provenance","TEST_FIXTURE","seedVersion",s.version(),"manifestHash",s.hash(),
                "sourceRef",s.sourceRef(),"paymentChannel",s.channel(),"currency","KRW"),false,ReviewStatus.NEEDS_REVIEW);
    }
    /** 화면 문구일 뿐 멱등 키가 아니다 (키는 source_record + event_type). 원본 ID 는 metadata.sourceRef 에 남는다. */
    static String description(Statement s) {
        String label=switch(s.channel()){case "CARD"->"카드매출 정산";case "DELIVERY"->"배달앱 정산";default->"정산";};
        String period=day(s.from())+(s.from().equals(s.to())?"":"~"+day(s.to()));
        return label+" ("+period+" 판매분)";
    }
    private static String day(LocalDate d){return d.getMonthValue()+"/"+d.getDayOfMonth();}
}
