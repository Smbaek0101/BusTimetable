-- =========================================================================
-- shuttle_db 추가분 적용 (2026-11-19)
--  * 이미 사용 중인 shuttle_db 의 데이터는 그대로 두고, 아래 내용만 추가한다.
--    DB 를 새로 만드는 경우에는 이 파일 대신 shuttle_db_init.sql 을 실행하면 된다.
--  1) 날짜별 임시 기사 배정 테이블 dispatch_bus_override 추가
--  2) operation_log 를 (날짜, 회차, 호차) 기준 구조로 다시 생성
--     ※ 기존 operation_log 의 기록은 삭제된다 (적용 시점에 0건이었음)
--  3) 기사·전담 버스 13쌍(drv11~drv23) 추가 (이미 있으면 건너뜀)
--  4) 기본 담당 기사가 없는 회차·호차에만 기본 기사 배정 (139건)
--     이 DB 의 기존 배정과 시간이 겹치지 않도록 계산한 배정표
-- =========================================================================

USE shuttle_db;

CREATE TABLE IF NOT EXISTS dispatch_bus_override (
    override_id INT AUTO_INCREMENT PRIMARY KEY,
    operation_date DATE NOT NULL COMMENT '임시 배정이 적용되는 날짜',
    dispatch_id INT NOT NULL,
    vehicle_seq INT NOT NULL DEFAULT 1,
    driver_id VARCHAR(30) NULL COMMENT 'NULL 이면 그날 이 호차는 담당 기사 없음',
    reason VARCHAR(100) NULL COMMENT '변경 사유',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_override_slot (operation_date, dispatch_id, vehicle_seq),
    FOREIGN KEY (dispatch_id) REFERENCES dispatch(dispatch_id) ON DELETE CASCADE,
    FOREIGN KEY (driver_id) REFERENCES driver(driver_id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='날짜별 임시 기사 배정';

DROP TABLE IF EXISTS operation_log;
CREATE TABLE operation_log (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operation_date DATE NOT NULL,
    dispatch_id INT NOT NULL,
    vehicle_seq INT NOT NULL DEFAULT 1,
    driver_id VARCHAR(30) NULL COMMENT '보고한 기사',
    bus_id INT NULL COMMENT '보고 당시 차량',
    current_station_id INT NULL,
    current_passengers INT NOT NULL DEFAULT 0,
    status ENUM('WAITING', 'RUNNING', 'COMPLETED', 'DELAYED') NOT NULL DEFAULT 'WAITING',
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_log_slot (operation_date, dispatch_id, vehicle_seq),
    FOREIGN KEY (dispatch_id) REFERENCES dispatch(dispatch_id) ON DELETE CASCADE,
    FOREIGN KEY (driver_id) REFERENCES driver(driver_id) ON DELETE SET NULL,
    FOREIGN KEY (bus_id) REFERENCES bus(bus_id) ON DELETE SET NULL,
    FOREIGN KEY (current_station_id) REFERENCES station(station_id)
) ENGINE=InnoDB COMMENT='실시간 버스 위치 및 인원 현황';

INSERT IGNORE INTO driver (driver_id, password, name, phone) VALUES
('drv11', '1234', '김민준', '010-1111-1011'),
('drv12', '1234', '이서준', '010-1111-1012'),
('drv13', '1234', '박도윤', '010-1111-1013'),
('drv14', '1234', '최예준', '010-1111-1014'),
('drv15', '1234', '정시우', '010-1111-1015'),
('drv16', '1234', '강하준', '010-1111-1016'),
('drv17', '1234', '조지호', '010-1111-1017'),
('drv18', '1234', '윤주원', '010-1111-1018'),
('drv19', '1234', '장지후', '010-1111-1019'),
('drv20', '1234', '임준서', '010-1111-1020'),
('drv21', '1234', '한건우', '010-1111-1021'),
('drv22', '1234', '오현준', '010-1111-1022'),
('drv23', '1234', '서우진', '010-1111-1023');

INSERT IGNORE INTO bus (plate_number, capacity, driver_id) VALUES
('충남70자1011', 45, 'drv11'),
('충남70자1012', 45, 'drv12'),
('충남70자1013', 45, 'drv13'),
('충남70자1014', 45, 'drv14'),
('충남70자1015', 45, 'drv15'),
('충남70자1016', 45, 'drv16'),
('충남70자1017', 45, 'drv17'),
('충남70자1018', 45, 'drv18'),
('충남70자1019', 45, 'drv19'),
('충남70자1020', 45, 'drv20'),
('충남70자1021', 45, 'drv21'),
('충남70자1022', 45, 'drv22'),
('충남70자1023', 45, 'drv23');

INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq, active_days)
SELECT d.dispatch_id, b.bus_id, b.driver_id, v.seq, v.days
FROM (
    SELECT '온양온천역_평일' AS rname, 2 AS turn, 1 AS seq, 'drv20' AS drv, 'MON,TUE,WED,THU' AS days UNION ALL
    SELECT '온양온천역_평일', 3, 1, 'drv16', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '온양온천역_평일', 4, 1, 'drv16', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '온양온천역_평일', 5, 1, 'drv16', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '온양온천역_평일', 6, 1, 'drv16', 'MON,TUE,WED,THU' UNION ALL
    SELECT '온양온천역_평일', 7, 1, 'drv20', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 2, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 3, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 5, 1, 'drv01', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 6, 1, 'drv04', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 8, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 9, 1, 'drv09', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 10, 1, 'drv01', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 11, 1, 'drv17', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 12, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 13, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 14, 1, 'drv09', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 15, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 16, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 17, 1, 'drv09', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 18, 1, 'drv03', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 19, 1, 'drv09', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 20, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 21, 1, 'drv09', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 22, 1, 'drv03', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 23, 1, 'drv01', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 24, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 25, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 26, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 27, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 28, 1, 'drv09', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 29, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 30, 1, 'drv09', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 31, 1, 'drv17', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 32, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 33, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 34, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 35, 1, 'drv03', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 36, 1, 'drv01', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 37, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 38, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 39, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 40, 1, 'drv03', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 41, 1, 'drv03', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 42, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 2, 1, 'drv13', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 3, 1, 'drv18', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 6, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 7, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 8, 1, 'drv11', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 9, 1, 'drv18', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 10, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 11, 1, 'drv11', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 12, 1, 'drv18', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 13, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 14, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 15, 1, 'drv18', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 16, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 17, 1, 'drv18', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 18, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 19, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 20, 1, 'drv18', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 21, 1, 'drv08', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 22, 1, 'drv06', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 23, 1, 'drv18', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 24, 1, 'drv11', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 25, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 26, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 27, 1, 'drv11', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 28, 1, 'drv08', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 29, 1, 'drv06', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 30, 1, 'drv18', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 31, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 32, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 33, 1, 'drv18', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 2, 1, 'drv11', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 3, 1, 'drv12', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 4, 1, 'drv14', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 5, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 6, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 7, 1, 'drv21', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 8, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 10, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 11, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 12, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 13, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 14, 1, 'drv15', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 15, 1, 'drv22', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 16, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 17, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 18, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 19, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 20, 1, 'drv15', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 21, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 22, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 23, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 24, 1, 'drv15', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 25, 1, 'drv22', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 26, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 27, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 28, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 29, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 30, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 31, 1, 'drv14', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 32, 1, 'drv12', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 33, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 34, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 35, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 36, 1, 'drv12', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 37, 1, 'drv21', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 38, 1, 'drv12', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_토요일', 1, 1, 'drv01', 'SAT' UNION ALL
    SELECT '천안아산역_토요일', 2, 1, 'drv01', 'SAT' UNION ALL
    SELECT '천안아산역_토요일', 3, 1, 'drv01', 'SAT' UNION ALL
    SELECT '천안아산역_토요일', 4, 1, 'drv01', 'SAT' UNION ALL
    SELECT '천안역_토요일', 1, 1, 'drv02', 'SAT' UNION ALL
    SELECT '천안역_토요일', 2, 1, 'drv02', 'SAT' UNION ALL
    SELECT '천안역_토요일', 3, 1, 'drv02', 'SAT' UNION ALL
    SELECT '천안역_토요일', 4, 1, 'drv02', 'SAT' UNION ALL
    SELECT '천안터미널_토요일', 1, 1, 'drv03', 'SAT' UNION ALL
    SELECT '천안터미널_토요일', 2, 1, 'drv03', 'SAT' UNION ALL
    SELECT '천안터미널_토요일', 3, 1, 'drv03', 'SAT' UNION ALL
    SELECT '천안터미널_토요일', 4, 1, 'drv03', 'SAT' UNION ALL
    SELECT '천안아산역_일요일', 1, 1, 'drv01', 'SUN' UNION ALL
    SELECT '천안아산역_일요일', 2, 1, 'drv01', 'SUN' UNION ALL
    SELECT '천안아산역_일요일', 3, 1, 'drv01', 'SUN' UNION ALL
    SELECT '천안아산역_일요일', 4, 1, 'drv01', 'SUN' UNION ALL
    SELECT '천안아산역_일요일', 5, 1, 'drv01', 'SUN' UNION ALL
    SELECT '천안아산역_일요일', 6, 1, 'drv01', 'SUN' UNION ALL
    SELECT '천안역_일요일', 1, 1, 'drv02', 'SUN' UNION ALL
    SELECT '천안역_일요일', 2, 1, 'drv02', 'SUN' UNION ALL
    SELECT '천안역_일요일', 3, 1, 'drv02', 'SUN' UNION ALL
    SELECT '천안역_일요일', 4, 1, 'drv02', 'SUN' UNION ALL
    SELECT '천안역_일요일', 5, 1, 'drv04', 'SUN' UNION ALL
    SELECT '천안터미널_일요일', 1, 1, 'drv03', 'SUN' UNION ALL
    SELECT '천안터미널_일요일', 2, 1, 'drv03', 'SUN' UNION ALL
    SELECT '천안터미널_일요일', 3, 1, 'drv03', 'SUN' UNION ALL
    SELECT '천안터미널_일요일', 4, 1, 'drv03', 'SUN' UNION ALL
    SELECT '천안터미널_일요일', 5, 1, 'drv03', 'SUN'
) v
JOIN route r ON r.route_name = v.rname
JOIN dispatch d ON d.route_id = r.route_id AND d.turn_number = v.turn
JOIN bus b ON b.driver_id = v.drv
WHERE NOT EXISTS (
    SELECT 1 FROM dispatch_bus x WHERE x.dispatch_id = d.dispatch_id AND x.vehicle_seq = v.seq
);
