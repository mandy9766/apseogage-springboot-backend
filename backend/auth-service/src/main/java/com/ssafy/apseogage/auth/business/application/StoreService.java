package com.ssafy.apseogage.auth.business.application;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.UserStatus;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.business.domain.Business;
import com.ssafy.apseogage.auth.business.domain.BusinessStatus;
import com.ssafy.apseogage.auth.business.domain.Industry;
import com.ssafy.apseogage.auth.business.domain.MemberStatus;
import com.ssafy.apseogage.auth.business.domain.Store;
import com.ssafy.apseogage.auth.business.domain.StoreIdempotency;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessMemberRepository;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessRepository;
import com.ssafy.apseogage.auth.business.infrastructure.StoreIdempotencyRepository;
import com.ssafy.apseogage.auth.business.infrastructure.StoreRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class StoreService {
    private final AppUserRepository users;
    private final BusinessRepository businesses;
    private final BusinessMemberRepository members;
    private final StoreRepository stores;
    private final StoreIdempotencyRepository idempotency;
    private final PermissionCacheWriter cache;
    private final Clock clock;

    public StoreService(AppUserRepository users, BusinessRepository businesses, BusinessMemberRepository members,
            StoreRepository stores, StoreIdempotencyRepository idempotency, PermissionCacheWriter cache, Clock clock) {
        this.users = users; this.businesses = businesses; this.members = members;
        this.stores = stores; this.idempotency = idempotency; this.cache = cache; this.clock = clock;
    }

    @Transactional
    public StoreCreation create(long userId, String businessId, UUID key, String name, String address,
            LocalDate openedAt, String industry, Long minimumReserveAmount) {
        // Lock before reading membership's Business entity: no stale inherited values in the persistence context.
        Business business = businesses.findByPublicIdForUpdate(businessId).orElseThrow(BusinessException::notFound);
        AppUser user = requireAccess(userId, business);
        String normalizedName = name == null ? "" : name.trim();
        if (normalizedName.isEmpty() || normalizedName.length() > Store.NAME_MAX)
            throw invalid("name", "매장명은 1~50자로 입력해 주세요.");
        if (address != null && address.length() > 255) throw invalid("address", "주소는 255자 이내로 입력해 주세요.");
        Industry parsedIndustry = industry == null ? null : industry(industry);
        if (minimumReserveAmount != null && minimumReserveAmount < 0)
            throw invalid("minimumReserveAmount", "최소 유지 잔액은 0원 이상이어야 합니다.");
        String hash = hash(normalizedName, address, openedAt, parsedIndustry, minimumReserveAmount);
        var replay = idempotency.findByUserAndBusinessAndIdempotencyKey(user, business, key);
        if (replay.isPresent()) {
            StoreIdempotency previous = replay.orElseThrow();
            if (!previous.hasRequestHash(hash)) throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            return new StoreCreation(StoreView.of(previous.store()), false);
        }
        if (openedAt != null && business.openedOn() != null && openedAt.isBefore(business.openedOn())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, HttpStatus.UNPROCESSABLE_ENTITY,
                    List.of(ErrorResponse.FieldError.of("openedAt", "영업 시작일은 사업장 개업일보다 빠를 수 없습니다.")));
        }
        if (stores.existsByBusiness(business)) throw new BusinessException(ErrorCode.STORE_LIMIT_EXCEEDED);
        Store store = stores.save(Store.open(business, normalizedName, address, openedAt, parsedIndustry, minimumReserveAmount, clock.instant()));
        idempotency.saveAndFlush(StoreIdempotency.record(user, business, key, hash, store, clock.instant()));
        List<String> affected = members.findByBusinessAndStatus(business, MemberStatus.ACTIVE).stream()
                .map(member -> member.user().publicId().value()).toList();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { affected.forEach(cache::evict); }
        });
        return new StoreCreation(StoreView.of(store), true);
    }

    @Transactional(readOnly = true)
    public StoreList list(long userId, String businessId, String status) {
        Business business = businesses.findByPublicId(businessId).orElseThrow(BusinessException::notFound);
        requireAccess(userId, business);
        Set<String> selected = status == null ? Set.of("ACTIVE", "PREPARING")
                : Arrays.stream(status.split(",", -1)).map(String::trim).collect(Collectors.toSet());
        if (selected.isEmpty() || !Set.of("ACTIVE", "PREPARING", "CLOSED").containsAll(selected))
            throw invalid("status", "지원하지 않는 매장 상태입니다.");
        List<StoreView> result = stores.findByBusinessOrderByPrimaryDescStoreIdAsc(business).stream()
                .filter(store -> selected.contains(store.status())).map(StoreView::of).toList();
        String primary = result.stream().filter(StoreView::isPrimary).map(StoreView::storeId).findFirst().orElse(null);
        return new StoreList(business.internalId(), result, primary, 1);
    }

    private AppUser requireAccess(long userId, Business business) {
        AppUser user = users.findById(userId).filter(value -> value.status() == UserStatus.ACTIVE)
                .orElseThrow(BusinessException::notFound);
        if (business.status() != BusinessStatus.ACTIVE) throw BusinessException.notFound();
        members.findByUserAndBusinessPublicIdAndStatus(user, business.publicId().value(), MemberStatus.ACTIVE)
                .orElseThrow(BusinessException::notFound);
        return user;
    }
    private static Industry industry(String value) {
        try { return Industry.valueOf(value); }
        catch (IllegalArgumentException error) { throw invalid("industry", "지원하지 않는 업종입니다."); }
    }
    private static String hash(Object... values) {
        // Length prefixes prevent user-controlled separators from colliding; null retains inheritance intent.
        StringBuilder material = new StringBuilder();
        for (Object value : values) {
            String text = value == null ? null : value.toString();
            material.append(text == null ? "-1:" : text.length() + ":" + text);
        }
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(material.toString().getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static BusinessException invalid(String field, String reason) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, List.of(ErrorResponse.FieldError.of(field, reason)));
    }
}
