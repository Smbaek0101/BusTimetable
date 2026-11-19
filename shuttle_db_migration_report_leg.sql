-- 11/19 기사 배정 스키마가 있는 DB에서 방향을 추가한다.
-- 그 이전 DB는 기존 operation_log를 백업하고 배차/호차로 변환한 뒤 적용한다.
-- shuttle_db_migration_20261119.sql은 기존 operation_log를 삭제하므로 이 파일에서 실행하지 않는다.
USE shuttle_db;

SET @report_slot_schema = (
    SELECT COUNT(*) = 2 FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'operation_log'
      AND column_name IN ('dispatch_id', 'vehicle_seq')
);
SET @report_leg_sql = CASE
    WHEN NOT @report_slot_schema THEN 'SELECT ''Skipped: dispatch_id and vehicle_seq are required'' AS migration_status'
    WHEN EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'operation_log'
          AND column_name = 'current_leg'
    ) THEN 'SELECT ''current_leg already exists'' AS migration_status'
    ELSE 'ALTER TABLE operation_log ADD COLUMN current_leg ENUM(''TO_CAMPUS'', ''FROM_CAMPUS'') NULL AFTER current_station_id'
END;
PREPARE report_leg_migration FROM @report_leg_sql;
EXECUTE report_leg_migration;
DEALLOCATE PREPARE report_leg_migration;

-- 편도는 배차 방향을 그대로 쓸 수 있음. 왕복의 기존 보고는 구간 미상으로 유지.
SET @report_leg_backfill = IF(
    @report_slot_schema,
    'UPDATE operation_log ol JOIN dispatch d ON d.dispatch_id = ol.dispatch_id SET ol.current_leg = d.direction_type, ol.updated_at = ol.updated_at WHERE ol.current_leg IS NULL AND d.direction_type IN (''TO_CAMPUS'', ''FROM_CAMPUS'')',
    'SELECT ''Skipped: no direction backfill'' AS migration_status'
);
PREPARE report_leg_backfill FROM @report_leg_backfill;
EXECUTE report_leg_backfill;
DEALLOCATE PREPARE report_leg_backfill;
