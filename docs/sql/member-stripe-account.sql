-- 이미 회원 테이블이 있는 스키마에 member_stripe_account만 추가한다.
-- MemberStripeAccount가 있는 앱은 ddl-auto: validate라서 이 테이블이 없으면 기동하지 못한다.
-- 순서: 기존 DB 복사본에서 이 파일만 검증한다. 대상 DB에 이 파일을 적용한다. 그 다음 앱을 배포한다.
-- 테이블이 있는 DB에 member-init.sql을 다시 적용하지 않는다.
-- 회원 UUID와 Stripe Connected Account ID만 저장한다.
-- 계좌번호, 비밀키, 계정 ID 값은 이 파일에 넣지 않는다.
-- 회원당 계정 하나이고, 같은 계정 ID도 한 회원만 가진다.
-- payout_account, member-init.sql, ReSpark.sql, member-schema.sql은 바꾸지 않고 실행하지 않는다.
-- USE와 CREATE DATABASE는 없다. 선택한 스키마만 바꾼다.
-- 공유 Dev 테스트 회원의 매핑 행은 이 파일에 넣지 않는다. 테이블을 만든 뒤 별도로 준비한다.
-- scripts/link-stripe-account.ps1은 격리 DB member_stripe만 갱신한다.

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
