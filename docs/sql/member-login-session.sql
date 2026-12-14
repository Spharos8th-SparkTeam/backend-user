-- 이미 회원 테이블이 있는 스키마에 로그인 세션 테이블만 추가한다.
-- MemberLoginSession, MemberLoginSessionToken이 있는 앱은 ddl-auto: validate라서
-- 두 테이블이 없으면 기동하지 못한다.
-- 순서: 기존 DB에서 이 파일만 적용한다. 그 다음 앱을 배포한다.
-- 테이블이 있는 DB에 member-init.sql을 다시 적용하지 않는다.
-- 공유 Dev·Prod에는 이 파일을 자동 실행하지 않는다. 워크플로도 실행하지 않는다.
-- 리프레시 토큰 원문은 저장하지 않는다. token_hash는 SHA-256 hex다.
-- 세션 절대 만료는 로그인 시각부터 두고, 갱신 SQL은 그 시각을 바꾸지 않는다.
-- FK는 만들지 않는다. 회원은 member_uuid, 세션은 session_uuid로만 가리킨다.
-- USE와 CREATE DATABASE는 없다. 선택한 스키마만 바꾼다.
-- 같은 이름의 테이블이 있으면 이 문장은 그 테이블을 바꾸지 않는다.
-- 회원, 자격 증명, 소셜, 약관, 배송지, 정산 테이블은 바꾸지 않는다.

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS member_login_session (
  id BIGINT NOT NULL AUTO_INCREMENT,
  session_uuid CHAR(36) NOT NULL,
  member_uuid CHAR(36) NOT NULL,
  absolute_expires_at DATETIME(6) NOT NULL,
  revoked_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_login_session_uuid (session_uuid),
  KEY ix_login_session_member (member_uuid, revoked_at)
) COMMENT='로그인 세션. 절대 만료는 로그인 시점부터이고 갱신해도 늘지 않는다';

CREATE TABLE IF NOT EXISTS member_login_session_token (
  id BIGINT NOT NULL AUTO_INCREMENT,
  token_hash CHAR(64) NOT NULL,
  session_uuid CHAR(36) NOT NULL,
  consumed_at DATETIME(6) NULL,
  current_marker CHAR(36)
    GENERATED ALWAYS AS (CASE WHEN consumed_at IS NULL THEN session_uuid ELSE NULL END) STORED,
  PRIMARY KEY (id),
  UNIQUE KEY uk_login_session_token_hash (token_hash),
  UNIQUE KEY uk_login_session_one_current (current_marker),
  KEY ix_login_session_token_session (session_uuid)
) COMMENT='리프레시 토큰 SHA-256. 원문은 저장하지 않는다. 세션당 현재 토큰은 하나';
