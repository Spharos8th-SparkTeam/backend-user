-- 빈 회원 DB에서 가입에 필요한 테이블. JDBC URL의 스키마에만 적용한다.
-- CREATE DATABASE, USE, member_query, 더미 회원은 넣지 않는다.

SET NAMES utf8mb4;

CREATE TABLE member (
  id BIGINT NOT NULL AUTO_INCREMENT,
  member_uuid CHAR(36) NOT NULL,
  email VARCHAR(254) NOT NULL,
  nickname VARCHAR(30) NOT NULL,
  profile_image_key VARCHAR(255) NULL,
  preferred_language VARCHAR(8) NOT NULL DEFAULT 'ko',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  email_verified_at DATETIME(6) NULL,
  suspended_until DATETIME(6) NULL,
  withdrawn_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_uuid (member_uuid),
  UNIQUE KEY uk_member_email (email),
  UNIQUE KEY uk_member_nickname (nickname),
  KEY ix_member_status (status, created_at),
  CONSTRAINT ck_member_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'WITHDRAWN')),
  CONSTRAINT ck_member_language CHECK (preferred_language IN ('ko', 'en', 'ja', 'zh-CN', 'zh-TW'))
) COMMENT='구매자이자 판매자인 회원 원장';

CREATE TABLE member_credential (
  member_uuid CHAR(36) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  password_changed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (member_uuid)
) COMMENT='이메일 가입 비밀번호. 소셜 전용 회원은 행이 없다';

CREATE TABLE terms_document (
  id BIGINT NOT NULL AUTO_INCREMENT,
  terms_uuid CHAR(36) NOT NULL,
  terms_code VARCHAR(40) NOT NULL,
  version_label VARCHAR(40) NOT NULL,
  title VARCHAR(200) NOT NULL,
  content_url VARCHAR(500) NOT NULL,
  required_flag TINYINT(1) NOT NULL DEFAULT 1,
  effective_at DATETIME(6) NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_terms_uuid (terms_uuid),
  UNIQUE KEY uk_terms_code_version (terms_code, version_label)
) COMMENT='약관 기준정보. 본문은 HTML 파일이고 여기에는 주소만 둔다';

CREATE TABLE member_terms_agreement (
  id BIGINT NOT NULL AUTO_INCREMENT,
  member_uuid CHAR(36) NOT NULL,
  terms_uuid CHAR(36) NOT NULL,
  terms_version VARCHAR(40) NOT NULL,
  agreed TINYINT(1) NOT NULL,
  agreed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_agreement_once (member_uuid, terms_uuid),
  KEY ix_agreement_terms (terms_uuid)
) COMMENT='회원가입과 마케팅 수신 동의 기록';

CREATE TABLE email_challenge (
  id BIGINT NOT NULL AUTO_INCREMENT,
  email VARCHAR(254) NOT NULL,
  purpose VARCHAR(32) NOT NULL,
  code_hash VARCHAR(100) NOT NULL,
  member_uuid CHAR(36) NULL,
  expires_at DATETIME(6) NOT NULL,
  consumed_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY ix_challenge_email (email, purpose, expires_at),
  KEY ix_challenge_member (member_uuid),
  CONSTRAINT ck_challenge_purpose CHECK (purpose IN ('SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW'))
) COMMENT='인증번호. 회원 행이 생기기 전에도 쓰이며 member_uuid 만 담는다';
