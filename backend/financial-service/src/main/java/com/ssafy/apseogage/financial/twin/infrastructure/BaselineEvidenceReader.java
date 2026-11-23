package com.ssafy.apseogage.financial.twin.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.*;
import com.ssafy.apseogage.financial.importfile.domain.ImportDigest;
import com.ssafy.apseogage.financial.integration.domain.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Read inside the version-creation snapshot. Source declarations alone never attest ingestion. */
@Repository
public class BaselineEvidenceReader {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private static final ObjectMapper JSON=new ObjectMapper();
    private final JdbcClient jdbc;
    public BaselineEvidenceReader(JdbcClient jdbc) { this.jdbc=jdbc; }

    public BaselineEvidence read(TwinScope scope,Instant asOf) {
        var documents=rows("""
            SELECT jsonb_build_object('document',b.document,'version',b.dataset_version,'hash',b.manifest_hash,
              'observed',b.observed_at) value
            FROM financial.baseline_source_document b JOIN financial.data_source d USING(data_source_id)
            WHERE b.business_id=:business AND b.store_id IS NOT DISTINCT FROM CAST(:store AS bigint)
              AND d.business_id=b.business_id AND d.store_id=b.store_id AND d.is_mock AND d.provider='MOCK'
              AND d.seed_version=b.dataset_version AND b.observed_at<=:asOf
            ORDER BY b.observed_at,b.baseline_source_document_id
            """,scope,asOf);
        if(documents.isEmpty())return BaselineEvidence.unknown(asOf,"SOURCE_DOCUMENT_MISSING");
        if(documents.stream().map(d->text(d,"hash")).distinct().count()!=1)
            return BaselineEvidence.unknown(asOf,"CONFLICTING_SOURCE_DOCUMENTS");
        var captured=documents.getFirst();var doc=captured.path("document");
        String version=text(captured,"version"),hash=text(captured,"hash");
        Instant observed=instant(captured,"observed");
        var origin=new Origin("SOURCE_DOCUMENTED","TEST_FIXTURE",version,hash,observed);
        LocalDate today=asOf.atZone(SEOUL).toLocalDate();
        LocalDate from=date(doc.path("observationPeriod"),"start"),through=date(doc,"observationCutoff");
        var blockers=new TreeSet<String>();
        var ledger=doc.path("sourceLedger");
        var accounts=strings(doc.path("accountScope").path("includedAccountRefs"));
        var cards=strings(doc.path("accountScope").path("heldCardRefs"));
        var pos=pos(scope,asOf);
        var completeDays=verifiedDays(ledger.path("pos"),pos,today,version,hash,blockers);
        var bank=bank(scope,asOf);
        var postings=new ArrayList<BankPosting>();
        var bankByRef=new TreeMap<String,BankPosting>();
        boolean bankComplete=!accounts.isEmpty() && exactCashAccountScope(scope,asOf,accounts,ledger.path("accounts"),version,hash);
        for(var expected:ledger.path("bank")) {
            if(date(expected,"occurredDate").isAfter(today))continue;
            String ref=text(expected,"sourceRecordId");
            var candidates=bank.stream().filter(r->text(r,"external_record_id").equals(version+":BANK_TRANSACTION:"+ref)).toList();
            JsonNode account=null;
            for(var a:ledger.path("accounts"))if(text(a,"externalAccountId").equals(text(expected,"externalAccountId")))account=a;
            if(candidates.size()!=1 || account==null || !bankMatches(expected,candidates.getFirst(),account,version)) {
                bankComplete=false;continue;
            }
            var actual=candidates.getFirst();
            String category=text(actual,"category");
            String categoryOrigin="USER_CONFIRMED";
            if(!actual.path("user_confirmed").asBoolean()) {
                category=text(expected,"category");categoryOrigin="SOURCE_DOCUMENTED";
            }
            var posting=new BankPosting(text(actual,"public_id"),ref,text(expected,"externalAccountId"),
                text(actual,"bank_code"),text(actual.path("event_metadata"),"currency"),date(expected,"occurredDate"),
                text(actual,"direction"),actual.path("amount").asLong(),category,categoryOrigin,
                actual.path("user_confirmed").asBoolean()?actual.path("is_one_time").asBoolean():expected.path("oneTime").asBoolean(),
                instant(actual,"known_at"));
            postings.add(posting);bankByRef.put(ref,posting);
        }
        // Each declared account must actually be collected; one successful source is not all-account coverage.
        for(String account:accounts)if(postings.stream().noneMatch(p->p.accountRef().equals(account)))bankComplete=false;
        if(postings.size()!=bank.size())bankComplete=false;
        if(!bankComplete)blockers.add("BANK_SCOPE_OR_RECORDS_UNVERIFIED");
        var cardRows=cards(scope,asOf,from,through,version,hash);
        var purchases=new ArrayList<Purchase>();var bills=new ArrayList<CardBill>();
        var allCardSources=rows("""
            SELECT jsonb_build_object('data_source_id',data_source_id) value FROM financial.data_source
            WHERE business_id=:business AND source_type='HELD_CARD'
              AND (CAST(:store AS bigint) IS NULL OR store_id=:store OR store_id IS NULL)
            """,scope,asOf);
        var coveredCardSources=cardRows.stream().map(r->r.path("data_source_id").asLong()).collect(java.util.stream.Collectors.toSet());
        boolean cardComplete=!cards.isEmpty() && allCardSources.size()==cards.size()
            && allCardSources.stream().allMatch(s->coveredCardSources.contains(s.path("data_source_id").asLong()));
        var matchedCardRecords=new HashSet<Long>();
        var billAmounts=new HashMap<String,Long>();
        for(var expected:ledger.path("cardTransactions")) {
            if(date(expected,"date").isAfter(today))continue;
            var matches=matchingCard(cardRows,expected,scope.businessId(),version,hash,false);
            if(matches.size()!=1 || !same(matches.getFirst().path("projection"),expected,
                    "providerTransactionId","date","time","amount","status","billed","paymentStatus","categoryId","categoryName")
                    || !matchedCardRecords.add(matches.getFirst().path("source_record_id").asLong())) {
                cardComplete=false;continue;
            }
            if(!"APPROVED".equals(text(expected,"status")))continue;
            var actual=matches.getFirst();String bill=nullable(expected,"billRef");
            purchases.add(new Purchase(text(actual,"evidence_public_id"),date(expected,"date"),expected.path("amount").asLong(),
                text(expected,"categoryName"),"SOURCE_DOCUMENTED",text(expected,"cardRef"),bill,expected.path("oneTime").asBoolean(),instant(actual,"observed_at")));
            if(bill!=null)billAmounts.merge(bill,expected.path("amount").asLong(),Math::addExact);
        }
        for(var expected:ledger.path("cardBills")) {
            if(date(expected,"billingDate").isAfter(today))continue;
            String ref=text(expected,"sourceRecordId");
            var matches=matchingCard(cardRows,expected,scope.businessId(),version,hash,true);
            if(matches.size()!=1 || !same(matches.getFirst().path("projection"),expected,
                    "month","week","billingDate","totalAmount","status","paymentDate","paymentTime")
                    || billAmounts.getOrDefault(ref,0L)!=expected.path("totalAmount").asLong()
                    || !matchedCardRecords.add(matches.getFirst().path("source_record_id").asLong())) { cardComplete=false;continue; }
            var actual=matches.getFirst();var payment=bankByRef.get(text(expected,"bankPaymentRef"));
            LocalDate paid=optionalDate(expected,"paymentDate");
            String account=accountForCard(doc,text(expected,"cardRef"));
            boolean verified=payment!=null && "OUT".equals(payment.direction()) && payment.accountRef().equals(account)
                && payment.amount()==expected.path("totalAmount").asLong() && payment.date().equals(paid);
            if("PAID".equals(text(expected,"status")) && !verified)cardComplete=false;
            bills.add(new CardBill(text(actual,"evidence_public_id"),ref,text(expected,"cardRef"),date(expected,"billingDate"),
                expected.path("totalAmount").asLong(),date(expected,"scheduledPaymentDate"),paid,
                verified?payment.sourceKey():null,verified,instant(actual,"observed_at")));
        }
        for(String card:cards)if(purchases.stream().noneMatch(p->p.paymentInstrument().equals(card)))cardComplete=false;
        if(matchedCardRecords.size()!=cardRows.size())cardComplete=false;
        if(!cardComplete)blockers.add("CARD_PURCHASE_BILL_PAYMENT_UNVERIFIED");
        // Only verified bank expenses enter purchases; card repayments and transfers remain cash-only.
        var cardPaymentRefs=new HashSet<String>();
        ledger.path("cardBills").forEach(b->cardPaymentRefs.add(text(b,"bankPaymentRef")));
        for(var p:postings)if("OUT".equals(p.direction()) && !cardPaymentRefs.contains(p.sourceRef()) && !Set.of("CARD_PAYMENT","INTERNAL_TRANSFER","LOAN_PRINCIPAL","OWNER_WITHDRAWAL","TAX",
                "카드대금","계좌이체","대출원금","사업주인출","세금납부").contains(p.category()))
            purchases.add(new Purchase(p.sourceKey(),p.date(),p.amount(),p.category(),p.categoryOrigin(),p.accountRef(),null,p.oneTime(),p.observedAt()));
        var settlements=new ArrayList<Settlement>();
        var actualSettlements=settlements(scope,asOf);
        boolean settlementComplete=!ledger.path("settlements").isEmpty();
        for(var expected:ledger.path("settlements")) {
            if(date(expected,"salesPeriodEnd").isAfter(today))continue;
            String ref=text(expected,"sourceRecordId");
            var matches=actualSettlements.stream().filter(r->text(r,"external_record_id").equals(version+":SETTLEMENT:"+ref)).toList();
            if(matches.size()!=1 || !settlementMatches(expected,matches.getFirst())) {settlementComplete=false;continue;}
            var actual=matches.getFirst();
            var payment=bankByRef.get("tx-"+ref);
            boolean verified=payment!=null && "IN".equals(payment.direction()) && payment.amount()==expected.path("expectedNetAmount").asLong()
                && payment.date().equals(optionalDate(expected,"actualSettlementDate"))
                && payment.sourceKey().equals(text(actual,"bank_payment_key")) && Set.of("MATCHED","DELAYED").contains(text(actual,"match_status"));
            LocalDate actualDate=optionalDate(expected,"actualSettlementDate");
            if(!verified && actualDate!=null && !actualDate.isAfter(through))settlementComplete=false;
            settlements.add(new Settlement(text(actual,"cash_flow_public_id"),ref,text(expected,"paymentChannel"),date(expected,"salesPeriodStart"),
                date(expected,"salesPeriodEnd"),expected.path("grossAmount").asLong(),expected.path("deductionAmount").asLong(),
                expected.path("expectedNetAmount").asLong(),date(expected,"expectedSettlementDate"),verified?payment.sourceKey():null,
                verified,instant(actual,"known_at"),actualDate,
                expected.hasNonNull("status")?text(expected,"status"):actualDate!=null && !actualDate.isAfter(through)?"PAID":"PENDING"));
        }
        if(!settlementComplete)blockers.add("SETTLEMENT_COLLECTION_OR_RECONCILIATION_UNVERIFIED");
        var cardTerms=new ArrayList<CardTerms>();
        for(var r:doc.path("cardBillingRules"))cardTerms.add(new CardTerms(text(r,"cardRef"),r.path("closeDay").asInt(),r.path("paymentDayNextMonth").asInt(),text(r,"weekendAdjustment"),text(r,"withdrawalAccountRef")));
        var terms=new ArrayList<SettlementTerms>();
        for(var r:doc.path("settlementRules"))terms.add(new SettlementTerms(text(r,"channel"),text(r,"group"),r.path("lagBusinessDays").asInt(),r.path("deductionBasisPoints").asInt()));
        var taxes=new ArrayList<TaxNotice>();
        for(var r:doc.path("taxNotices"))taxes.add(new TaxNotice(text(r,"noticeId"),date(r,"dueDate"),r.path("amount").asLong(),text(r,"status")));
        var loans=new ArrayList<LoanInstallment>();
        int installmentIndex=0;
        for(var r:doc.path("futureLoanSchedule").path("installments")) {
            var principal=bankByRef.get(text(r,"bankPrincipalRef"));var interest=bankByRef.get(text(r,"bankInterestRef"));
            boolean paid=principal!=null && interest!=null && "OUT".equals(principal.direction()) && "OUT".equals(interest.direction())
                && principal.date().equals(date(r,"dueDate")) && interest.date().equals(date(r,"dueDate"))
                && principal.amount()==r.path("principal").asLong() && interest.amount()==r.path("interest").asLong();
            String status=r.hasNonNull("status")?text(r,"status"):"SCHEDULED";
            if("PAID".equals(status) && !paid)blockers.add("LOAN_PAYMENT_UNVERIFIED");
            loans.add(new LoanInstallment(date(r,"dueDate"),r.path("principal").asLong(),r.path("interest").asLong(),r.path("remainingPrincipal").asLong(),
                r.hasNonNull("sourceRef")?text(r,"sourceRef"):"/futureLoanSchedule/installments/"+installmentIndex,status,
                paid?principal.sourceKey():null,paid?interest.sourceKey():null,paid));
            installmentIndex++;
        }
        var transfers=new ArrayList<InternalTransfer>();var pairedBankKeys=new HashSet<String>();
        for(var r:doc.path("internalTransfers")) {
            var out=bankByRef.get(text(r,"outgoingBankRef"));var in=bankByRef.get(text(r,"incomingBankRef"));
            boolean valid=out!=null && in!=null && "OUT".equals(out.direction()) && "IN".equals(in.direction())
                && accounts.contains(out.accountRef()) && accounts.contains(in.accountRef()) && !out.accountRef().equals(in.accountRef())
                && out.amount()==in.amount() && out.date().equals(in.date()) && out.currency().equals(in.currency());
            transfers.add(new InternalTransfer(text(r,"sourceRef"),out==null?null:out.sourceKey(),in==null?null:in.sourceKey(),
                out==null?0:out.amount(),out==null?null:out.date(),valid));
            if(valid){pairedBankKeys.add(out.sourceKey());pairedBankKeys.add(in.sourceKey());}else blockers.add("INTERNAL_TRANSFER_UNVERIFIED");
        }
        for(var p:postings)if(Set.of("계좌이체","INTERNAL_TRANSFER").contains(p.category()) && !pairedBankKeys.contains(p.sourceKey()))blockers.add("INTERNAL_TRANSFER_UNVERIFIED");
        String cashRule=nullable(doc.path("accountScope"),"cashSalesDepositRule"),calendar=nullable(doc,"cashCalendarPolicy");
        LocalDate scheduleThrough=optionalDate(doc,"futureScheduleCoveredThrough");
        if(cashRule==null)blockers.add("CASH_SALES_RULE_UNKNOWN");
        if(calendar==null)blockers.add("BUSINESS_DAY_CALENDAR_UNKNOWN");
        if(scheduleThrough==null)blockers.add("FUTURE_SCHEDULE_COVERAGE_UNKNOWN");
        if(taxes.isEmpty())blockers.add("TAX_DOCUMENT_MISSING");if(loans.isEmpty())blockers.add("DEBT_DOCUMENT_MISSING");
        purchases.sort(Comparator.comparing(Purchase::date).thenComparing(Purchase::sourceKey));
        postings.sort(Comparator.comparing(BankPosting::date).thenComparing(BankPosting::sourceKey));
        bills.sort(Comparator.comparing(CardBill::closeDate).thenComparing(CardBill::sourceKey));
        settlements.sort(Comparator.comparing(Settlement::periodFrom).thenComparing(Settlement::sourceKey));
        var otherPayments=DocumentedOtherPayments.read(doc,observed,asOf,blockers);
        return new BaselineEvidence(asOf,List.of(origin),completeDays,from,through,bankComplete,cardComplete,settlementComplete,
            purchases,postings,bills,cardTerms,settlements,terms,taxes,loans,accounts,cards,new ArrayList<>(blockers),cashRule,calendar,scheduleThrough,transfers,otherPayments);
    }

    private List<LocalDate> verifiedDays(JsonNode declared,List<JsonNode> actual,LocalDate today,String version,String hash,Set<String> blockers) {
        var dates=new TreeMap<LocalDate,List<JsonNode>>();
        for(var r:declared)if(!date(r,"salesDate").isAfter(today))dates.computeIfAbsent(date(r,"salesDate"),d->new ArrayList<>()).add(r);
        var complete=new ArrayList<LocalDate>();
        for(var entry:dates.entrySet()) {
            boolean valid=true;var found=actual.stream().filter(r->date(r,"sales_date").equals(entry.getKey())).toList();
            if(found.size()!=entry.getValue().size())valid=false;
            for(var e:entry.getValue()) {
                var candidates=found.stream().filter(r->text(r,"payment_method").equals(text(e,"paymentMethod"))).toList();
                if(candidates.size()!=1) { valid=false;continue; }
                var a=candidates.getFirst();
                String canonical=String.join("|","POS_SALE",text(a,"data_source_id"),text(a,"store_id"),text(e,"salesDate"),text(e,"paymentMethod"),text(e,"grossSalesAmount"),text(e,"cancelAmount"),text(e,"refundAmount"),text(e,"netSalesAmount"),text(e,"orderCount"),text(e,"businessDay"));
                valid &= a.path("net_sales_amount").asLong()==e.path("netSalesAmount").asLong()
                    && a.path("gross_sales_amount").asLong()==e.path("grossSalesAmount").asLong()
                    && a.path("cancel_amount").asLong()==e.path("cancelAmount").asLong()
                    && a.path("refund_amount").asLong()==e.path("refundAmount").asLong()
                    && a.path("order_count").asInt()==e.path("orderCount").asInt()
                    && a.path("is_business_day").asBoolean()==e.path("businessDay").asBoolean()
                    && !a.path("excluded").asBoolean() && !a.path("one_time").asBoolean()
                    && a.path("import_succeeded").asBoolean()
                    && "TEST_FIXTURE".equals(text(a,"provenance_kind")) && version.equals(text(a,"dataset_version"))
                    && hash.equals(text(a,"manifest_hash")) && ImportDigest.bytes(canonical.getBytes(StandardCharsets.UTF_8)).equals(text(a,"source_fingerprint"));
            }
            if(valid)complete.add(entry.getKey());else blockers.add("POS_CHANNELS_OR_VALUES_UNVERIFIED");
        }
        return List.copyOf(complete);
    }
    private static boolean bankMatches(JsonNode e,JsonNode a,JsonNode account,String version) {
        var metadata=a.path("event_metadata");
        return text(a,"external_account_id").equals(text(e,"externalAccountId")) && version.equals(text(metadata,"seedVersion"))
            && text(a,"bank_code").equals(text(metadata,"bankCode")) && text(account,"bankCode").equals(text(a,"bank_code"))
            && "KRW".equals(text(account,"currency")) && text(account,"currency").equals(text(metadata,"currency"))
            && text(a,"external_account_id").equals(text(metadata,"externalAccountId"))
            && date(a,"date").equals(date(e,"occurredDate")) && text(a,"direction").equals(text(e,"direction"))
            && a.path("amount").asLong()==e.path("amount").asLong() && !a.path("is_excluded").asBoolean();
    }
    private static List<JsonNode> matchingCard(List<JsonNode> rows,JsonNode e,long business,String version,String hash,boolean bill) {
        String token=new CardTokens("apseogage-public-seed-held-card-v2").tokenOf(ProviderCode.MOCK,business,SecretText.of(version+":"+text(e,"cardRef")));
        String external=bill?"held-card:bill:"+text(e,"month")+":"+text(e,"week"):"held-card:transaction:"+text(e,"providerTransactionId");
        return rows.stream().filter(a->token.equals(text(a,"card_token")) && external.equals(text(a,"external_record_id"))
            && version.equals(text(a,"dataset_version")) && hash.equals(text(a,"manifest_hash"))).toList();
    }
    private static boolean settlementMatches(JsonNode e,JsonNode a) {
        return text(e,"paymentChannel").equals(text(a,"payment_channel")) && date(e,"salesPeriodStart").equals(date(a,"sales_period_start"))
            && date(e,"salesPeriodEnd").equals(date(a,"sales_period_end")) && e.path("grossAmount").asLong()==a.path("gross_amount").asLong()
            && e.path("deductionAmount").asLong()==a.path("deduction_amount").asLong() && e.path("expectedNetAmount").asLong()==a.path("expected_net_amount").asLong()
            && date(e,"expectedSettlementDate").equals(date(a,"due_date")) && !a.path("is_excluded").asBoolean();
    }
    private List<JsonNode> pos(TwinScope scope,Instant asOf) { return rows("""
        SELECT to_jsonb(p)||jsonb_build_object('source_fingerprint',s.source_fingerprint,'provenance_kind',f.provenance_kind,
          'dataset_version',f.dataset_version,'manifest_hash',f.manifest_hash,'excluded',coalesce(e.is_excluded,false),'one_time',coalesce(e.is_one_time,false),
          'import_succeeded',f.status='SUCCEEDED' AND f.completed_at<=:asOf) value
        FROM financial.pos_daily_sales p LEFT JOIN financial.source_record s ON s.source_record_id=p.source_record_id AND s.business_id=p.business_id AND s.store_id=p.store_id
        LEFT JOIN financial.import_file f ON f.import_file_id=s.import_file_id AND f.business_id=p.business_id AND f.store_id=p.store_id
        LEFT JOIN financial.cash_flow_event e ON e.source_record_id=s.source_record_id AND e.business_id=p.business_id AND e.store_id=p.store_id AND e.event_type='POS_SALE'
        WHERE p.business_id=:business AND p.store_id IS NOT DISTINCT FROM CAST(:store AS bigint)
          AND greatest(p.created_at,p.updated_at,s.received_at,s.updated_at,e.created_at,e.updated_at)<=:asOf
        ORDER BY p.sales_date,p.payment_method,p.pos_daily_sales_id
        """,scope,asOf); }
    /** Match the same verified identities that CashBalanceReader includes, including shared/other-provider accounts. */
    private boolean exactCashAccountScope(TwinScope scope,Instant asOf,List<String> declared,JsonNode ledgerAccounts,String version,String hash) {
        var actual=jdbc.sql("""
            SELECT to_jsonb(a)||jsonb_build_object('provider',d.provider,'is_mock',d.is_mock,'seed_version',d.seed_version,
              'source_store_id',d.store_id,'source_business_id',d.business_id,'source_type',d.source_type,
              'document_verified',EXISTS(SELECT 1 FROM financial.baseline_source_document b
                WHERE b.data_source_id=d.data_source_id AND b.business_id=a.business_id AND b.store_id IS NOT DISTINCT FROM a.store_id
                  AND b.dataset_version=d.seed_version AND b.observed_at<=:asOf AND b.manifest_hash=:manifestHash)) value
            FROM financial.financial_account a LEFT JOIN financial.data_source d ON d.data_source_id=a.data_source_id
            WHERE a.business_id=:business AND a.verification_status='VERIFIED'
              AND (CAST(:store AS bigint) IS NULL OR a.store_id=:store OR a.store_id IS NULL)
            """).param("business",scope.businessId()).param("store",scope.storeId()).param("asOf",asOf.atOffset(ZoneOffset.UTC))
            .param("manifestHash",hash).query((rs,n)->parse(rs.getString("value"))).list();
        if(actual.size()!=declared.size())return false;
        var covered=new HashSet<String>();
        for(var account:actual) {
            String ref=text(account,"external_account_id");
            if(!declared.contains(ref) || !covered.add(ref) || !"MOCK".equals(text(account,"provider"))
                    || !account.path("is_mock").asBoolean() || !version.equals(text(account,"seed_version"))
                    || !"BANK_ACCOUNT".equals(text(account,"source_type")) || !account.path("document_verified").asBoolean()
                    || account.path("source_business_id").asLong()!=scope.businessId()
                    || !account.path("store_id").equals(account.path("source_store_id")))return false;
            boolean documented=false;
            for(var expected:ledgerAccounts)if(ref.equals(text(expected,"externalAccountId"))
                    && text(account,"bank_code").equals(text(expected,"bankCode")) && "KRW".equals(text(expected,"currency")))documented=true;
            if(!documented)return false;
        }
        return true;
    }
    private List<JsonNode> bank(TwinScope scope,Instant asOf) { return rows("""
        SELECT to_jsonb(e)||jsonb_build_object('external_record_id',s.external_record_id,'external_account_id',a.external_account_id,
          'bank_code',a.bank_code,'date',(e.occurred_at AT TIME ZONE 'Asia/Seoul')::date,
          'known_at',greatest(e.created_at,e.updated_at,s.received_at,s.updated_at)) value
        FROM financial.cash_flow_event e JOIN financial.source_record s ON s.source_record_id=e.source_record_id AND s.business_id=e.business_id AND s.store_id=e.store_id
        JOIN financial.financial_account a ON a.financial_account_id=s.financial_account_id AND a.business_id=s.business_id AND a.store_id=s.store_id AND a.data_source_id=s.data_source_id
        JOIN financial.data_source d ON d.data_source_id=s.data_source_id AND d.business_id=s.business_id AND d.store_id=s.store_id
        WHERE e.business_id=:business AND e.store_id IS NOT DISTINCT FROM CAST(:store AS bigint) AND e.event_type='BANK_TRANSACTION'
          AND e.flow_status='OBSERVED' AND e.occurred_at<=:asOf AND d.provider='MOCK' AND d.is_mock
          AND (d.connection_status='CONNECTED' OR (d.connection_status='PARTIAL' AND a.verification_status='VERIFIED' AND EXISTS (
            SELECT 1 FROM financial.baseline_source_document b WHERE b.data_source_id=d.data_source_id
              AND b.business_id=d.business_id AND b.store_id=d.store_id AND b.dataset_version=d.seed_version AND b.observed_at<=:asOf)))
          AND greatest(e.created_at,e.updated_at,s.received_at,s.updated_at)<=:asOf
        ORDER BY e.occurred_at,e.cash_flow_event_id
        """,scope,asOf); }
    private List<JsonNode> cards(TwinScope scope,Instant asOf,LocalDate from,LocalDate through,String version,String hash) {
        var eligiblePartial=new HashSet<Long>();
        for(var source:rows("""
            SELECT to_jsonb(j)||jsonb_build_object('dataset_version',l.dataset_version,'manifest_hash',l.manifest_hash,
              'range_from',(j.range_start_at AT TIME ZONE 'Asia/Seoul')::date,
              'range_through',((j.range_end_at-interval '1 microsecond') AT TIME ZONE 'Asia/Seoul')::date) value
            FROM financial.data_source d JOIN financial.held_card_link l USING(data_source_id)
            JOIN LATERAL (SELECT x.* FROM financial.sync_job x WHERE x.data_source_id=d.data_source_id
              AND x.requested_at<=:asOf ORDER BY x.requested_at DESC,x.sync_job_id DESC LIMIT 1) j ON true
            WHERE d.business_id=:business AND d.store_id IS NOT DISTINCT FROM CAST(:store AS bigint)
              AND j.business_id=d.business_id AND j.store_id IS NOT DISTINCT FROM d.store_id
              AND l.business_id=d.business_id AND l.provider=d.provider AND d.source_type='HELD_CARD'
              AND d.provider='MOCK' AND d.is_mock AND d.seed_version=l.dataset_version AND l.provenance='TEST_FIXTURE'
              AND d.connection_status='PARTIAL' AND d.credential_ref IS NULL
              AND l.binding_public_id IS NULL AND l.binding_created_at IS NULL
              AND j.status='SUCCEEDED' AND j.attempt_no>0 AND j.worker_id IS NOT NULL
              AND j.started_at>=d.connected_at AND j.completed_at<=:asOf AND j.updated_at<=:asOf
              AND d.last_success_at=j.completed_at
            """,scope,asOf)) {
            if(version.equals(text(source,"dataset_version")) && hash.equals(text(source,"manifest_hash"))
                    && completeDeclaredCardSlices(source,from,through))eligiblePartial.add(source.path("data_source_id").asLong());
        }
        return rows("""
        SELECT to_jsonb(r)||jsonb_build_object('external_record_id',s.external_record_id,'card_token',l.card_token,
          'dataset_version',l.dataset_version,'manifest_hash',l.manifest_hash,'connection_status',d.connection_status) value
        FROM financial.source_record s JOIN financial.data_source d ON d.data_source_id=s.data_source_id AND d.business_id=s.business_id AND d.store_id=s.store_id
        JOIN financial.held_card_link l ON l.data_source_id=d.data_source_id AND l.business_id=d.business_id
        JOIN LATERAL (SELECT h.* FROM financial.held_card_evidence_revision h WHERE h.source_record_id=s.source_record_id
          AND h.data_source_id=d.data_source_id AND h.observed_at<=:asOf ORDER BY h.observed_at DESC,h.revision_id DESC LIMIT 1) r ON true
        WHERE s.business_id=:business AND s.store_id IS NOT DISTINCT FROM CAST(:store AS bigint)
          AND d.provider='MOCK' AND d.is_mock AND d.seed_version=l.dataset_version AND l.provider=d.provider
          AND d.source_type='HELD_CARD' AND l.provenance='TEST_FIXTURE' AND d.connection_status IN ('CONNECTED','PARTIAL')
        ORDER BY r.evidence_public_id
        """,scope,asOf).stream().filter(r->"CONNECTED".equals(text(r,"connection_status"))
            || eligiblePartial.contains(r.path("data_source_id").asLong())).filter(r->{
                // Future bills remain source schedules, not observed-purchase coverage.
                var p=r.path("projection");var date=optionalDate(p,p.has("providerTransactionId")?"date":"billingDate");
                return date==null || (!date.isBefore(from) && !date.isAfter(through) && !date.isAfter(asOf.atZone(SEOUL).toLocalDate()));
            }).toList();
    }
    /** A successful request is not full history: only documented boundary gaps may be ignored here. */
    private static boolean completeDeclaredCardSlices(JsonNode job,LocalDate from,LocalDate through) {
        try {
            LocalDate requestedFrom=date(job,"range_from"),requestedThrough=date(job,"range_through");
            if(requestedFrom.isAfter(from) || requestedThrough.isBefore(through)
                    || (requestedFrom.equals(from) && requestedThrough.equals(through)))return false;
            var progress=job.path("stage_progress");
            if(!"HELD_CARD_FETCH".equals(text(progress,"stage")) || !progress.path("slices").isArray())return false;
            var transactions=new TreeMap<LocalDate,LocalDate>();var bills=new TreeMap<LocalDate,LocalDate>();
            long failures=0,received=0;
            for(var slice:progress.path("slices")) {
                LocalDate start=date(slice,"requestedFrom"),end=date(slice,"requestedTo");
                if(start.isAfter(end))return false;
                if(slice.hasNonNull("failure")) {
                    failures++;
                    if(!"held-card:seed-coverage".equals(text(slice,"externalAccountId"))
                            || !"SEED_RANGE_UNAVAILABLE".equals(text(slice.path("failure"),"errorCode"))
                            || slice.path("failure").path("retryable").asBoolean() || slice.path("complete").asBoolean()
                            || slice.path("receivedCount").asLong()!=0 || slice.path("declaredCount").asLong()!=0
                            || start.isBefore(requestedFrom) || end.isAfter(requestedThrough)
                            || !(end.isBefore(from) || start.isAfter(through)))return false;
                    continue;
                }
                if(!slice.path("complete").asBoolean() || slice.path("declaredCount").asLong(-1)!=slice.path("receivedCount").asLong(-2))return false;
                received=Math.addExact(received,slice.path("receivedCount").asLong());
                var ranges=switch(text(slice,"externalAccountId")) {
                    case "held-card:transactions" -> transactions;
                    case "held-card:bills" -> bills;
                    default -> null;
                };
                if(ranges==null || ranges.put(start,end)!=null)return false;
            }
            return failures>0 && failures==job.path("failed_count").asLong() && received==job.path("processed_count").asLong()
                && coversExactly(transactions,from,through)
                && coversExactly(bills,from.withDayOfMonth(1),YearMonth.from(through).atEndOfMonth());
        } catch(RuntimeException invalid) {return false;}
    }
    private static boolean coversExactly(SortedMap<LocalDate,LocalDate> ranges,LocalDate from,LocalDate through) {
        LocalDate next=from;
        for(var range:ranges.entrySet()) {
            if(!range.getKey().equals(next) || range.getValue().isAfter(through))return false;
            next=range.getValue().plusDays(1);
        }
        return next.equals(through.plusDays(1));
    }
    private List<JsonNode> settlements(TwinScope scope,Instant asOf) { return rows("""
        SELECT to_jsonb(x)||jsonb_build_object('external_record_id',s.external_record_id,'is_excluded',e.is_excluded,'cash_flow_public_id',e.public_id,
          'due_date',(x.expected_settlement_at AT TIME ZONE 'Asia/Seoul')::date,'bank_payment_key',b.public_id,'match_status',m.match_status,
          'known_at',greatest(x.created_at,x.updated_at,s.received_at,s.updated_at,e.updated_at,m.updated_at)) value
        FROM financial.settlement_expectation x JOIN financial.source_record s ON s.source_record_id=x.source_record_id AND s.business_id=x.business_id AND s.store_id=x.store_id
        JOIN financial.cash_flow_event e ON e.cash_flow_event_id=x.cash_flow_event_id AND e.business_id=x.business_id AND e.store_id=x.store_id
        LEFT JOIN financial.settlement_match m ON m.settlement_expectation_id=x.settlement_expectation_id AND m.business_id=x.business_id
        LEFT JOIN financial.cash_flow_event b ON b.cash_flow_event_id=m.actual_cash_flow_event_id AND b.business_id=x.business_id AND b.store_id=x.store_id
        WHERE x.business_id=:business AND x.store_id IS NOT DISTINCT FROM CAST(:store AS bigint)
          AND greatest(x.created_at,x.updated_at,s.received_at,s.updated_at,e.updated_at,m.updated_at)<=:asOf
        ORDER BY x.settlement_expectation_id
        """,scope,asOf); }
    private List<JsonNode> rows(String sql,TwinScope scope,Instant asOf) {
        return jdbc.sql(sql).param("business",scope.businessId()).param("store",scope.storeId()).param("asOf",asOf.atOffset(ZoneOffset.UTC))
            .query((rs,n)->parse(rs.getString("value"))).list();
    }
    private static JsonNode parse(String value) { try{return JSON.readTree(value);}catch(java.io.IOException e){throw new IllegalStateException("Invalid stored evidence",e);} }
    private static String text(JsonNode n,String k) { return n.path(k).asText(""); }
    private static String nullable(JsonNode n,String k) {return n.hasNonNull(k)?text(n,k):null;}
    private static LocalDate date(JsonNode n,String k) {return LocalDate.parse(text(n,k));}
    private static LocalDate optionalDate(JsonNode n,String k) {return n.hasNonNull(k)?date(n,k):null;}
    private static Instant instant(JsonNode n,String k) {return OffsetDateTime.parse(text(n,k)).toInstant();}
    private static List<String> strings(JsonNode n) {var out=new ArrayList<String>();n.forEach(v->out.add(v.asText()));return out.stream().sorted().toList();}
    private static boolean same(JsonNode a,JsonNode b,String... fields) {
        for(String field:fields) {
            if(!a.hasNonNull(field) && !b.hasNonNull(field))continue;
            if(!Objects.equals(a.path(field),b.path(field)))return false;
        }
        return true;
    }
    private static String accountForCard(JsonNode doc,String card) {for(var r:doc.path("cardBillingRules"))if(card.equals(text(r,"cardRef")))return text(r,"withdrawalAccountRef");return "";}
}
