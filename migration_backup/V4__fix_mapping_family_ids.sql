CREATE TEMPORARY TABLE mapping_family_fix AS
SELECT
    tenant_id,
    name,
    UUID() AS family_id
FROM column_mapping
GROUP BY tenant_id, name;

UPDATE column_mapping cm
JOIN mapping_family_fix mf
    ON cm.tenant_id = mf.tenant_id
    AND cm.name = mf.name
SET cm.mapping_family_id = mf.family_id;

DROP TEMPORARY TABLE mapping_family_fix;