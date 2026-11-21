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
