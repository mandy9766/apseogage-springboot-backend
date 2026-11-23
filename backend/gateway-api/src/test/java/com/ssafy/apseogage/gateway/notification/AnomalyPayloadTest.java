package com.ssafy.apseogage.gateway.notification;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
class AnomalyPayloadTest {
 @Test void acceptsRatioChangesAndRejectsWrongUnits() {
  var json=JsonMapper.builder().build();
  var payload=json.readTree(NotificationGatewayTest.DETAIL.replace("MINIMUM_MONTH_END_BALANCE","MATERIAL_COST_RATIO").replace("\"before\":100,\"after\":-40,\"unit\":\"KRW\"","\"before\":0.30,\"after\":0.34,\"unit\":\"RATIO\""));
  assertThatCode(()->NotificationPayloadValidator.validate(payload,NotificationResponses.Detail.class,NotificationGatewayTest.ID,null,null)).doesNotThrowAnyException();
  var wrong=json.readTree(payload.toString().replace("RATIO","KRW"));
  assertThatThrownBy(()->NotificationPayloadValidator.validate(wrong,NotificationResponses.Detail.class,NotificationGatewayTest.ID,null,null)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void forwardsAllAnomalyMetricsRulesAndDetectorSampleMetadata() {
  var json=JsonMapper.builder().build();
  for(String metric:java.util.List.of("SALES_AMOUNT","MATERIAL_COST_RATIO","SETTLEMENT_AMOUNT","SETTLEMENT_DELAY_DAYS","RECURRING_COST","EXPENSE_AMOUNT","NET_CASHFLOW")) {
   String unit=metric.equals("MATERIAL_COST_RATIO")?"RATIO":metric.equals("SETTLEMENT_DELAY_DAYS")?"DAYS":"KRW";
   var payload=(tools.jackson.databind.node.ObjectNode)json.readTree(NotificationGatewayTest.DETAIL);
   payload.put("type","SALES_DROP");payload.putNull("relatedRef");
   payload.set("changes",json.readTree("[{\"metric\":\""+metric+"\",\"unit\":\""+unit+"\",\"before\":1,\"after\":2}]"));
   payload.set("appliedRule",json.readTree("{\"version\":\"anomaly-1.0\",\"conditions\":[{\"metric\":\""+metric+"\",\"operator\":\"GREATER_THAN_OR_EQUAL\",\"value\":1,\"unit\":\""+unit+"\"}]}"));
   payload.set("detector",json.readTree("{\"name\":\"SALES_DROP\",\"version\":\"anomaly-1.0\",\"sampleCount\":4,\"minimumSamples\":3,\"exceptionRule\":[]}"));
   NotificationPayloadValidator.validate(payload,NotificationResponses.Detail.class,NotificationGatewayTest.ID,null,null);
   var result=json.treeToValue(payload,NotificationResponses.Detail.class);
   assertThat(result.changes().getFirst().metric().name()).isEqualTo(metric);
   assertThat(result.detector().sampleCount()).isEqualTo(4);
   assertThat(result.detector().exceptionRule()).isEmpty();
  }
 }
}
