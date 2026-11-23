package com.ssafy.apseogage.simulation.card.application;

import java.time.*;
import java.util.*;
import java.util.function.UnaryOperator;
import com.ssafy.apseogage.simulation.card.domain.*;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardIdempotencyRepository;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** BE-029 internal use cases. Caller must already possess verified Auth/Gateway scope; no public route is registered. */
@Service
public class CardStorageService {
    public record Scope(long userId, long businessId, long storeId) {
        public Scope {
            if (userId<=0 || businessId<=0 || storeId<=0) throw new IllegalArgumentException("Positive verified scope required");
        }
    }
    public record Snapshot(long scenarioVersion, List<CardSnapshot> cards, Map<String,List<String>> missingFields) {
        public Snapshot { cards=List.copyOf(cards); missingFields=Map.copyOf(missingFields); }
    }
    private static final Set<String> SCHEDULE_MODES = Set.of("USER_SELECTED", "AUTO_PLACED");

    /**
     * CARD-07 승인 요청의 카드 1개분 (BE-032). {@code executionMonths}/{@code allowedMonths}는
     * 요청 그대로의 시작 월 raw 목록이다 — 저장 시 정렬하고(시작 월 2개 이상은 거부, BR-047)
     * {@code selectionSource}(이 move의 {@code scheduleMode})·{@code confirmed=true}·
     * {@code displayOrder}를 이 서비스가 채운다 (Spec §구현 범위 1-1).
     * {@code placementReason}은 CARD-06 연동 전까지 항상 {@code null}이다.
     *
     * <p>{@code scheduleMode}는 {@code card.md} CARD-07 계약의 두 값만 허용하고(REVIEW MEDIUM-2),
     * {@code runDurationMonths}는 계약상 필수(O)라 {@code null}이면 거부한다(REVIEW HIGH-5) —
     * 생략을 "기존 값 유지"로 해석하지 않는다. 값을 지우고 싶다면 CARD-03({@link #update})의
     * {@code CardPatch.Change.of(null)}을 쓴다.
     */
    public record TimelineMove(String cardId, String scheduleMode, List<YearMonth> executionMonths,
            List<YearMonth> allowedMonths, Integer runDurationMonths) {
        public TimelineMove {
            executionMonths = executionMonths == null ? List.of() : List.copyOf(executionMonths);
            allowedMonths = allowedMonths == null ? List.of() : List.copyOf(allowedMonths);
            if (!SCHEDULE_MODES.contains(scheduleMode)) invalid();
            if (runDurationMonths == null) invalid();
        }
    }
    private final JdbcCardSnapshotRepository cards;
    private final JdbcScenarioVersionRepository versions;
    private final JdbcCardIdempotencyRepository idempotency;
    private final Clock clock;
    public CardStorageService(JdbcCardSnapshotRepository cards, JdbcScenarioVersionRepository versions,
            JdbcCardIdempotencyRepository idempotency, Clock clock) {
        this.cards=cards; this.versions=versions; this.idempotency=idempotency; this.clock=clock;
    }
    @Transactional(readOnly=true)
    public Snapshot read(Scope scope, String scenarioId) {
        versions.requireDraftOwner(scope.userId(),scope.businessId(),scope.storeId(),scenarioId);
        var version=versions.current(scope.businessId(),scope.storeId(),scenarioId,false);
        return snapshot(version.versionNo(),cards.findAll(version.versionId()));
    }
    @Transactional(readOnly=true)
    public Snapshot readVersion(Scope scope, String scenarioId, long version) {
        versions.requireDraftOwner(scope.userId(),scope.businessId(),scope.storeId(),scenarioId);
        var found=versions.historical(scope.businessId(),scope.storeId(),scenarioId,version);
        return snapshot(found.versionNo(),cards.findAll(found.versionId()));
    }
    /**
     * CARD-02 카드 추가 결과.
     *
     * <p>{@code cardId} 를 함께 돌려주는 이유: 재사용이면 이번에 만든 카드가 없으므로 호출자가
     * "이전에 없던 cardId" 로 찾을 수 없다. 호출자가 목록을 앞뒤로 비교하게 두면 그 조회가
     * 이 트랜잭션 밖이라 잠금 밖에서 읽히기도 한다.
     */
    public record Creation(Snapshot snapshot, String cardId, boolean reused) {}

    /**
     * CARD-02 카드 추가 (S15P21A308-300, Spec 결정 ⑧).
     *
     * <p><b>판정 순서가 이 메서드의 핵심이다.</b> 시나리오 행을 잠근 뒤 <b>멱등 조회를 가장 먼저</b>
     * 한다 — {@code expectedVersion} 비교보다도 앞이다. 뒤에 두면 "201 을 못 받아 화면을 새로
     * 읽고 재시도" 라는, 멱등성이 가장 필요한 경로가 그 전에 {@code 409 VERSION_CONFLICT} 로
     * 떨어진다. {@code DRAFT} 검사보다도 앞이다 — 이미 일어난 생성의 응답이므로 그 뒤 시나리오가
     * {@code SAVED}/{@code ACTIVE} 로 넘어갔더라도 같은 답을 준다.
     *
     * <p>재사용 응답은 <b>현재 버전</b>의 그 카드다. 생성 당시 스냅샷을 주면 {@code scenarioVersion}·
     * {@code ETag} 가 이미 낡아 클라이언트가 그 값으로 다음 편집을 하면 즉시 409 다.
     * 그 카드가 {@code CARD-04} 로 지워졌으면 {@code 404} 다 — 새로 만들면 사용자가 의도적으로
     * 지운 카드가 되살아난다.
     *
     * @param idempotencyKey {@code Idempotency-Key} 헤더. 필수다
     * @param requestHash    정규화한 요청 본문의 SHA-256. <b>{@code expectedVersion} 을 재료에
     *                       넣지 않는다</b> — 넣으면 ETag 를 다시 읽고 재시도한 요청이 "다른 본문"
     *                       으로 판정돼 409 가 난다
     */
    @Transactional
    public Creation add(Scope scope, String scenarioId, long expectedVersion, CardSnapshot input,
            String idempotencyKey, String requestHash) {
        if (idempotencyKey==null || idempotencyKey.isBlank() || requestHash==null || requestHash.isBlank()) invalid();
        // 잠금을 먼저 잡는다. 멱등 조회가 이 잠금 안에 있어야 경합에서 진 쪽도 같은 답을 본다
        // (BusinessService.create 가 findByIdForUpdate 안에서 조회한 것과 같은 이유).
        versions.requireDraftOwner(scope.userId(),scope.businessId(),scope.storeId(),scenarioId);
        var locked=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        var replayed=idempotency.find(locked.scenarioId(),idempotencyKey);
        if (replayed.isPresent()) {
            var record=replayed.orElseThrow();
            if (!record.requestHash().equals(requestHash)) throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            var current=snapshot(locked.versionNo(),cards.findAll(locked.versionId()));
            boolean alive=current.cards().stream().anyMatch(c -> record.cardPublicId().equals(c.cardId()));
            if (!alive) throw BusinessException.notFound(); // CARD-04 로 지워졌다
            return new Creation(current,record.cardPublicId(),true);
        }

        var created=new String[1];
        Snapshot after=mutate(scope,scenarioId,expectedVersion,list -> {
            if (input.cardId()!=null || input.effects().stream().anyMatch(e->e.effectId()!=null)) invalid();
            var now=OffsetDateTime.now(clock);
            var card=input.toBuilder().cardId(PublicId.generate(PublicId.Prefix.CARD).value())
                    .createdAt(now).updatedAt(now).effects(identifyEffects(input.effects(),List.of(),now))
                    .aiImpactSummary(null).aiSummaryStatus("NONE").build();
            created[0]=card.cardId();
            list.add(CardInputValidator.prepare(card));
            return list;
        });
        idempotency.save(locked.scenarioId(),idempotencyKey,requestHash,created[0],
                after.scenarioVersion(),OffsetDateTime.now(clock));
        return new Creation(after,created[0],false);
    }
    @Transactional
    public Snapshot update(Scope scope, String scenarioId, long expectedVersion, String cardId, CardPatch patch) {
        return mutate(scope,scenarioId,expectedVersion,list -> {
            int index=indexOf(list,cardId);
            CardSnapshot previous=list.get(index);
            CardSnapshot changed=merge(previous,patch);
            var now=OffsetDateTime.now(clock);
            // Summaries from an older scenario version cannot describe the new input — only this card's.
            changed=changed.toBuilder().effects(identifyEffects(changed.effects(),previous.effects(),now))
                    .aiImpactSummary(null).aiSummaryStatus("NONE").updatedAt(now).build();
            list.set(index,CardInputValidator.prepare(changed));
            return list;
        });
    }
    @Transactional
    public Snapshot delete(Scope scope, String scenarioId, long expectedVersion, String cardId) {
        return mutate(scope,scenarioId,expectedVersion,list -> { list.remove(indexOf(list,cardId)); return list; });
    }
    /**
     * CARD-07 타임라인 승인 (BE-032, FR-SCN-017·019·030, BR-047).
     * 여러 카드의 실행 일정을 {@code moves}로 한 번에 바꾸고, {@code operatingPolicy}가 있으면
     * 같은 트랜잭션에서 함께 저장한다 — 새 저장 경로가 아니라 기존 Copy-on-Write {@code mutate}를
     * 재사용한다(Spec §핵심 설계). 잠긴 카드의 일정을 바꾸려 하면 {@link #merge}가 이미
     * {@code CARD_LOCKED}를 던진다(BR-041).
     *
     * <p>{@code moves}가 비어 있고 {@code operatingPolicy}만 있으면 정책만 갱신한다(카드 재삽입은
     * 그대로 일어나되 내용은 바뀌지 않는다 — 기존 {@code mutate} 동작과 동일).
     */
    @Transactional
    public Snapshot applyTimeline(Scope scope, String scenarioId, long expectedVersion,
            List<TimelineMove> moves, OperatingPolicy operatingPolicy) {
        var seenCardIds = new HashSet<String>();
        for (var move : moves) if (!seenCardIds.add(move.cardId())) invalid(); // one move per card, no duplicates
        String policyJson = operatingPolicy == null ? null : operatingPolicy.toJson();
        return mutate(scope,scenarioId,expectedVersion,policyJson,list -> {
            var now=OffsetDateTime.now(clock);
            for (var move : moves) {
                int index=indexOf(list,move.cardId());
                CardSnapshot previous=list.get(index);
                CardSnapshot changed=merge(previous,toPatch(move,now));
                // Summaries from an older scenario version cannot describe the new input — only this card's.
                changed=changed.toBuilder().effects(identifyEffects(changed.effects(),previous.effects(),now))
                        .aiImpactSummary(null).aiSummaryStatus("NONE").updatedAt(now).build();
                list.set(index,CardInputValidator.prepare(changed));
            }
            return list;
        });
    }
    /**
     * Raw 시작 월을 정렬하고 selectionSource=이 move의 scheduleMode, confirmed=true로 채운다.
     * 카드는 한 번 실행하므로 시작 월이 2개 이상이면 거부한다(BR-047, card.md
     * {@code 422 INVALID_EXECUTION_MONTHS}). 여러 달은 {@code AUTO_PLACED}의 {@code allowedMonths}
     * 후보로 온다. 12개월 범위 검사는 기준월이 있어야 해 execution-time({@link CardExecutionValidator})에 남긴다.
     *
     * <p>{@code AUTO_PLACED}의 실행 월이 이 move가 함께 저장하는 {@code allowedMonths} 밖이면
     * 저장 시점에 거부한다(BE-034 Spec §구현범위 4, BR-041·FR-SCN-023). 이 포함 검사는 두 집합의
     * 관계만 보므로 12개월 범위 검사와 달리 기준월이 필요 없다. {@code allowedMonths}가 비어
     * 있으면(허용 월을 아직 안 정한 초안) 검사하지 않는다.
     */
    private static CardPatch toPatch(TimelineMove move, OffsetDateTime now) {
        var schedule = schedule(move.scheduleMode(), move.executionMonths(), move.allowedMonths(), move.runDurationMonths(), false, now);
        return CardPatch.builder()
                .scheduleMode(CardPatch.Change.of(move.scheduleMode()))
                .executionMonths(CardPatch.Change.of(schedule.executionMonths()))
                .allowedMonths(CardPatch.Change.of(schedule.allowedMonths()))
                .runDurationMonths(CardPatch.Change.of(move.runDurationMonths()))
                .build();
    }
    /** 정렬·검증이 끝난 실행 일정. {@link #schedule}의 결과다. */
    public record Schedule(List<CardSnapshot.ExecutionMonth> executionMonths, List<CardSnapshot.AllowedMonth> allowedMonths) {
        public Schedule { executionMonths=List.copyOf(executionMonths); allowedMonths=List.copyOf(allowedMonths); }
    }
    /**
     * Raw 시작 월 목록을 저장 형태로 바꾸고 일정 규칙을 검사한다 — 위 {@link #toPatch} 주석의 규칙 그대로다.
     * CARD-07 승인과 CARD-02 카드 추가(공개 API 배선, S15P21A308-300)가 같은 판정을 받도록 한 곳에 둔다.
     * 두 경로가 따로 검사하면 같은 입력이 한쪽에선 {@code 422 INVALID_EXECUTION_MONTHS}, 다른 쪽에선
     * {@code 400}이 된다.
     *
     */
    public static Schedule schedule(String scheduleMode, List<YearMonth> executionMonths, List<YearMonth> allowedMonths,
            Integer runDurationMonths, boolean locked, OffsetDateTime now) {
        var execMonths = executionMonths.stream().sorted().toList();
        if (execMonths.size() > 1) throw new BusinessException(ErrorCode.INVALID_EXECUTION_MONTHS);
        // 잠근 카드는 후보 밖 달에 둘 수 있다 — 후보는 잠금을 풀었을 때 다시 쓰려고 지우지 않는다 (BR-041, 2026-09-25).
        if ("AUTO_PLACED".equals(scheduleMode) && !locked && !allowedMonths.isEmpty()
                && !new HashSet<>(allowedMonths).containsAll(execMonths)) {
            throw new BusinessException(ErrorCode.INVALID_EXECUTION_MONTHS);
        }
        var execs = new ArrayList<CardSnapshot.ExecutionMonth>();
        for (int i=0;i<execMonths.size();i++) {
            execs.add(new CardSnapshot.ExecutionMonth(execMonths.get(i),scheduleMode,true,now,null,i,now));
        }
        var allowed = allowedMonths.stream().sorted()
                .map(m -> new CardSnapshot.AllowedMonth(m,now)).toList();
        return new Schedule(execs, allowed);
    }
    private Snapshot mutate(Scope scope,String scenarioId,long expectedVersion,UnaryOperator<List<CardSnapshot>> edit) {
        return mutate(scope,scenarioId,expectedVersion,null,edit);
    }
    private Snapshot mutate(Scope scope,String scenarioId,long expectedVersion,String operatingPolicyJson,
            UnaryOperator<List<CardSnapshot>> edit) {
        versions.requireDraftOwner(scope.userId(),scope.businessId(),scope.storeId(),scenarioId);
        var old=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        if (old.versionNo()!=expectedVersion) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        if (!"DRAFT".equals(old.status())) invalid(); // Other lifecycle edits await BE-038/043 contract.
        var updated=edit.apply(new ArrayList<>(cards.findAll(old.versionId())));
        var now=OffsetDateTime.now(clock);
        var next=versions.copy(old,scope.userId(),now,operatingPolicyJson);
        // AI 요약 폐기는 각 edit 콜백이 실제로 건드린 카드에서만 한다(REVIEW MEDIUM-1) — 여기서
        // 일괄 초기화하면 이 호출과 무관한 카드의 요약까지 매번 사라진다.
        for (var card : updated) {
            cards.insert(next.versionId(),card,now);
        }
        versions.advance(old,next,now);
        return snapshot(next.versionNo(),cards.findAll(next.versionId()));
    }
    private static Snapshot snapshot(long version,List<CardSnapshot> cards) {
        var missing=new LinkedHashMap<String,List<String>>();
        for (var card:cards) missing.put(card.cardId(),CardInputValidator.missingFields(card));
        return new Snapshot(version,cards,missing);
    }
    private static int indexOf(List<CardSnapshot> cards,String id) {
        for (int i=0;i<cards.size();i++) if (Objects.equals(cards.get(i).cardId(),id)) return i;
        throw BusinessException.notFound();
    }
    private static List<CardEffectSnapshot> identifyEffects(List<CardEffectSnapshot> requested,
            List<CardEffectSnapshot> previous,OffsetDateTime now) {
        var existing=new HashMap<String,CardEffectSnapshot>();
        for (var effect:previous) existing.put(effect.effectId(),effect);
        var seen=new HashSet<String>();
        var result=new ArrayList<CardEffectSnapshot>();
        for (var effect:requested) {
            if (effect.effectId()==null) {
                result.add(effect.toBuilder().effectId(PublicId.generate(PublicId.Prefix.CARD_EFFECT).value()).createdAt(now).build());
            } else {
                var original=existing.get(effect.effectId());
                if (original==null) throw BusinessException.notFound();
                if (!seen.add(effect.effectId())) invalid();
                result.add(effect.toBuilder().createdAt(original.createdAt()).build());
            }
        }
        return List.copyOf(result);
    }
    private static CardSnapshot merge(CardSnapshot original,CardPatch p) {
        Objects.requireNonNull(p,"patch");
        var b=original.toBuilder();
        boolean move=(p.scheduleMode()!=null && !Objects.equals(p.scheduleMode().value(),original.scheduleMode()))
                || (p.executionMonths()!=null && !Objects.equals(p.executionMonths().value(),original.executionMonths()))
                || (p.allowedMonths()!=null && !Objects.equals(p.allowedMonths().value(),original.allowedMonths()))
                || (p.runDurationMonths()!=null && !Objects.equals(p.runDurationMonths().value(),original.runDurationMonths()));
        // 잠금은 "자동 이동 금지"다(card.md CARD-03). 같은 요청에 locked 를 명시한 사용자 편집만 잠긴 카드를
        // 옮길 수 있고, locked 를 싣지 않는 CARD-07 이동은 지금처럼 거부한다 (Spec 2026-09-25-placement-recommendation-flow B-2).
        if (original.locked() && p.locked()==null && move) throw new BusinessException(ErrorCode.CARD_LOCKED);
        if (p.title()!=null) b.title(nonNull(p.title()));
        if (p.locked()!=null) b.locked(nonNull(p.locked()));
        if (p.enabled()!=null) b.enabled(nonNull(p.enabled()));
        if (p.userConfirmed()!=null) b.userConfirmed(nonNull(p.userConfirmed()));
        if (p.runDurationMonths()!=null) b.runDurationMonths(p.runDurationMonths().value());
        if (p.scheduleMode()!=null) {
            String mode=nonNull(p.scheduleMode());
            b.scheduleMode(mode);
            if (!Objects.equals(mode,original.scheduleMode())) {
                if ("USER_SELECTED".equals(mode)) b.allowedMonths(List.of()).allowedMonthStart(null).allowedMonthEnd(null);
                if ("AUTO_PLACED".equals(mode)) b.executionMonths(List.of());
            }
        }
        if (p.effects()!=null) b.effects(nonNull(p.effects()));
        if (p.executionMonths()!=null) b.executionMonths(nonNull(p.executionMonths()));
        if (p.allowedMonths()!=null) b.allowedMonths(nonNull(p.allowedMonths()));
        return b.build();
    }
    private static <T> T nonNull(CardPatch.Change<T> value) { if (value.value()==null) invalid(); return value.value(); }
    private static void invalid() { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
}
