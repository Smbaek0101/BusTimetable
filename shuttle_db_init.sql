-- =========================================================================
-- 선문대학교 셔틀버스 관리 시스템 (shuttle_db) 전체 스키마 및 초기 데이터 SQL
-- (노선별 실제 등교/하교 경유 경로 및 시간표 기반 테이블 반영)
-- =========================================================================

DROP DATABASE IF EXISTS shuttle_db;
CREATE DATABASE shuttle_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE shuttle_db;

-- =========================================================================
-- 1. 테이블 스키마 선언 (총 14개 테이블)
-- =========================================================================

CREATE TABLE driver (
    driver_id VARCHAR(30) PRIMARY KEY COMMENT '기사 로그인 ID',
    password VARCHAR(255) NOT NULL COMMENT '비밀번호',
    name VARCHAR(50) NOT NULL COMMENT '기사 성함',
    phone VARCHAR(20) NOT NULL COMMENT '연락처'
) ENGINE=InnoDB COMMENT='버스기사 정보';

CREATE TABLE bus (
    bus_id INT AUTO_INCREMENT PRIMARY KEY,
    plate_number VARCHAR(20) NOT NULL UNIQUE COMMENT '차량번호',
    capacity INT NOT NULL DEFAULT 45 COMMENT '좌석 정원',
    driver_id VARCHAR(30) NULL UNIQUE COMMENT '전담 버스기사 ID (1:1 연결)',
    CONSTRAINT fk_bus_driver FOREIGN KEY (driver_id) REFERENCES driver(driver_id) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='셔틀버스 차량 정보';

CREATE TABLE station (
    station_id INT AUTO_INCREMENT PRIMARY KEY,
    station_name VARCHAR(100) NOT NULL UNIQUE COMMENT '정거장명',
    is_campus TINYINT(1) NOT NULL DEFAULT 0 COMMENT '교내 정거장 여부'
) ENGINE=InnoDB COMMENT='정거장 정보';

CREATE TABLE route (
    route_id INT AUTO_INCREMENT PRIMARY KEY,
    route_name VARCHAR(100) NOT NULL UNIQUE COMMENT '노선명',
    day_category ENUM('WEEKDAY', 'SATURDAY', 'SUNDAY') NOT NULL COMMENT '운행 요일 구분',
    to_campus_path VARCHAR(255) NOT NULL COMMENT '등교 운행노선 (역/터미널 -> 아산캠퍼스)',
    from_campus_path VARCHAR(255) NOT NULL COMMENT '하교 운행노선 (아산캠퍼스 -> 역/터미널)'
) ENGINE=InnoDB COMMENT='노선 정보 및 등하교 경로';

CREATE TABLE route_station (
    route_station_id INT AUTO_INCREMENT PRIMARY KEY,
    route_id INT NOT NULL,
    station_id INT NOT NULL,
    stop_order INT NOT NULL COMMENT '시간표 컬럼 순서',
    direction ENUM('FROM_CAMPUS', 'TURNAROUND', 'TO_CAMPUS') NOT NULL,
    FOREIGN KEY (route_id) REFERENCES route(route_id) ON DELETE CASCADE,
    FOREIGN KEY (station_id) REFERENCES station(station_id) ON DELETE CASCADE,
    UNIQUE KEY uk_route_order (route_id, stop_order)
) ENGINE=InnoDB COMMENT='노선별 시간표 정거장 순서';

CREATE TABLE route_duration_rule (
    rule_id INT AUTO_INCREMENT PRIMARY KEY,
    route_id INT NOT NULL,
    direction ENUM('FROM_CAMPUS', 'TO_CAMPUS') NOT NULL,
    time_range_start TIME NOT NULL,
    time_range_end TIME NOT NULL,
    expected_minutes INT NOT NULL,
    is_congestion TINYINT(1) NOT NULL DEFAULT 0,
    FOREIGN KEY (route_id) REFERENCES route(route_id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='구간별 소요시간 규칙';

CREATE TABLE dispatch (
    dispatch_id INT AUTO_INCREMENT PRIMARY KEY,
    route_id INT NOT NULL,
    turn_number INT NOT NULL COMMENT '시간표 순번',
    direction_type ENUM('TO_CAMPUS', 'FROM_CAMPUS', 'ROUND_TRIP') NOT NULL DEFAULT 'ROUND_TRIP'
        COMMENT 'TO_CAMPUS: 등교 전용, FROM_CAMPUS: 하교 전용, ROUND_TRIP: 왕복(하교+등교)',
    mon TINYINT(1) NOT NULL DEFAULT 1,
    tue TINYINT(1) NOT NULL DEFAULT 1,
    wed TINYINT(1) NOT NULL DEFAULT 1,
    thu TINYINT(1) NOT NULL DEFAULT 1,
    fri TINYINT(1) NOT NULL DEFAULT 1,
    sat TINYINT(1) NOT NULL DEFAULT 0,
    sun TINYINT(1) NOT NULL DEFAULT 0,
    allow_student_hall TINYINT(1) NOT NULL DEFAULT 0 COMMENT '하교 시 학생회관 승차 가능 여부',
    bus_count INT NOT NULL DEFAULT 1 COMMENT '운행 대수',
    special_note VARCHAR(100) NULL COMMENT '운행 특이사항',
    FOREIGN KEY (route_id) REFERENCES route(route_id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='회차별 배차 스케줄';

CREATE TABLE dispatch_bus (
    dispatch_bus_id INT AUTO_INCREMENT PRIMARY KEY,
    dispatch_id INT NOT NULL,
    bus_id INT NOT NULL,
    driver_id VARCHAR(30) NOT NULL,
    vehicle_seq INT NOT NULL DEFAULT 1,
    active_days VARCHAR(30) NOT NULL DEFAULT 'MON,TUE,WED,THU,FRI',
    FOREIGN KEY (dispatch_id) REFERENCES dispatch(dispatch_id) ON DELETE CASCADE,
    FOREIGN KEY (bus_id) REFERENCES bus(bus_id),
    FOREIGN KEY (driver_id) REFERENCES driver(driver_id)
) ENGINE=InnoDB COMMENT='배차 회차별 차량·기사 배정 (기본 담당, 영구)';

-- 관리자가 특정 날짜에만 기사를 바꾸는 임시 배정. 그날이 지나면 dispatch_bus 의 기본 담당으로 돌아감
CREATE TABLE dispatch_bus_override (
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

CREATE TABLE timetable_detail (
    detail_id INT AUTO_INCREMENT PRIMARY KEY,
    dispatch_id INT NOT NULL,
    station_id INT NOT NULL,
    stop_status ENUM('SCHEDULED', 'CONDITIONAL', 'PASS_THROUGH', 'SKIP') NOT NULL,
    scheduled_time TIME NULL,
    min_offset_min INT NULL,
    max_offset_min INT NULL,
    FOREIGN KEY (dispatch_id) REFERENCES dispatch(dispatch_id) ON DELETE CASCADE,
    FOREIGN KEY (station_id) REFERENCES station(station_id)
) ENGINE=InnoDB COMMENT='정거장별 상세 시간표';

CREATE TABLE calendar_exception (
    exception_date DATE PRIMARY KEY,
    operation_type ENUM('NO_SERVICE', 'AS_SUNDAY', 'AS_SATURDAY') NOT NULL,
    reason VARCHAR(100) NOT NULL
) ENGINE=InnoDB COMMENT='특수일 운행 예외 스케줄';

-- 기사 앱에서 보고한 운행 현황. 날짜마다 담당 기사가 바뀔 수 있으므로 (날짜, 회차, 호차) 1행으로 관리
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

CREATE TABLE board_post (
    post_id INT AUTO_INCREMENT PRIMARY KEY,
    category ENUM('INQUIRY', 'LOST_ITEM', 'ETC') NOT NULL DEFAULT 'INQUIRY',
    title VARCHAR(200) NOT NULL,
    content TEXT NOT NULL,
    author_name VARCHAR(50) NOT NULL,
    author_role ENUM('STUDENT', 'DRIVER', 'ADMIN') NOT NULL DEFAULT 'STUDENT',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB COMMENT='모바일-관리자 연동 게시판';

CREATE TABLE notice (
    notice_id INT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    content TEXT NOT NULL,
    is_scheduled TINYINT(1) NOT NULL DEFAULT 0,
    scheduled_time TIME NULL,
    is_sent TINYINT(1) NOT NULL DEFAULT 0,
    is_pinned TINYINT(1) NOT NULL DEFAULT 0 COMMENT '관리자가 중요 공지로 상단 고정',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB COMMENT='학생 공지 및 예약 발송 관리';


-- =========================================================================
-- 2. 더미 기사 및 1:1 전담 버스 데이터 (23쌍 연결)
--    평일 오전 최대 23개 회차가 동시에 운행하므로 모든 회차에 기본 기사를 배정하려면 23명 필요
-- =========================================================================

INSERT INTO driver (driver_id, password, name, phone) VALUES
('drv01', '1234', '김철수', '010-1111-1001'),
('drv02', '1234', '이영희', '010-1111-1002'),
('drv03', '1234', '박민수', '010-1111-1003'),
('drv04', '1234', '정수진', '010-1111-1004'),
('drv05', '1234', '최동훈', '010-1111-1005'),
('drv06', '1234', '강지훈', '010-1111-1006'),
('drv07', '1234', '윤서연', '010-1111-1007'),
('drv08', '1234', '장현우', '010-1111-1008'),
('drv09', '1234', '한미영', '010-1111-1009'),
('drv10', '1234', '오세훈', '010-1111-1010'),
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

-- 좌석 정원: 대형 45인승(천안아산역·천안역·천안터미널 주력), 대형 41인승, 중형 35인승, 소형 25인승(이용이 적은 회차·중간노선)
INSERT INTO bus (plate_number, capacity, driver_id) VALUES
('충남70자1001', 45, 'drv01'),
('충남70자1002', 45, 'drv02'),
('충남70자1003', 45, 'drv03'),
('충남70자1004', 41, 'drv04'),
('충남70자1005', 25, 'drv05'),
('충남70자1006', 41, 'drv06'),
('충남70자1007', 35, 'drv07'),
('충남70자1008', 35, 'drv08'),
('충남70자1009', 45, 'drv09'),
('충남70자1010', 41, 'drv10'),
('충남70자1011', 41, 'drv11'),
('충남70자1012', 35, 'drv12'),
('충남70자1013', 25, 'drv13'),
('충남70자1014', 35, 'drv14'),
('충남70자1015', 45, 'drv15'),
('충남70자1016', 35, 'drv16'),
('충남70자1017', 45, 'drv17'),
('충남70자1018', 45, 'drv18'),
('충남70자1019', 45, 'drv19'),
('충남70자1020', 25, 'drv20'),
('충남70자1021', 41, 'drv21'),
('충남70자1022', 45, 'drv22'),
('충남70자1023', 35, 'drv23');


-- =========================================================================
-- 3. 정거장 및 노선(등교/하교 경유 경로 포함) 마스터 데이터
-- =========================================================================

INSERT INTO station (station_name, is_campus) VALUES
('아산캠퍼스(출발)', 1),
('아산캠퍼스(도착)', 1),
-- 천안아산역 경유지
('탕정역', 0),
('시티프라디움', 0),
('천안아산역(출발)', 0),
-- 천안역 경유지
('월봉청솔1단지', 0),
('쌍용동하이마트', 0),
('천안역(출발)', 0),
('하이렉스파건너편', 0),
('용암마을', 0),
-- 천안터미널 경유지
('불당상업지구 입구', 0),
('그린빌아파트', 0),
('한방병원 건너편', 0),
('천안터미널', 0),
('두정동(대전한방병원 옆) 맥도날드', 0),
('홈마트 에브리데이', 0),
('서울대정병원', 0),
('갤러리아 건너편', 0),
-- 온양온천역 경유지
('주은아파트 버스정류장', 0),
('온양온천역', 0),
('아산터미널', 0),
('권곡초 버스정류장', 0);

INSERT INTO route (route_name, day_category, to_campus_path, from_campus_path) VALUES
('천안아산역_평일', 'WEEKDAY',
 '천안아산역 > 아산캠퍼스',
 '아산캠퍼스 > 탕정역 > 시티프라디움 > 천안아산역'),

('천안역_평일', 'WEEKDAY',
 '천안역 > 하이렉스파건너편 > 용암마을 > 아산캠퍼스',
 '아산캠퍼스 > 월봉청솔1단지 > 쌍용동하이마트 > 천안역'),

('천안터미널_평일', 'WEEKDAY',
 '천안터미널 > 두정동(대전한방병원 옆) 맥도날드 > 홈마트 에브리데이 > 서울대정병원 > 갤러리아 건너편 > 아산캠퍼스',
 '아산캠퍼스 > 불당상업지구 입구 > 그린빌아파트 > 한방병원 건너편 > 천안터미널'),

('온양온천역_평일', 'WEEKDAY',
 '주은아파트 버스정류장 > 온양온천역 > 아산터미널 > 권곡초 버스정류장 > 아산캠퍼스',
 '아산캠퍼스 > 온양온천역'),

('천안아산역_토요일', 'SATURDAY',
 '천안아산역 > 아산캠퍼스',
 '아산캠퍼스 > 탕정역 > 시티프라디움 > 천안아산역'),

('천안역_토요일', 'SATURDAY',
 '천안역 > 하이렉스파건너편 > 용암마을 > 아산캠퍼스',
 '아산캠퍼스 > 월봉청솔1단지 > 쌍용동하이마트 > 천안역'),

('천안터미널_토요일', 'SATURDAY',
 '천안터미널 > 두정동(대전한방병원 옆) 맥도날드 > 홈마트 에브리데이 > 서울대정병원 > 갤러리아 건너편 > 아산캠퍼스',
 '아산캠퍼스 > 불당상업지구 입구 > 그린빌아파트 > 한방병원 건너편 > 천안터미널'),

('천안아산역_일요일', 'SUNDAY',
 '천안아산역 > 아산캠퍼스',
 '아산캠퍼스 > 탕정역 > 시티프라디움 > 천안아산역'),

('천안역_일요일', 'SUNDAY',
 '천안역 > 하이렉스파건너편 > 용암마을 > 아산캠퍼스',
 '아산캠퍼스 > 월봉청솔1단지 > 쌍용동하이마트 > 천안역'),

('천안터미널_일요일', 'SUNDAY',
 '천안터미널 > 두정동(대전한방병원 옆) 맥도날드 > 홈마트 에브리데이 > 서울대정병원 > 갤러리아 건너편 > 아산캠퍼스',
 '아산캠퍼스 > 불당상업지구 입구 > 그린빌아파트 > 한방병원 건너편 > 천안터미널');

-- 노선별 시간표에 실제 표시되는 정거장 매핑 (예상시간이 없는 단순 경유지는 제외)
INSERT INTO route_station (route_id, station_id, stop_order, direction)
SELECT r.route_id, s.station_id, v.ord, v.dir
FROM route r
JOIN (
    -- 천안아산역
    SELECT '천안아산역_평일' AS rname, '아산캠퍼스(출발)' AS sname, 1 AS ord, 'FROM_CAMPUS' AS dir UNION ALL
    SELECT '천안아산역_평일', '천안아산역(출발)', 2, 'TURNAROUND' UNION ALL
    SELECT '천안아산역_평일', '아산캠퍼스(도착)', 3, 'TO_CAMPUS' UNION ALL
    SELECT '천안아산역_토요일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안아산역_토요일', '천안아산역(출발)', 2, 'TURNAROUND' UNION ALL
    SELECT '천안아산역_토요일', '아산캠퍼스(도착)', 3, 'TO_CAMPUS' UNION ALL
    SELECT '천안아산역_일요일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안아산역_일요일', '천안아산역(출발)', 2, 'TURNAROUND' UNION ALL
    SELECT '천안아산역_일요일', '아산캠퍼스(도착)', 3, 'TO_CAMPUS' UNION ALL

    -- 천안역
    SELECT '천안역_평일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안역_평일', '천안역(출발)', 2, 'TURNAROUND' UNION ALL
    SELECT '천안역_평일', '하이렉스파건너편', 3, 'TO_CAMPUS' UNION ALL
    SELECT '천안역_평일', '용암마을', 4, 'TO_CAMPUS' UNION ALL
    SELECT '천안역_평일', '아산캠퍼스(도착)', 5, 'TO_CAMPUS' UNION ALL
    SELECT '천안역_토요일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안역_토요일', '천안역(출발)', 2, 'TURNAROUND' UNION ALL
    SELECT '천안역_토요일', '아산캠퍼스(도착)', 3, 'TO_CAMPUS' UNION ALL
    SELECT '천안역_일요일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안역_일요일', '천안역(출발)', 2, 'TURNAROUND' UNION ALL
    SELECT '천안역_일요일', '아산캠퍼스(도착)', 3, 'TO_CAMPUS' UNION ALL

    -- 천안터미널
    SELECT '천안터미널_평일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안터미널_평일', '천안터미널', 2, 'TURNAROUND' UNION ALL
    SELECT '천안터미널_평일', '두정동(대전한방병원 옆) 맥도날드', 3, 'TO_CAMPUS' UNION ALL
    SELECT '천안터미널_평일', '홈마트 에브리데이', 4, 'TO_CAMPUS' UNION ALL
    SELECT '천안터미널_평일', '서울대정병원', 5, 'TO_CAMPUS' UNION ALL
    SELECT '천안터미널_평일', '아산캠퍼스(도착)', 6, 'TO_CAMPUS' UNION ALL
    SELECT '천안터미널_토요일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안터미널_토요일', '천안터미널', 2, 'TURNAROUND' UNION ALL
    SELECT '천안터미널_토요일', '아산캠퍼스(도착)', 3, 'TO_CAMPUS' UNION ALL
    SELECT '천안터미널_일요일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '천안터미널_일요일', '천안터미널', 2, 'TURNAROUND' UNION ALL
    SELECT '천안터미널_일요일', '아산캠퍼스(도착)', 3, 'TO_CAMPUS' UNION ALL

    -- 온양온천역
    SELECT '온양온천역_평일', '아산캠퍼스(출발)', 1, 'FROM_CAMPUS' UNION ALL
    SELECT '온양온천역_평일', '주은아파트 버스정류장', 2, 'TO_CAMPUS' UNION ALL
    SELECT '온양온천역_평일', '온양온천역', 3, 'TURNAROUND' UNION ALL
    SELECT '온양온천역_평일', '아산터미널', 4, 'TO_CAMPUS' UNION ALL
    SELECT '온양온천역_평일', '권곡초 버스정류장', 5, 'TO_CAMPUS' UNION ALL
    SELECT '온양온천역_평일', '아산캠퍼스(도착)', 6, 'TO_CAMPUS'
) v ON r.route_name = v.rname
JOIN station s ON s.station_name = v.sname;


-- =========================================================================
-- 4. 2026-2학기 셔틀버스 시간표 적재 프로시저
-- =========================================================================

DELIMITER $$

CREATE PROCEDURE sp_load_all_timetables()
BEGIN
    DECLARE v_route_id INT;
    DECLARE v_disp_id INT;

    -- [A] 천안아산역_평일 (42개 회차)
    SELECT route_id INTO v_route_id FROM route WHERE route_name = '천안아산역_평일';

    DROP TEMPORARY TABLE IF EXISTS tmp_caa;
    CREATE TEMPORARY TABLE tmp_caa (
        turn INT, t_dep VARCHAR(10), t_sta VARCHAR(10), t_arr VARCHAR(10),
        fri TINYINT, hall TINYINT, bcnt INT, note VARCHAR(100)
    );

    INSERT INTO tmp_caa VALUES
    (1,'08:05','08:25','08:40',1,0,1,NULL),
    (2,'X','08:35','08:50',0,0,1,'금(X)'),
    (3,'X','08:40','08:55',0,0,1,'금(X)'),
    (4,'X','08:45','09:00',1,0,2,'월~화 2대 운행'),
    (5,'X','08:50','09:05',0,0,1,'금(X)'),
    (6,'X','08:55','09:10',1,0,1,NULL),
    (7,'X','09:00','09:15',1,0,2,'월~목 2대 운행'),
    (8,'X','09:05','09:20',0,0,1,'금(X)'),
    (9,'X','09:10','09:25',1,0,1,NULL),
    (10,'X','09:15','09:30',0,0,1,'금(X)'),
    (11,'09:30','09:50','10:05',1,0,1,NULL),
    (12,'09:50','10:10','10:25',1,0,1,NULL),
    (13,'10:20','10:40','10:55',0,0,1,'금(X)'),
    (14,'10:30','10:50','11:05',0,0,1,'금(X)'),
    (15,'10:45','11:05','11:20',1,0,1,NULL),
    (16,'10:55','11:15','11:30',0,0,1,'금(X)'),
    (17,'11:25','11:45','12:00',0,0,1,'금(X)'),
    (18,'11:45','12:05','12:20',1,0,1,NULL),
    (19,'12:15','12:35','12:50',0,0,1,'금(X)'),
    (20,'12:35','12:55','13:10',0,0,1,'금(X)'),
    (21,'13:10','13:30','13:45',1,0,1,NULL),
    (22,'13:40','14:00','14:15',1,1,1,'학생회관 승차 가능'),
    (23,'13:50','14:10','14:25',0,1,1,'금(X), 학생회관 승차 가능'),
    (24,'14:40','15:00','15:15',1,1,1,'학생회관 승차 가능'),
    (25,'14:50','15:10','15:25',0,1,1,'금(X), 학생회관 승차 가능'),
    (26,'15:30','15:50','16:05',1,1,1,'학생회관 승차 가능'),
    (27,'15:35','15:55','16:10',0,0,1,'금(X)'),
    (28,'15:40','16:00','16:15',1,0,1,NULL),
    (29,'15:50','16:10','16:25',0,0,1,'금(X)'),
    (30,'16:30','16:50','17:05',0,0,1,'금(X)'),
    (31,'16:40','17:00','17:15',1,0,1,NULL),
    (32,'16:50','17:10','17:25',0,0,1,'금(X)'),
    (33,'17:00','17:20','17:35',1,0,1,NULL),
    (34,'17:30','17:50','18:05',0,0,1,'금(X)'),
    (35,'17:40','18:00','18:15',1,0,1,NULL),
    (36,'17:50','18:10','18:25',0,0,1,'금(X)'),
    (37,'18:15','18:35','18:50',0,0,1,'금(X)'),
    (38,'18:35','18:55','19:10',1,0,1,NULL),
    (39,'18:45','19:05','19:20',0,0,1,'금(X)'),
    (40,'19:45','20:05','20:20',1,1,1,'학생회관 승차 가능'),
    (41,'20:45','21:05','21:20',1,1,1,'학생회관 승차 가능'),
    (42,'21:15','21:35','21:50',1,1,1,'학생회관 승차 가능');

    BEGIN
        DECLARE done INT DEFAULT 0;
        DECLARE v_turn INT; DECLARE v_dep, v_sta, v_arr VARCHAR(10);
        DECLARE v_fri, v_hall TINYINT; DECLARE v_bcnt INT; DECLARE v_note VARCHAR(100);
        DECLARE cur CURSOR FOR SELECT * FROM tmp_caa;
        DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

        OPEN cur;
        read_loop: LOOP
            FETCH cur INTO v_turn, v_dep, v_sta, v_arr, v_fri, v_hall, v_bcnt, v_note;
            IF done THEN LEAVE read_loop; END IF;

            INSERT INTO dispatch (route_id, turn_number, direction_type, mon, tue, wed, thu, fri, sat, sun, allow_student_hall, bus_count, special_note)
            VALUES (v_route_id, v_turn, IF(v_dep='X', 'TO_CAMPUS', 'ROUND_TRIP'), 1, 1, 1, 1, v_fri, 0, 0, v_hall, v_bcnt, v_note);
            SET v_disp_id = LAST_INSERT_ID();

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, IF(v_dep='X','SKIP','SCHEDULED'), IF(v_dep='X',NULL,STR_TO_DATE(v_dep,'%H:%i'))
            FROM station WHERE station_name='아산캠퍼스(출발)';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_sta,'%H:%i')
            FROM station WHERE station_name='천안아산역(출발)';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_arr,'%H:%i')
            FROM station WHERE station_name='아산캠퍼스(도착)';
        END LOOP;
        CLOSE cur;
    END;

    -- [B] 천안역_평일 (33개 회차)
    SELECT route_id INTO v_route_id FROM route WHERE route_name = '천안역_평일';

    DROP TEMPORARY TABLE IF EXISTS tmp_ca;
    CREATE TEMPORARY TABLE tmp_ca (
        turn INT, t_dep VARCHAR(10), t_sta VARCHAR(10), t_hi VARCHAR(10), t_yong VARCHAR(10), t_arr VARCHAR(10),
        fri TINYINT, hall TINYINT, note VARCHAR(100)
    );

    INSERT INTO tmp_ca VALUES
    (1,'07:40','08:15','COND','PASS','08:45',1,0,NULL),
    (2,'X','08:30','COND','PASS','09:00',0,0,'금(X)'),
    (3,'X','08:40','COND','PASS','09:10',1,0,NULL),
    (4,'X','08:45','COND','PASS','09:15',0,0,'금(X)'),
    (5,'X','X','08:50','COND2','09:05',1,0,'중간노선 전용'),
    (6,'X','08:50','COND','PASS','09:20',1,0,NULL),
    (7,'X','09:00','COND','PASS','09:30',0,0,'금(X)'),
    (8,'X','09:05','COND','PASS','09:35',1,0,NULL),
    (9,'X','09:30','COND','PASS','09:55',0,0,'금(X)'),
    (10,'09:30','10:00','COND','PASS','10:25',1,0,NULL),
    (11,'10:00','10:30','COND','PASS','10:55',0,0,'금(X)'),
    (12,'10:10','10:40','COND','PASS','11:05',1,0,NULL),
    (13,'10:30','11:00','COND','PASS','11:25',0,0,'금(X)'),
    (14,'11:00','11:30','COND','PASS','11:55',1,0,NULL),
    (15,'11:30','12:00','COND','PASS','12:25',0,0,'금(X)'),
    (16,'12:30','13:00','COND','PASS','13:25',1,0,NULL),
    (17,'13:30','14:00','COND','PASS','14:25',0,1,'금(X), 학생회관 승차 가능'),
    (18,'13:40','14:10','COND','PASS','14:35',1,1,'학생회관 승차 가능'),
    (19,'14:30','15:00','COND','PASS','15:25',0,1,'금(X), 학생회관 승차 가능'),
    (20,'14:40','15:10','COND','PASS','15:35',1,1,'학생회관 승차 가능'),
    (21,'15:30','16:00','COND','PASS','16:25',0,1,'금(X), 학생회관 승차 가능'),
    (22,'15:40','16:10','COND','PASS','16:35',1,0,NULL),
    (23,'15:50','16:20','COND','PASS','16:45',0,0,'금(X)'),
    (24,'16:30','17:00','COND','PASS','17:25',0,0,'금(X)'),
    (25,'16:40','17:10','COND','PASS','17:35',1,0,NULL),
    (26,'16:50','17:20','COND','PASS','17:45',0,0,'금(X)'),
    (27,'17:40','18:15','COND','PASS','18:45',1,0,NULL),
    (28,'17:50','18:25','COND','PASS','18:55',0,0,'금(X)'),
    (29,'18:40','19:15','COND','PASS','19:45',1,0,NULL),
    (30,'18:50','19:25','COND','PASS','19:50',0,0,'금(X)'),
    (31,'19:30','19:55','COND','PASS','20:20',1,1,'학생회관 승차 가능'),
    (32,'20:30','20:55','COND','PASS','21:20',1,1,'학생회관 승차 가능'),
    (33,'21:20','21:45','COND','PASS','22:10',0,1,'금(X), 학생회관 승차 가능');

    BEGIN
        DECLARE done INT DEFAULT 0;
        DECLARE v_turn INT; DECLARE v_dep, v_sta, v_hi, v_yong, v_arr VARCHAR(10);
        DECLARE v_fri, v_hall TINYINT; DECLARE v_note VARCHAR(100);
        DECLARE cur CURSOR FOR SELECT * FROM tmp_ca;
        DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

        OPEN cur;
        read_loop: LOOP
            FETCH cur INTO v_turn, v_dep, v_sta, v_hi, v_yong, v_arr, v_fri, v_hall, v_note;
            IF done THEN LEAVE read_loop; END IF;

            INSERT INTO dispatch (route_id, turn_number, direction_type, mon, tue, wed, thu, fri, sat, sun, allow_student_hall, bus_count, special_note)
            VALUES (v_route_id, v_turn, IF(v_dep='X', 'TO_CAMPUS', 'ROUND_TRIP'), 1, 1, 1, 1, v_fri, 0, 0, v_hall, 1, v_note);
            SET v_disp_id = LAST_INSERT_ID();

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, IF(v_dep='X','SKIP','SCHEDULED'), IF(v_dep='X',NULL,STR_TO_DATE(v_dep,'%H:%i'))
            FROM station WHERE station_name='아산캠퍼스(출발)';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, IF(v_sta='X','SKIP','SCHEDULED'), IF(v_sta='X',NULL,STR_TO_DATE(v_sta,'%H:%i'))
            FROM station WHERE station_name='천안역(출발)';

            IF v_hi = 'COND' THEN
                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, min_offset_min, max_offset_min)
                SELECT v_disp_id, station_id, 'CONDITIONAL', 5, 10 FROM station WHERE station_name='하이렉스파건너편';
            ELSE
                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
                SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_hi,'%H:%i') FROM station WHERE station_name='하이렉스파건너편';
            END IF;

            IF v_yong = 'COND2' THEN
                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, min_offset_min, max_offset_min)
                SELECT v_disp_id, station_id, 'CONDITIONAL', 2, 5 FROM station WHERE station_name='용암마을';
            ELSE
                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status)
                SELECT v_disp_id, station_id, 'PASS_THROUGH' FROM station WHERE station_name='용암마을';
            END IF;

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_arr,'%H:%i')
            FROM station WHERE station_name='아산캠퍼스(도착)';
        END LOOP;
        CLOSE cur;
    END;

    -- [C] 천안터미널_평일 (38개 회차)
    SELECT route_id INTO v_route_id FROM route WHERE route_name = '천안터미널_평일';

    DROP TEMPORARY TABLE IF EXISTS tmp_ct;
    CREATE TEMPORARY TABLE tmp_ct (
        turn INT, t_dep VARCHAR(10), t_term VARCHAR(10), t_mc VARCHAR(10), t_arr VARCHAR(10),
        fri TINYINT, hall TINYINT, note VARCHAR(100)
    );

    INSERT INTO tmp_ct VALUES
    (1,'07:30','08:10','COND','08:50',1,0,NULL),
    (2,'X','08:15','COND','08:55',0,0,'금(X)'),
    (3,'X','08:25','COND','09:05',1,0,NULL),
    (4,'X','08:30','COND','09:10',0,0,'금(X)'),
    (5,'X','08:35','COND','09:15',1,0,NULL),
    (6,'X','08:40','COND','09:20',0,0,'금(X)'),
    (7,'X','08:45','COND','09:25',1,0,NULL),
    (8,'X','08:50','COND','09:30',0,0,'금(X)'),
    (9,'X','X','08:55','09:10',1,0,'중간노선 전용'),
    (10,'X','09:30','COND','10:00',1,0,NULL),
    (11,'09:30','10:00','COND','10:30',1,0,NULL),
    (12,'10:00','10:30','COND','11:00',0,0,'금(X)'),
    (13,'10:30','11:00','COND','11:30',1,0,NULL),
    (14,'11:00','11:30','COND','12:00',0,0,'금(X)'),
    (15,'11:30','12:00','COND','12:30',1,0,NULL),
    (16,'12:00','12:30','COND','13:00',0,0,'금(X)'),
    (17,'12:30','13:00','COND','13:30',1,0,NULL),
    (18,'13:00','13:30','COND','14:00',0,0,'금(X)'),
    (19,'13:30','14:00','COND','14:30',1,1,'학생회관 승차 가능'),
    (20,'13:50','14:20','COND','14:50',0,1,'금(X), 학생회관 승차 가능'),
    (21,'14:30','15:00','COND','15:30',0,1,'금(X), 학생회관 승차 가능'),
    (22,'14:40','15:10','COND','15:40',1,1,'학생회관 승차 가능'),
    (23,'14:50','15:20','COND','15:50',0,1,'금(X), 학생회관 승차 가능'),
    (24,'15:30','16:00','COND','16:30',0,1,'금(X), 학생회관 승차 가능'),
    (25,'15:40','16:10','COND','16:40',1,0,NULL),
    (26,'15:50','16:20','COND','16:50',0,0,'금(X)'),
    (27,'16:30','17:10','COND','17:50',0,0,'금(X)'),
    (28,'16:40','17:20','COND','18:00',1,0,NULL),
    (29,'16:50','17:30','COND','18:10',0,0,'금(X)'),
    (30,'17:30','18:10','COND','18:50',0,0,'금(X)'),
    (31,'17:40','18:20','COND','19:00',1,0,NULL),
    (32,'17:50','18:30','COND','19:10',0,0,'금(X)'),
    (33,'18:30','19:10','COND','19:50',0,0,'금(X)'),
    (34,'18:40','19:20','COND','20:00',1,0,NULL),
    (35,'18:50','19:30','COND','20:10',0,0,'금(X)'),
    (36,'19:40','20:10','COND','20:40',1,1,'학생회관 승차 가능'),
    (37,'20:40','21:10','COND','21:40',1,1,'학생회관 승차 가능'),
    (38,'21:30','22:00','COND','22:30',0,1,'금(X), 학생회관 승차 가능');

    BEGIN
        DECLARE done INT DEFAULT 0;
        DECLARE v_turn INT; DECLARE v_dep, v_term, v_mc, v_arr VARCHAR(10);
        DECLARE v_fri, v_hall TINYINT; DECLARE v_note VARCHAR(100);
        DECLARE cur CURSOR FOR SELECT * FROM tmp_ct;
        DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

        OPEN cur;
        read_loop: LOOP
            FETCH cur INTO v_turn, v_dep, v_term, v_mc, v_arr, v_fri, v_hall, v_note;
            IF done THEN LEAVE read_loop; END IF;

            INSERT INTO dispatch (route_id, turn_number, direction_type, mon, tue, wed, thu, fri, sat, sun, allow_student_hall, bus_count, special_note)
            VALUES (v_route_id, v_turn, IF(v_dep='X', 'TO_CAMPUS', 'ROUND_TRIP'), 1, 1, 1, 1, v_fri, 0, 0, v_hall, 1, v_note);
            SET v_disp_id = LAST_INSERT_ID();

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, IF(v_dep='X','SKIP','SCHEDULED'), IF(v_dep='X',NULL,STR_TO_DATE(v_dep,'%H:%i'))
            FROM station WHERE station_name='아산캠퍼스(출발)';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, IF(v_term='X','SKIP','SCHEDULED'), IF(v_term='X',NULL,STR_TO_DATE(v_term,'%H:%i'))
            FROM station WHERE station_name='천안터미널';

            IF v_mc = 'COND' THEN
                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, min_offset_min, max_offset_min)
                SELECT v_disp_id, station_id, 'CONDITIONAL', 5, 20 FROM station WHERE station_name='두정동(대전한방병원 옆) 맥도날드';

                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status)
                SELECT v_disp_id, station_id, 'PASS_THROUGH' FROM station WHERE station_name IN ('홈마트 에브리데이', '서울대정병원');
            ELSE
                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
                SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_mc,'%H:%i') FROM station WHERE station_name='두정동(대전한방병원 옆) 맥도날드';

                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, min_offset_min, max_offset_min)
                SELECT v_disp_id, station_id, 'CONDITIONAL', 5, 10 FROM station WHERE station_name='홈마트 에브리데이';

                INSERT INTO timetable_detail (dispatch_id, station_id, stop_status)
                SELECT v_disp_id, station_id, 'PASS_THROUGH' FROM station WHERE station_name='서울대정병원';
            END IF;

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_arr,'%H:%i')
            FROM station WHERE station_name='아산캠퍼스(도착)';
        END LOOP;
        CLOSE cur;
    END;

    -- [D] 온양온천역_평일 (7개 회차)
    SELECT route_id INTO v_route_id FROM route WHERE route_name = '온양온천역_평일';

    DROP TEMPORARY TABLE IF EXISTS tmp_oy;
    CREATE TEMPORARY TABLE tmp_oy (
        turn INT, t_dep VARCHAR(10), t_jueun VARCHAR(10), t_oy VARCHAR(10), t_asan VARCHAR(10), t_arr VARCHAR(10),
        fri TINYINT, hall TINYINT, note VARCHAR(100)
    );

    INSERT INTO tmp_oy VALUES
    (1,'X','08:00','08:10','08:15','08:40',1,0,NULL),
    (2,'X','X','08:45','08:50','09:15',0,0,'금(X)'),
    (3,'X','08:40','08:50','08:55','09:20',1,0,NULL),
    (4,'10:25','PASS','10:55','11:00','11:20',1,0,NULL),
    (5,'15:30','PASS','16:00','16:05','16:25',1,1,'학생회관 승차 가능'),
    (6,'17:30','PASS','18:00','18:05','18:25',0,0,'금(X)'),
    (7,'18:30','PASS','19:00','19:05','19:25',1,0,NULL);

    BEGIN
        DECLARE done INT DEFAULT 0;
        DECLARE v_turn INT; DECLARE v_dep, v_jueun, v_oy, v_asan, v_arr VARCHAR(10);
        DECLARE v_fri, v_hall TINYINT; DECLARE v_note VARCHAR(100);
        DECLARE cur CURSOR FOR SELECT * FROM tmp_oy;
        DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

        OPEN cur;
        read_loop: LOOP
            FETCH cur INTO v_turn, v_dep, v_jueun, v_oy, v_asan, v_arr, v_fri, v_hall, v_note;
            IF done THEN LEAVE read_loop; END IF;

            INSERT INTO dispatch (route_id, turn_number, direction_type, mon, tue, wed, thu, fri, sat, sun, allow_student_hall, bus_count, special_note)
            VALUES (v_route_id, v_turn, IF(v_dep='X', 'TO_CAMPUS', 'ROUND_TRIP'), 1, 1, 1, 1, v_fri, 0, 0, v_hall, 1, v_note);
            SET v_disp_id = LAST_INSERT_ID();

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, IF(v_dep='X','SKIP','SCHEDULED'), IF(v_dep='X',NULL,STR_TO_DATE(v_dep,'%H:%i'))
            FROM station WHERE station_name='아산캠퍼스(출발)';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id,
                   CASE WHEN v_jueun='X' THEN 'SKIP' WHEN v_jueun='PASS' THEN 'PASS_THROUGH' ELSE 'SCHEDULED' END,
                   CASE WHEN v_jueun IN ('X','PASS') THEN NULL ELSE STR_TO_DATE(v_jueun,'%H:%i') END
            FROM station WHERE station_name='주은아파트 버스정류장';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_oy,'%H:%i') FROM station WHERE station_name='온양온천역';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_asan,'%H:%i') FROM station WHERE station_name='아산터미널';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status)
            SELECT v_disp_id, station_id, 'PASS_THROUGH' FROM station WHERE station_name='권곡초 버스정류장';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_arr,'%H:%i') FROM station WHERE station_name='아산캠퍼스(도착)';
        END LOOP;
        CLOSE cur;
    END;

    -- [E] 휴일(토요일 / 일요일) 전체 노선 시간표 (28개 회차)
    DROP TEMPORARY TABLE IF EXISTS tmp_wk;
    CREATE TEMPORARY TABLE tmp_wk (
        rname VARCHAR(50), mid_station VARCHAR(50), turn INT,
        t_dep VARCHAR(10), t_mid VARCHAR(10), t_arr VARCHAR(10), is_sat TINYINT
    );

    INSERT INTO tmp_wk VALUES
    ('천안아산역_토요일','천안아산역(출발)',1,'08:00','08:20','08:35',1),
    ('천안아산역_토요일','천안아산역(출발)',2,'12:00','12:20','12:35',1),
    ('천안아산역_토요일','천안아산역(출발)',3,'16:10','16:30','16:45',1),
    ('천안아산역_토요일','천안아산역(출발)',4,'18:20','18:40','18:55',1),

    ('천안역_토요일','천안역(출발)',1,'08:00','08:30','09:00',1),
    ('천안역_토요일','천안역(출발)',2,'12:00','12:30','13:00',1),
    ('천안역_토요일','천안역(출발)',3,'16:00','16:30','17:00',1),
    ('천안역_토요일','천안역(출발)',4,'18:10','18:40','19:10',1),

    ('천안터미널_토요일','천안터미널',1,'08:00','08:30','09:00',1),
    ('천안터미널_토요일','천안터미널',2,'12:00','12:30','13:00',1),
    ('천안터미널_토요일','천안터미널',3,'16:00','16:30','17:00',1),
    ('천안터미널_토요일','천안터미널',4,'18:00','18:30','19:00',1),

    ('천안아산역_일요일','천안아산역(출발)',1,'09:00','09:20','09:35',0),
    ('천안아산역_일요일','천안아산역(출발)',2,'12:00','12:20','12:35',0),
    ('천안아산역_일요일','천안아산역(출발)',3,'16:10','16:30','16:45',0),
    ('천안아산역_일요일','천안아산역(출발)',4,'18:20','18:40','18:55',0),
    ('천안아산역_일요일','천안아산역(출발)',5,'19:10','19:30','19:45',0),
    ('천안아산역_일요일','천안아산역(출발)',6,'20:00','20:20','20:35',0),

    ('천안역_일요일','천안역(출발)',1,'09:00','09:30','10:00',0),
    ('천안역_일요일','천안역(출발)',2,'12:00','12:30','13:00',0),
    ('천안역_일요일','천안역(출발)',3,'16:00','16:30','17:00',0),
    ('천안역_일요일','천안역(출발)',4,'18:10','18:40','19:10',0),
    ('천안역_일요일','천안역(출발)',5,'19:00','19:30','20:00',0),

    ('천안터미널_일요일','천안터미널',1,'09:00','09:30','10:00',0),
    ('천안터미널_일요일','천안터미널',2,'12:00','12:30','13:00',0),
    ('천안터미널_일요일','천안터미널',3,'16:00','16:30','17:00',0),
    ('천안터미널_일요일','천안터미널',4,'18:00','18:30','19:00',0),
    ('천안터미널_일요일','천안터미널',5,'19:30','20:00','20:30',0);

    BEGIN
        DECLARE done INT DEFAULT 0;
        DECLARE v_rname, v_mid_st VARCHAR(50);
        DECLARE v_turn INT; DECLARE v_dep, v_mid, v_arr VARCHAR(10);
        DECLARE v_issat TINYINT;
        DECLARE cur CURSOR FOR SELECT * FROM tmp_wk;
        DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

        OPEN cur;
        read_loop: LOOP
            FETCH cur INTO v_rname, v_mid_st, v_turn, v_dep, v_mid, v_arr, v_issat;
            IF done THEN LEAVE read_loop; END IF;

            SELECT route_id INTO v_route_id FROM route WHERE route_name = v_rname;

            INSERT INTO dispatch (route_id, turn_number, direction_type, mon, tue, wed, thu, fri, sat, sun, allow_student_hall, bus_count)
            VALUES (v_route_id, v_turn, 'ROUND_TRIP', 0, 0, 0, 0, 0, v_issat, IF(v_issat=1,0,1), 0, 1);
            SET v_disp_id = LAST_INSERT_ID();

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_dep,'%H:%i') FROM station WHERE station_name='아산캠퍼스(출발)';

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_mid,'%H:%i') FROM station WHERE station_name=v_mid_st;

            INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time)
            SELECT v_disp_id, station_id, 'SCHEDULED', STR_TO_DATE(v_arr,'%H:%i') FROM station WHERE station_name='아산캠퍼스(도착)';
        END LOOP;
        CLOSE cur;
    END;

    DROP TEMPORARY TABLE IF EXISTS tmp_caa;
    DROP TEMPORARY TABLE IF EXISTS tmp_ca;
    DROP TEMPORARY TABLE IF EXISTS tmp_ct;
    DROP TEMPORARY TABLE IF EXISTS tmp_oy;
    DROP TEMPORARY TABLE IF EXISTS tmp_wk;
END$$

DELIMITER ;

CALL sp_load_all_timetables();
DROP PROCEDURE IF EXISTS sp_load_all_timetables;


-- =========================================================================
-- 5. 초기 배차-기사/차량 매핑 샘플 데이터
-- =========================================================================

INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq, active_days)
SELECT d.dispatch_id, b.bus_id, b.driver_id, 1, 'MON,TUE,WED,THU,FRI'
FROM dispatch d
JOIN route r ON d.route_id = r.route_id
JOIN bus b ON b.driver_id = CASE
    WHEN r.route_name = '천안아산역_평일' AND d.turn_number = 1 THEN 'drv01'
    WHEN r.route_name = '천안아산역_평일' AND d.turn_number = 4 THEN 'drv02'
    WHEN r.route_name = '천안아산역_평일' AND d.turn_number = 7 THEN 'drv03'
    WHEN r.route_name = '천안역_평일' AND d.turn_number = 1 THEN 'drv04'
    WHEN r.route_name = '천안역_평일' AND d.turn_number = 5 THEN 'drv05'
    WHEN r.route_name = '천안터미널_평일' AND d.turn_number = 1 THEN 'drv06'
    WHEN r.route_name = '천안터미널_평일' AND d.turn_number = 9 THEN 'drv07'
    WHEN r.route_name = '온양온천역_평일' AND d.turn_number = 1 THEN 'drv08'
END;

INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq, active_days)
SELECT d.dispatch_id, b.bus_id, b.driver_id, 2, 'MON,TUE'
FROM dispatch d
JOIN route r ON d.route_id = r.route_id
JOIN bus b ON b.driver_id = 'drv09'
WHERE r.route_name = '천안아산역_평일' AND d.turn_number = 4;

INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq, active_days)
SELECT d.dispatch_id, b.bus_id, b.driver_id, 2, 'MON,TUE,WED,THU'
FROM dispatch d
JOIN route r ON d.route_id = r.route_id
JOIN bus b ON b.driver_id = 'drv10'
WHERE r.route_name = '천안아산역_평일' AND d.turn_number = 7;

-- 나머지 모든 회차의 기본 담당 기사 (140건)
-- 같은 요일 그룹(평일/토/일) 안에서 한 기사의 운행 시간이 겹치지 않도록(회차 사이 10분 여유) 미리 계산한 배정표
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
    SELECT '천안아산역_평일', 9, 1, 'drv02', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 10, 1, 'drv01', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 11, 1, 'drv17', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 12, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 13, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 14, 1, 'drv02', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 15, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 16, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 17, 1, 'drv02', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 18, 1, 'drv03', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 19, 1, 'drv02', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 20, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 21, 1, 'drv02', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 22, 1, 'drv03', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 23, 1, 'drv01', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 24, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 25, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 26, 1, 'drv01', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 27, 1, 'drv03', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 28, 1, 'drv02', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안아산역_평일', 29, 1, 'drv17', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안아산역_평일', 30, 1, 'drv02', 'MON,TUE,WED,THU' UNION ALL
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
    SELECT '천안역_평일', 4, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 6, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 7, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 8, 1, 'drv11', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 9, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 10, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 11, 1, 'drv11', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 12, 1, 'drv21', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 13, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 14, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 15, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 16, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 17, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 18, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 19, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 20, 1, 'drv21', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 21, 1, 'drv08', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 22, 1, 'drv06', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 23, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 24, 1, 'drv11', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 25, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 26, 1, 'drv06', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 27, 1, 'drv11', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 28, 1, 'drv08', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 29, 1, 'drv06', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 30, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안역_평일', 31, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 32, 1, 'drv08', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안역_평일', 33, 1, 'drv21', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 2, 1, 'drv11', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 3, 1, 'drv12', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 4, 1, 'drv14', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 5, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 6, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 7, 1, 'drv22', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 8, 1, 'drv23', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 10, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 11, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 12, 1, 'drv23', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 13, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 14, 1, 'drv15', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 15, 1, 'drv23', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 16, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 17, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 18, 1, 'drv23', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 19, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 20, 1, 'drv15', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 21, 1, 'drv23', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 22, 1, 'drv19', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 23, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 24, 1, 'drv15', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 25, 1, 'drv23', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 26, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 27, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 28, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 29, 1, 'drv23', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 30, 1, 'drv19', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 31, 1, 'drv14', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 32, 1, 'drv12', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 33, 1, 'drv23', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 34, 1, 'drv15', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 35, 1, 'drv22', 'MON,TUE,WED,THU' UNION ALL
    SELECT '천안터미널_평일', 36, 1, 'drv12', 'MON,TUE,WED,THU,FRI' UNION ALL
    SELECT '천안터미널_평일', 37, 1, 'drv22', 'MON,TUE,WED,THU,FRI' UNION ALL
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
JOIN bus b ON b.driver_id = v.drv;


-- =========================================================================
-- 6. 2026-2학기 공휴일/학사일정 예외, 게시판 및 공지 샘플 데이터
-- =========================================================================

INSERT INTO calendar_exception (exception_date, operation_type, reason) VALUES
('2026-09-24', 'NO_SERVICE', '추석연휴 셔틀버스 운행 없음'),
('2026-09-25', 'NO_SERVICE', '추석연휴 셔틀버스 운행 없음'),
('2026-09-26', 'NO_SERVICE', '추석연휴 셔틀버스 운행 없음'),
('2026-10-03', 'NO_SERVICE', '개천절 연휴 셔틀버스 운행 없음'),
('2026-10-04', 'NO_SERVICE', '개천절 연휴 셔틀버스 운행 없음'),
('2026-10-05', 'AS_SUNDAY', '개천절 대체휴일 (일요일 시간표로 운행)'),
('2026-10-09', 'NO_SERVICE', '한글날 셔틀버스 운행 없음'),
('2026-10-28', 'NO_SERVICE', '개교기념일 셔틀버스 운행 없음');

INSERT INTO board_post (category, title, content, author_name, author_role) VALUES
('INQUIRY', '천안터미널 등교 시간표 문의', '08:30 천안터미널 출발 차량 두정동 맥도날드 경유 예정 시각이 궁금합니다.', '학생A', 'STUDENT'),
('LOST_ITEM', '분실물 습득 안내 (검정색 무선이어폰)', '천안아산역 1회차 하교 차량 뒷좌석에서 습득하여 행정실에 보관 중입니다.', '김철수', 'DRIVER');

INSERT INTO notice (title, content, is_scheduled, scheduled_time, is_sent, is_pinned) VALUES
('2026-2학기 셔틀버스 정상 운행 안내', '학생회관 승강장은 평일 13:30~15:30 및 19:30~막차 시간에만 정차합니다.', 0, NULL, 1, 1);

SELECT route_name, to_campus_path, from_campus_path FROM route;