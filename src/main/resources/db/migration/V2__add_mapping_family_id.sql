ALTER TABLE column_mapping
ADD COLUMN mapping_family_id CHAR(36);

UPDATE column_mapping cm
JOIN (
    SELECT tenant_id, name, UUID() AS family_id
    FROM (
        SELECT DISTINCT tenant_id, name
        FROM column_mapping
    ) AS mappings
) AS families
ON cm.tenant_id = families.tenant_id
AND cm.name = families.name
SET cm.mapping_family_id = families.family_id
WHERE cm.mapping_family_id IS NULL;

ALTER TABLE column_mapping
MODIFY COLUMN mapping_family_id CHAR(36) NOT NULL;

CREATE INDEX idx_mapping_family_version
ON column_mapping (tenant_id, mapping_family_id, version);