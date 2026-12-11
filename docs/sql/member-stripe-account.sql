-- 이미 회원 테이블이 있는 스키마에 Stripe 매핑과 계좌 요약만 추가한다.
-- MemberStripeAccount, MemberPayoutAccount가 있는 앱은 ddl-auto: validate라서
-- 두 테이블이 없으면 기동하지 못한다.
-- 순서: 기존 DB 복사본에서 이 파일만 검증한다. 대상 DB에 이 파일을 적용한다. 그 다음 앱을 배포한다.
-- 테이블이 있는 DB에 member-init.sql을 다시 적용하지 않는다.
-- 공유 Dev·Prod에는 이 파일을 자동 실행하지 않는다. 워크플로도 실행하지 않는다.
-- member_stripe_account는 회원 UUID와 Stripe Connected Account ID의 1:1 매핑이다.
-- member_payout_account는 구별·선택·전달용 요약이다.
-- 전체 계좌번호와 암호문 컬럼은 두지 않는다. cipher payout_account 테이블을 만들지 않는다.
-- 계좌번호, 비밀키, 계정 ID 값은 이 파일에 넣지 않는다.
-- USE와 CREATE DATABASE는 없다. 선택한 스키마만 바꾼다.
-- 같은 이름의 테이블이 있으면 이 문장은 그 테이블을 바꾸지 않는다.

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS member_stripe_account (
  id BIGINT NOT NULL AUTO_INCREMENT,
  member_uuid CHAR(36) NOT NULL,
  stripe_account_id VARCHAR(255) NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_stripe_member (member_uuid),
  UNIQUE KEY uk_member_stripe_account (stripe_account_id)
) COMMENT='회원 UUID와 Stripe Connected Account 매핑. 회원당 하나';

CREATE TABLE IF NOT EXISTS member_payout_account (
  id BIGINT NOT NULL AUTO_INCREMENT,
  account_uuid CHAR(36) NOT NULL,
  member_uuid CHAR(36) NOT NULL,
  stripe_account_id VARCHAR(255) NOT NULL,
  external_account_id VARCHAR(255) NULL,
  holder_name VARCHAR(100) NULL,
  bank_name VARCHAR(100) NULL,
  bank_code VARCHAR(20) NULL,
  last4 VARCHAR(4) NULL,
  verification_status VARCHAR(20) NOT NULL,
  is_default TINYINT(1) NOT NULL DEFAULT 0,
  deleted_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  default_marker CHAR(36)
    GENERATED ALWAYS AS (CASE WHEN is_default = 1 AND deleted_at IS NULL THEN member_uuid ELSE NULL END) STORED,
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_payout_account_uuid (account_uuid),
  UNIQUE KEY uk_member_payout_external_account (external_account_id),
  UNIQUE KEY uk_member_payout_one_default (default_marker),
  KEY ix_member_payout_member (member_uuid, deleted_at)
) COMMENT='Stripe 계좌 요약. ba_ 하나당 한 행. 전체 계좌번호는 저장하지 않는다';
