-- Omitted keys preserve legacy enabled behavior; global consent defaults remain false.
ALTER TABLE notification.notification_preference
    ADD COLUMN type_settings JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD CONSTRAINT notification_preference_type_settings_valid CHECK (
        jsonb_typeof(type_settings) = 'object'
        AND type_settings - ARRAY['SALES_DROP','MATERIAL_COST_RATIO_SPIKE','SETTLEMENT_AMOUNT_MISMATCH',
            'SETTLEMENT_DELAY','RECURRING_COST_CHANGED','SCENARIO_SAFETY_MARGIN_DROPPED',
            'LARGE_EXPENSE','FORECAST_DEVIATION','SCENARIO_RISK_CHANGED']::text[] = '{}'::jsonb
        AND NOT jsonb_path_exists(type_settings, '$.* ? (@.type() != "boolean")')
    );
