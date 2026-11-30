-- Los alquileres históricos conservan el cobro y su hora de fin.
SET @rental_schema_sql = IF(
    EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'alquiler'
            AND COLUMN_NAME IN ('payment_intent_id', 'horas', 'importe_centimos', 'hora_fin')
            AND IS_NULLABLE = 'NO'
    ),
    'ALTER TABLE alquiler MODIFY payment_intent_id VARCHAR(255) NULL, MODIFY horas INT NULL, MODIFY importe_centimos BIGINT NULL, MODIFY hora_fin DATETIME(6) NULL',
    'SELECT 1'
);
PREPARE rental_schema_update FROM @rental_schema_sql;
EXECUTE rental_schema_update;
DEALLOCATE PREPARE rental_schema_update;

UPDATE vehiculo SET recarga_desde = CURRENT_TIMESTAMP(6)
WHERE estacion_id IS NOT NULL AND recarga_desde IS NULL;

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
