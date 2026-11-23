package com.ssafy.apseogage.auth.business.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.business.domain.*;
import com.ssafy.apseogage.auth.business.infrastructure.*;
import com.ssafy.apseogage.auth.common.api.PublicId;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

class PermissionMappingTest {
    @Test void onlyActiveOwnedEntitiesSupplyNumericMappings() {
        AppUser user = mock(AppUser.class);
        when(user.internalId()).thenReturn(7L);
        Business business = mock(Business.class);
        when(business.publicId()).thenReturn(PublicId.generate(PublicId.Prefix.BUSINESS));
        when(business.status()).thenReturn(BusinessStatus.ACTIVE);
        // Use real numeric fields, not a public ID conversion.
        Business actual = org.springframework.beans.BeanUtils.instantiateClass(Business.class);
        ReflectionTestUtils.setField(actual,"businessId",31L);
        ReflectionTestUtils.setField(actual,"publicId",business.publicId().value());
        ReflectionTestUtils.setField(actual,"status",BusinessStatus.ACTIVE);
        BusinessMember membership=mock(BusinessMember.class);
        when(membership.business()).thenReturn(actual);
        when(membership.role()).thenReturn(MemberRole.OWNER);
        Store active=store(actual,41L,"ACTIVE"), inactive=store(actual,42L,"INACTIVE");
        AppUserRepository users=mock(AppUserRepository.class);
        BusinessMemberRepository members=mock(BusinessMemberRepository.class);
        StoreRepository stores=mock(StoreRepository.class);
        when(users.findByPublicId("usr_test")).thenReturn(Optional.of(user));
        when(members.findByUserAndStatus(user,MemberStatus.ACTIVE)).thenReturn(List.of(membership));
        when(stores.findByBusinessIn(List.of(actual))).thenReturn(List.of(active,inactive));
        PermissionService service=new PermissionService(users,members,stores,mock(PermissionCacheWriter.class));
        var access=JsonMapper.builder().build().valueToTree(service.permissionsOf("usr_test").businesses().getFirst());
        assertThat(access.path("internalBusinessId").asLong()).isEqualTo(31L);
        assertThat(access.path("internalStoreIds").path(active.publicId().value()).asLong()).isEqualTo(41L);
        assertThat(access.path("storeIds").size()).isEqualTo(1);
        ReflectionTestUtils.setField(actual,"status",BusinessStatus.ARCHIVED);
        assertThat(service.permissionsOf("usr_test").businesses()).isEmpty();
    }
    private Store store(Business business,long id,String status) {
        Store store=org.springframework.beans.BeanUtils.instantiateClass(Store.class);
        ReflectionTestUtils.setField(store,"business",business);
        ReflectionTestUtils.setField(store,"storeId",id);
        ReflectionTestUtils.setField(store,"status",status);
        ReflectionTestUtils.setField(store,"publicId",PublicId.generate(PublicId.Prefix.STORE).value());
        return store;
    }
}
