-- #13의 member-init.sql로 이미 초기화한 로컬 스키마에 shipping_address만 추가한다.
-- Workbench에서는 대상 스키마를 선택한 뒤 이 파일 전체를 실행한다.
-- mysql 클라이언트는 데이터베이스 이름으로 스키마를 지정한다.
-- USE와 CREATE DATABASE는 없다. 선택한 스키마만 바꾼다.
-- 회원 행과 약관 행은 넣거나 고치지 않는다.
-- member-init.sql은 다시 실행하지 않는다.
-- 같은 이름의 테이블이 있으면 이 문장은 그 테이블을 바꾸지 않는다.
-- 이미 있는 shipping_address의 지역 컬럼은 docs/sql/shipping-address-region.sql이 맞춘다.
-- 공유 Dev·Prod의 user 스키마에는 실행하지 않는다.

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS shipping_address (
  id BIGINT NOT NULL AUTO_INCREMENT,
  address_uuid CHAR(36) NOT NULL,
  member_uuid CHAR(36) NOT NULL,
  recipient_name VARCHAR(100) NOT NULL,
  phone_number VARCHAR(30) NOT NULL,
  address_line VARCHAR(255) NOT NULL,
  address_detail VARCHAR(150) NULL,
  city VARCHAR(100) NOT NULL,
  admin_area VARCHAR(50) NOT NULL,
  postcode VARCHAR(20) NOT NULL,
  country CHAR(2) NOT NULL,
  is_default TINYINT(1) NOT NULL DEFAULT 0,
  deleted_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  default_marker CHAR(36)
    GENERATED ALWAYS AS (CASE WHEN is_default = 1 AND deleted_at IS NULL THEN member_uuid ELSE NULL END) STORED,
  PRIMARY KEY (id),
  UNIQUE KEY uk_address_uuid (address_uuid),
  UNIQUE KEY uk_address_one_default (default_marker),
  KEY ix_address_member (member_uuid, deleted_at)
) COMMENT='회원 배송지. 기본 배송지는 회원당 하나이며 삭제를 막는다';
