-- Hibernate crea las columnas nuevas. Las columnas antiguas deben admitir
-- NULL porque una cuenta ciudadana carece de ubicación y el token se consume.
SET @identity_schema_sql = IF(
    EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user'
            AND COLUMN_NAME IN ('municipio', 'latitud', 'longitud', 'token_creacion')
            AND IS_NULLABLE = 'NO'
    ),
    'ALTER TABLE `user` MODIFY municipio VARCHAR(255) NULL, MODIFY latitud DOUBLE NULL, MODIFY longitud DOUBLE NULL, MODIFY token_creacion VARCHAR(36) NULL',
    'SELECT 1'
);
PREPARE identity_schema_update FROM @identity_schema_sql;
EXECUTE identity_schema_update;
DEALLOCATE PREPARE identity_schema_update;

-- Las firmas admiten PNG de hasta 96 KiB. Amplía los BLOB de instalaciones anteriores.
SET @signature_schema_sql = IF(
    EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'firmas_ciudadanas'
            AND COLUMN_NAME = 'png' AND DATA_TYPE IN ('tinyblob', 'blob')
    ),
    'ALTER TABLE firmas_ciudadanas MODIFY COLUMN png MEDIUMBLOB NOT NULL',
    'SELECT 1'
);
PREPARE signature_schema_update FROM @signature_schema_sql;
EXECUTE signature_schema_update;
DEALLOCATE PREPARE signature_schema_update;

-- Hibernate añade las columnas nuevas, pero no elimina las antiguas.
SET @audit_legacy_columns = (
    SELECT GROUP_CONCAT(CONCAT('DROP COLUMN ', COLUMN_NAME) ORDER BY ORDINAL_POSITION SEPARATOR ', ')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'registro_operaciones'
        AND COLUMN_NAME IN ('backend', 'correlacion_id')
);
SET @audit_schema_sql = IFNULL(CONCAT('ALTER TABLE registro_operaciones ', @audit_legacy_columns), 'SELECT 1');
PREPARE audit_schema_update FROM @audit_schema_sql;
EXECUTE audit_schema_update;
DEALLOCATE PREPARE audit_schema_update;
