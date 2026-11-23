package com.ssafy.apseogage.financial.heldcard.infrastructure;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.heldcard.domain.HeldCardHash;
import com.ssafy.apseogage.financial.heldcard.domain.HeldCardSourceIdentity;
import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import org.springframework.beans.factory.annotation.Autowired;
import com.ssafy.apseogage.financial.heldcard.presentation.HeldCardResponses.*;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class HeldCardConnectionRepository {
    private final JdbcTemplate jdbc;
    private final ProviderBusinessBinding bindings;
    private final HeldCardQueryService query;
    public HeldCardConnectionRepository(JdbcTemplate jdbc,ProviderBusinessBinding bindings) { this(jdbc,bindings,null); }
    @Autowired public HeldCardConnectionRepository(JdbcTemplate jdbc,ProviderBusinessBinding bindings,HeldCardQueryService query) {
        this.jdbc=jdbc; this.bindings=bindings; this.query=query;
    }
    public static void requireStore(InternalContext c) {
        if(c.storeId()==null || c.storeId()<=0) throw new BusinessException(ErrorCode.VALIDATION_ERROR,"매장을 선택해 주세요.");
    }
    public HeldCardSourceIdentity identity(long business) {
        var seed=query==null?null:query.seedFixture(business);
        if(seed!=null) return new HeldCardSourceIdentity("MOCK",true,seed.seedVersion(),seed.manifestHash(),null,null);
        var binding=bindings.require(business);
        return new HeldCardSourceIdentity("SSAFY_FINANCE",false,null,null,binding.publicId(),binding.createdAt());
    }
    private static Timestamp timestamp(Instant value) { return value==null?null:Timestamp.from(value); }
    public void lock(long business) {
        jdbc.query("select pg_advisory_xact_lock(?,?)",rs -> {}, 28401,Long.hashCode(business));
        // Serialize binding generation changes through the same persisted row.
        jdbc.query("select business_id from financial.provider_business_identity where business_id=? for share",rs -> {},business);
    }
    public Candidate issue(InternalContext c,HeldCardPort.Card card,String token,Instant now,HeldCardSourceIdentity identity) {
        requireStore(c);
        if(!identity.equals(identity(c.businessId()))) throw new BusinessException(ErrorCode.EXTERNAL_AUTH_FAILED);
        Instant expiry=now.plusSeconds(600);
        jdbc.update("insert into financial.held_card_selection(token_hash,user_id,business_id,store_id,binding_public_id,binding_created_at,card_token,expires_at,created_at,provider,seed_version,manifest_hash) values(?,?,?,?,?,?,?,?,?,?,?,?)",
            HeldCardHash.sha256(token),c.userId(),c.businessId(),c.storeId(),identity.publicId(),timestamp(identity.createdAt()),card.cardId(),Timestamp.from(expiry),Timestamp.from(now),identity.provider(),identity.seedVersion(),identity.manifestHash());
        var existing=jdbc.query("select d.public_id,d.connection_status,d.store_id from financial.held_card_link l join financial.data_source d using(data_source_id) where l.business_id=? and l.provider=? and l.card_token=?",
            (rs,n)->new Existing(rs.getString(1),rs.getString(2),rs.getLong(3)),c.businessId(),identity.provider(),card.cardId());
        var e=existing.isEmpty() || existing.getFirst().store()!=c.storeId()?null:existing.getFirst();
        return new Candidate(token,expiry,card.issuerName(),card.name(),card.numberMasked(),card.withdrawalWeekday(),e==null?null:e.id(),e==null?null:e.status());
    }
    public String requestHash(InternalContext c,String token,String source) {
        return HeldCardHash.sha256(c.storeId()+"|"+Objects.toString(source,"")+"|"+HeldCardHash.sha256(token));
    }
    public Connection receipt(InternalContext c,String key,String source,String hash) {
        var rows=jdbc.query("select r.request_hash,d.public_id from financial.held_card_request_receipt r join financial.data_source d using(data_source_id) where r.user_id=? and r.business_id=? and r.operation=? and r.idempotency_key=?",
            (rs,n)->new String[]{rs.getString(1),rs.getString(2)},c.userId(),c.businessId(),source==null?"CONNECT":"RECONNECT",key);
        if(rows.isEmpty()) return null;
        if(!hash.equals(rows.getFirst()[0])) throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        return new Connection(rows.getFirst()[1]);
    }
    public Selection selection(InternalContext c,String token,Instant now) {
        var rows=jdbc.query("select card_token,binding_public_id,binding_created_at,expires_at,consumed_at,provider,seed_version,manifest_hash from financial.held_card_selection where token_hash=? and user_id=? and business_id=? and store_id=?",
            (rs,n)->new Selection(rs.getString(1),new HeldCardSourceIdentity(rs.getString(6),"MOCK".equals(rs.getString(6)),rs.getString(7),rs.getString(8),rs.getString(2),rs.getTimestamp(3)==null?null:rs.getTimestamp(3).toInstant()),rs.getTimestamp(4).toInstant(),rs.getTimestamp(5)!=null),HeldCardHash.sha256(token),c.userId(),c.businessId(),c.storeId());
        if(rows.isEmpty()) throw new BusinessException(ErrorCode.DATA_SOURCE_NOT_FOUND);
        var s=rows.getFirst();
        if(!now.isBefore(s.expires())) throw new BusinessException(ErrorCode.HELD_CARD_SELECTION_EXPIRED);
        if(s.consumed()) throw new BusinessException(ErrorCode.HELD_CARD_SELECTION_USED);
        if(!s.identity().equals(identity(c.businessId()))) throw new BusinessException(ErrorCode.EXTERNAL_AUTH_FAILED);
        return s;
    }
    /** Caller owns a short transaction; provider calls must finish before entering. */
    public Connection consumeAndConnect(InternalContext c,String token,String key,String source,String hash,List<HeldCardPort.Card> cards,HeldCardSourceIdentity queriedIdentity,Instant now) {
        lock(c.businessId());
        Connection replay=receipt(c,key,source,hash);
        if(replay!=null) return replay;
        var selection=selection(c,token,now);
        if(!queriedIdentity.equals(selection.identity())) throw new BusinessException(ErrorCode.EXTERNAL_AUTH_FAILED);
        var card=cards.stream().filter(v->v.cardId().equals(selection.cardToken())).findFirst().orElseThrow(()->new BusinessException(ErrorCode.DATA_SOURCE_NOT_FOUND));
        var existing=jdbc.query("select d.public_id,d.connection_status,d.store_id from financial.held_card_link l join financial.data_source d using(data_source_id) where l.business_id=? and l.provider=? and l.card_token=? for update of d",
            (rs,n)->new Existing(rs.getString(1),rs.getString(2),rs.getLong(3)),c.businessId(),queriedIdentity.provider(),card.cardId());
        String id;
        if(!existing.isEmpty()) {
            var e=existing.getFirst(); id=e.id();
            if(e.store()!=c.storeId() || (source!=null && !id.equals(source))) throw new BusinessException(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE);
            if(source==null && "DISCONNECTED".equals(e.status())) throw new BusinessException(ErrorCode.DATA_SOURCE_ALREADY_CONNECTED);
            if(jdbc.queryForObject("select count(*) from financial.held_card_link l join financial.data_source d using(data_source_id) where d.public_id=? and d.is_mock=? and d.seed_version is not distinct from ? and l.dataset_version is not distinct from ? and l.manifest_hash is not distinct from ?",Long.class,id,queriedIdentity.mock(),queriedIdentity.seedVersion(),queriedIdentity.seedVersion(),queriedIdentity.manifestHash())==0)
                throw new BusinessException(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE);
            if(source==null && jdbc.queryForObject("select count(*) from financial.held_card_link l join financial.data_source d using(data_source_id) where d.public_id=? and l.binding_public_id is not distinct from ? and l.binding_created_at is not distinct from cast(? as timestamptz)",Long.class,id,selection.identity().publicId(),timestamp(selection.identity().createdAt()))==0)
                throw new BusinessException(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE);
            if(source!=null) jdbc.update("update financial.data_source set connection_status='CONNECTED',connected_at=?,disconnected_at=null,last_error_code=null,last_error_message=null,credential_ref=?,updated_at=? where public_id=?",
                Timestamp.from(now),selection.identity().credentialRef(),Timestamp.from(now),id);
        } else {
            if(source!=null) throw new BusinessException(ErrorCode.DATA_SOURCE_NOT_FOUND);
            id=PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
            jdbc.update("insert into financial.data_source(business_id,store_id,public_id,source_type,provider,is_mock,seed_version,connection_status,created_at,updated_at,connected_at,credential_ref,provides_item_level_sales,external_merchant_name) values(?,?,?,'HELD_CARD',?,?,?,'CONNECTED',?,?,?,?,false,?)",
                c.businessId(),c.storeId(),id,queriedIdentity.provider(),queriedIdentity.mock(),queriedIdentity.seedVersion(),Timestamp.from(now),Timestamp.from(now),Timestamp.from(now),selection.identity().credentialRef(),card.name());
            jdbc.update("insert into financial.held_card_link(data_source_id,business_id,provider,card_token,binding_public_id,binding_created_at,issuer_name,card_name,number_masked,withdrawal_account_token,withdrawal_weekday,provenance,dataset_version,manifest_hash) select data_source_id,?,?,?,?,?,?,?,?,?,?,?,?,? from financial.data_source where public_id=?",
                c.businessId(),queriedIdentity.provider(),card.cardId(),selection.identity().publicId(),timestamp(selection.identity().createdAt()),card.issuerName(),card.name(),card.numberMasked(),card.withdrawalAccountToken(),card.withdrawalWeekday(),queriedIdentity.provenance(),queriedIdentity.seedVersion(),queriedIdentity.manifestHash(),id);
        }
        jdbc.update("update financial.held_card_link set binding_public_id=?,binding_created_at=? where data_source_id=(select data_source_id from financial.data_source where public_id=?)",selection.identity().publicId(),timestamp(selection.identity().createdAt()),id);
        jdbc.update("update financial.held_card_selection set consumed_at=? where token_hash=?",Timestamp.from(now),HeldCardHash.sha256(token));
        jdbc.update("insert into financial.held_card_request_receipt(user_id,business_id,operation,idempotency_key,request_hash,data_source_id,created_at) select ?,?,?,?,?,data_source_id,? from financial.data_source where public_id=?",
            c.userId(),c.businessId(),source==null?"CONNECT":"RECONNECT",key,hash,Timestamp.from(now),id);
        return new Connection(id);
    }
    private record Existing(String id,String status,long store) {}
    public record Selection(String cardToken,HeldCardSourceIdentity identity,Instant expires,boolean consumed) {}
}
