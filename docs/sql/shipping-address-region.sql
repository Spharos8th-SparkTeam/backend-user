-- 이미 shipping_address가 있는 스키마에 지역 컬럼만 맞춘다.
-- Workbench에서는 대상 스키마를 선택한 뒤 이 파일 전체를 실행한다.
-- mysql 클라이언트는 데이터베이스 이름으로 스키마를 지정한다.
-- USE와 CREATE DATABASE는 없다. 선택한 스키마만 바꾼다.
-- member, 소셜, 정산 테이블은 바꾸지 않는다.
-- address_detail을 NULL 허용으로 바꾼다.
-- city, admin_area, country가 없을 때만 추가한다.
-- 배송지 행이 있으면 도시나 국가를 채우지 않고, NOT NULL 추가 전에 신호만 내고 끝낸다.
-- member-init.sql은 다시 실행하지 않는다.
-- 워크플로는 이 파일을 실행하지 않는다.

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS apply_shipping_address_region;

DELIMITER $$

CREATE PROCEDURE apply_shipping_address_region()
BEGIN
    DECLARE address_table INT DEFAULT 0;
    DECLARE row_count BIGINT DEFAULT 0;
    DECLARE has_city INT DEFAULT 0;
    DECLARE has_admin_area INT DEFAULT 0;
    DECLARE has_country INT DEFAULT 0;
    DECLARE detail_nullable VARCHAR(3) DEFAULT NULL;

    IF DATABASE() IS NULL THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = '스키마를 선택한 뒤 실행한다';
    END IF;

    SELECT COUNT(*)
      INTO address_table
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name = 'shipping_address';

    IF address_table = 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'shipping_address가 없습니다';
    END IF;

    SELECT COUNT(*)
      INTO has_city
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'shipping_address'
       AND column_name = 'city';

    SELECT COUNT(*)
      INTO has_admin_area
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'shipping_address'
       AND column_name = 'admin_area';

    SELECT COUNT(*)
      INTO has_country
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'shipping_address'
       AND column_name = 'country';

    SELECT COUNT(*)
      INTO row_count
      FROM shipping_address;

    IF row_count > 0 AND (has_city = 0 OR has_admin_area = 0 OR has_country = 0) THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = '배송지 행이 있어 city, admin_area, country NOT NULL을 추가할 수 없습니다';
    END IF;

    SELECT is_nullable
      INTO detail_nullable
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'shipping_address'
       AND column_name = 'address_detail';

    IF detail_nullable = 'NO' THEN
        ALTER TABLE shipping_address
            MODIFY address_detail VARCHAR(150) NULL;
    END IF;

    IF has_city = 0 THEN
        ALTER TABLE shipping_address
            ADD COLUMN city VARCHAR(100) NOT NULL AFTER address_detail;
    END IF;

    IF has_admin_area = 0 THEN
        ALTER TABLE shipping_address
            ADD COLUMN admin_area VARCHAR(50) NOT NULL AFTER city;
    END IF;

    IF has_country = 0 THEN
        ALTER TABLE shipping_address
            ADD COLUMN country CHAR(2) NOT NULL AFTER postcode;
    END IF;
END$$

DELIMITER ;

CALL apply_shipping_address_region();

DROP PROCEDURE IF EXISTS apply_shipping_address_region;
