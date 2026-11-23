package com.ssafy.apseogage.notification.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ssafy.apseogage.notification.PostgresTestSupport;
import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import com.ssafy.apseogage.notification.consumer.application.EventProcessor;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class AlertOperationsTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EventProcessor processor;
    @Autowired ObjectMapper mapper;
    @org.springframework.test.context.bean.override.mockito.MockitoBean org.springframework.data.redis.core.StringRedisTemplate redis;
    static final String SCENARIO = "scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    static final String RESULT = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    static final String PREF = "/internal/notification-preferences";
    static final String ALERTS = "/internal/alerts";

    @BeforeEach void reset() {
        // Delete only legacy tables here so the RED run proves absent HTTP behavior.
        jdbc.update("DELETE FROM notification.processed_event");
        jdbc.update("DELETE FROM notification.alert_source_event");
        jdbc.update("DELETE FROM notification.alert_impact");
        jdbc.update("DELETE FROM notification.alert");
        jdbc.update("DELETE FROM notification.notification_preference");
    }
    MockHttpServletRequestBuilder context(MockHttpServletRequestBuilder r, long user, long business) {
        return context(r,Long.toString(user),business);
    }
    MockHttpServletRequestBuilder context(MockHttpServletRequestBuilder r, String user, long business) {
        return r.header("X-User-Id", user).header("X-Business-Id", business)
            .header("X-Internal-Caller", "gateway").header("X-Request-Id", UUID.randomUUID());
    }
    void consent(long user, long business, boolean enabled) throws Exception {
        mvc.perform(context(put(PREF), user, business).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":" + enabled + ",\"inAppAlertEnabled\":" + enabled + "}"))
            .andExpect(status().isOk());
    }
    EventEnvelope risk(long twin) {
        return new EventEnvelope(UUID.randomUUID(), "SCENARIO_RISK_CHANGED", 1, Instant.now(), 31,
            mapper.readValue("""
                {"storeId":1,"scenarioId":"%s","scenarioVersion":1,"twinVersion":%d,
                 "previousResultId":"%s","currentResultId":"%s",
                 "verdict":{"before":"SAFE","after":"CASH_GAP"},
                 "minimumMonthEndBalance":{"before":10000,"after":-2000,"delta":-12000},
                 "cashGap":{"before":null,"after":"2027-01","change":"APPEARED"},
                 "dedupKey":"SCENARIO_RISK:%s:twin%d"}
                """.formatted(SCENARIO,twin,RESULT,RESULT,SCENARIO,twin), Object.class));
    }
    String posted() throws Exception {
        consent(7,31,true);
        processor.process(risk(1));
        var response=mvc.perform(context(get(ALERTS),7,31)).andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(1)).andReturn();
        return mapper.readTree(response.getResponse().getContentAsString()).at("/content/0/alertId").asText();
    }
    @Test void missingPreferencesAreFalseWithoutCreatingConsent() throws Exception {
        mvc.perform(context(get(PREF),7,31)).andExpect(status().isOk())
            .andExpect(jsonPath("$.autoReevaluationEnabled").value(false))
            .andExpect(jsonPath("$.inAppAlertEnabled").value(false))
            .andExpect(jsonPath("$.pushEnabled").value(false))
            .andExpect(jsonPath("$.typeSettings.*",org.hamcrest.Matchers.hasSize(9)))
            .andExpect(jsonPath("$.typeSettings.*",org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("\"updatedAt\":null")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("\"salesDropCritical\":null")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_preference",Long.class)).isZero();
    }
    void types(long user,long business,String settings) throws Exception {
        mvc.perform(context(put(PREF),user,business).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":"+settings+"}"))
            .andExpect(status().isOk());
    }
    @Test void typePatchIsScopedAndOmissionEmptyAndIdenticalPatchesPreserveTimeAndAudit() throws Exception {
        types(7,31,"{\"SCENARIO_RISK_CHANGED\":false}");
        types(7,31,"{\"SALES_DROP\":false}");
        String first=mvc.perform(context(get(PREF),7,31)).andExpect(jsonPath("$.typeSettings.SCENARIO_RISK_CHANGED").value(false))
            .andExpect(jsonPath("$.typeSettings.SALES_DROP").value(false)).andReturn().getResponse().getContentAsString();
        long audits=jdbc.queryForObject("SELECT count(*) FROM notification.notification_history WHERE action='PREFERENCE_CHANGED'",Long.class);
        consent(7,31,true); types(7,31,"{}"); types(7,31,"{\"SCENARIO_RISK_CHANGED\":false}");
        mvc.perform(context(get(PREF),7,31)).andExpect(content().json(first));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_history WHERE action='PREFERENCE_CHANGED'",Long.class)).isEqualTo(audits);
        mvc.perform(context(get(PREF),8,31)).andExpect(jsonPath("$.typeSettings.SCENARIO_RISK_CHANGED").value(true));
        mvc.perform(context(get(PREF),7,32)).andExpect(jsonPath("$.typeSettings.SCENARIO_RISK_CHANGED").value(true));
    }
    @Test void disabledTypeSuppressesOnlyItsRecipientAndReenableNeverBackfills() throws Exception {
        types(7,31,"{\"SCENARIO_RISK_CHANGED\":false}"); consent(8,31,true); consent(7,32,true);
        processor.process(risk(1));
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(0));
        mvc.perform(context(get(ALERTS),8,31)).andExpect(jsonPath("$.unreadCount").value(1));
        mvc.perform(context(get(ALERTS),7,32)).andExpect(jsonPath("$.unreadCount").value(0));
        types(7,31,"{\"SCENARIO_RISK_CHANGED\":true}"); processor.process(risk(1));
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(0));
        processor.process(risk(2));
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(1));
        types(7,31,"{\"SCENARIO_RISK_CHANGED\":false}");
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(1));
    }
    @Test void invalidTypeMapsAreRejectedWithoutWriting() throws Exception {
        for(String settings:new String[]{"null","[]","true","{\"UNKNOWN\":true}","{\"SALES_DROP\":null}","{\"SALES_DROP\":\"false\"}","{\"SALES_DROP\":0}"}) {
            mvc.perform(context(put(PREF),7,31).contentType(MediaType.APPLICATION_JSON)
                .content("{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":"+settings+"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_preference",Long.class)).isZero();
    }
    @Test void enabledTypeCannotOverrideEitherGlobalConsent() throws Exception {
        for(String flags:new String[]{"false,true","true,false"}) {
            String[] values=flags.split(",");
            mvc.perform(context(put(PREF),7,31).contentType(MediaType.APPLICATION_JSON)
                .content("{\"autoReevaluationEnabled\":"+values[0]+",\"inAppAlertEnabled\":"+values[1]+",\"typeSettings\":{\"SCENARIO_RISK_CHANGED\":true}}"))
                .andExpect(status().isOk());
            processor.process(risk(flags.startsWith("false")?1:2));
        }
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(0));
    }
    @Test void preferencesArePerBusinessAndUserAndRepeatedPutDoesNotChangeTime() throws Exception {
        consent(7,31,true);
        String first=mvc.perform(context(get(PREF),7,31)).andReturn().getResponse().getContentAsString();
        consent(7,31,true);
        mvc.perform(context(get(PREF),7,31)).andExpect(content().json(first));
        mvc.perform(context(get(PREF),7,32)).andExpect(jsonPath("$.inAppAlertEnabled").value(false));
        mvc.perform(context(get(PREF),8,31)).andExpect(jsonPath("$.inAppAlertEnabled").value(false));
    }
    @Test void invalidBodiesAreRejected() throws Exception {
        for(String body : new String[]{"{}", "{\"autoReevaluationEnabled\":\"true\",\"inAppAlertEnabled\":true}",
            "{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"extra\":1}",
            "{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"pushEnabled\":true}",
            "{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"thresholds\":{}}"}) {
            mvc.perform(context(put(PREF),7,31).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }
    @Test void invalidContextFailsClosedAndPreservesRequestId() throws Exception {
        String id=UUID.randomUUID().toString();
        mvc.perform(get(ALERTS).header("X-Request-Id",id)).andExpect(status().isUnauthorized())
            .andExpect(header().string("X-Request-Id",id)).andExpect(jsonPath("$.requestId").value(id));
        for(String invalid:new String[]{"0","-1","1x","9223372036854775808"})
            mvc.perform(context(get(ALERTS),invalid,31)).andExpect(status().isUnauthorized());
        mvc.perform(context(get(ALERTS),7,31).header("X-User-Id","8")).andExpect(status().isUnauthorized());
    }
    /** Spec 2026-09-26 C2 — the chatbot reads alerts through NOTI-I01 but can never change them. */
    @Test void simulationCallerMayOnlyReadAlerts() throws Exception {
        String id=posted();
        mvc.perform(context(get(ALERTS).param("size","5").param("sort","createdAt,desc"),7,31).header("X-Internal-Caller","simulation"))
            .andExpect(status().isUnauthorized()); // two caller headers are still rejected
        mvc.perform(simulation(get(ALERTS).param("size","5").param("sort","createdAt,desc"),7,31))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].alertId").value(id));
        mvc.perform(simulation(get(ALERTS+"/"+id),7,31)).andExpect(status().isOk());
        mvc.perform(simulation(get(ALERTS+"/"+id),8,31)).andExpect(status().isNotFound());
        mvc.perform(simulation(patch(ALERTS+"/"+id),7,31).contentType(MediaType.APPLICATION_JSON).content("{\"read\":true}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(simulation(post(ALERTS+"/read-all"),7,31)).andExpect(status().isUnauthorized());
        mvc.perform(simulation(get(PREF),7,31)).andExpect(status().isUnauthorized());
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(1));
        mvc.perform(get(ALERTS).header("X-User-Id",7).header("X-Business-Id",31)
            .header("X-Internal-Caller","financial").header("X-Request-Id",UUID.randomUUID()))
            .andExpect(status().isUnauthorized());
    }
    MockHttpServletRequestBuilder simulation(MockHttpServletRequestBuilder r, long user, long business) {
        return r.header("X-User-Id", user).header("X-Business-Id", business)
            .header("X-Internal-Caller", "simulation").header("X-Request-Id", UUID.randomUUID());
    }
    @Test void eventCreatesOnlyConsentingRecipientAndRetainsSourceDetail() throws Exception {
        processor.process(risk(1));
        mvc.perform(context(get(ALERTS),7,31)).andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(0));
        consent(7,31,true);
        processor.process(risk(1)); // different envelope, same suppressed source cannot backfill
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(0));
        processor.process(risk(2));
        String id=mapper.readTree(mvc.perform(context(get(ALERTS),7,31)).andReturn().getResponse().getContentAsString()).at("/content/0/alertId").asText();
        mvc.perform(context(get(ALERTS+"/"+id),7,31)).andExpect(status().isOk())
            .andExpect(jsonPath("$.severity").value("CRITICAL"))
            .andExpect(jsonPath("$.previousValue.label").value("최저 월말 잔액"))
            .andExpect(jsonPath("$.previousValue.amount").value(10000))
            .andExpect(jsonPath("$.currentValue.amount").value(-2000))
            .andExpect(jsonPath("$.relatedRef.id").value(RESULT))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("\"available\":null")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("\"detector\":null")))
            .andExpect(jsonPath("$.changes.length()").value(3))
            .andExpect(jsonPath("$.appliedRule.version").value("notification-default-v1"));
        mvc.perform(context(get(ALERTS+"/"+id),8,31)).andExpect(status().isNotFound());
        mvc.perform(context(get(ALERTS+"/"+id),7,32)).andExpect(status().isNotFound());
    }
    @Test void readsAreRecipientScopedIdempotentAndUnreadCountIgnoresFilter() throws Exception {
        consent(8,31,true);
        String id=posted();
        mvc.perform(context(get(ALERTS).param("severity","INFO"),7,31))
            .andExpect(jsonPath("$.content.length()").value(0)).andExpect(jsonPath("$.unreadCount").value(1));
        for(int i=0;i<2;i++) mvc.perform(context(patch(ALERTS+"/"+id),7,31).contentType(MediaType.APPLICATION_JSON).content("{\"read\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(0));
        mvc.perform(context(get(ALERTS+"/"+id),8,31)).andExpect(jsonPath("$.read").value(false));
        mvc.perform(context(post(ALERTS+"/read-all"),8,31).contentType(MediaType.APPLICATION_JSON)
            .content("{\"before\":\"2000-01-01T00:00:00Z\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(0));
        mvc.perform(context(post(ALERTS+"/read-all"),8,31)).andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(1));
        mvc.perform(context(post(ALERTS+"/read-all"),8,31)).andExpect(jsonPath("$.updatedCount").value(0));
    }
    @Test void malformedQueriesAndReadBodiesFail() throws Exception {
        String id=posted();
        for(String[] q:new String[][]{{"page","-1"},{"size","101"},{"sort","severity,desc"},{"severity",""},{"type","UNKNOWN"},{"read","TRUE"},{"extra","1"}})
            mvc.perform(context(get(ALERTS).param(q[0],q[1]),7,31)).andExpect(status().isBadRequest());
        for(String b:new String[]{"{}","{\"read\":false}","{\"read\":\"true\"}","{\"read\":true,\"extra\":0}"})
            mvc.perform(context(patch(ALERTS+"/"+id),7,31).contentType(MediaType.APPLICATION_JSON).content(b)).andExpect(status().isBadRequest());
        for(String b:new String[]{"{\"before\":null}","{\"before\":\"2026-09-15T00:00:00\"}","{\"extra\":1}"})
            mvc.perform(context(post(ALERTS+"/read-all"),7,31).contentType(MediaType.APPLICATION_JSON).content(b)).andExpect(status().isBadRequest());
    }
    @Test void duplicateCooldownReplayAndWithdrawalDoNotPostExtraReceipts() throws Exception {
        posted();
        processor.process(risk(1));
        processor.process(risk(2));
        processor.process(risk(3),com.ssafy.apseogage.notification.consumer.domain.ProcessedEvent.Mode.REPLAY,"1.0.0");
        consent(7,31,false);
        processor.process(risk(4));
        mvc.perform(context(get(ALERTS),7,31)).andExpect(jsonPath("$.unreadCount").value(1));
    }
}
