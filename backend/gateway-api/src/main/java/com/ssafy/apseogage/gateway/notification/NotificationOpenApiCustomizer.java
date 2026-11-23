package com.ssafy.apseogage.gateway.notification;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/** Swagger annotation allowableValues are strings; publish actual JSON booleans for literal-only fields. */
@Component
public class NotificationOpenApiCustomizer implements OpenApiCustomizer {
    @Override public void customise(OpenAPI api) {
        if(api.getComponents()==null||api.getComponents().getSchemas()==null)return;
        for(String name:List.of("NotificationPreferenceRequest","NotificationPreferences","NotificationPreferenceUpdate")) {
            booleanEnum(api,name,"pushEnabled",false);
            typeSettings(api,name);
        }
        for(String name:List.of("NotificationReadRequest","NotificationReadResult"))booleanEnum(api,name,"read",true);
    }
    private static void typeSettings(OpenAPI api,String name) {
        var schema=api.getComponents().getSchemas().get(name);
        if(schema==null||schema.getProperties()==null)return;
        var settings=new ObjectSchema();settings.setAdditionalProperties(false);
        settings.setDescription(name.equals("NotificationPreferenceRequest")
            ?"Partial alert type patch; omitted keys retain their saved values. Omission preserves all settings."
            :"All nine saved alert types. May be omitted by an older service during a rolling upgrade.");
        for(var type:NotificationResponses.AlertType.values()) {
            settings.addProperty(type.name(),new BooleanSchema());
            if(!name.equals("NotificationPreferenceRequest")) settings.addRequiredItem(type.name());
        }
        schema.addProperty("typeSettings",settings);
    }
    @SuppressWarnings("unchecked")
    private static void booleanEnum(OpenAPI api,String name,String property,boolean value) {
        var schema=api.getComponents().getSchemas().get(name);
        if(schema!=null&&schema.getProperties()!=null&&schema.getProperties().get(property)!=null)
            ((Schema<Boolean>)schema.getProperties().get(property)).setEnum(List.of(value));
    }
}
