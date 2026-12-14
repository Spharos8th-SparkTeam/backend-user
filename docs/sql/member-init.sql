-- 베이스 테이블이 0개인 스키마에 최초 한 번만 적용한다.
-- Workbench에서는 대상 스키마를 선택한 뒤 이 파일 전체를 실행한다.
-- mysql 클라이언트는 데이터베이스 이름으로 스키마를 지정한다.
-- USE 와 CREATE DATABASE 는 없다. 선택한 스키마만 바꾼다.
-- 스키마 이름이 user여도 베이스 테이블이 0개면 적용한다. 빈 Prod user가 이 경우다.
-- 베이스 테이블이 하나라도 있으면 프로시저가 멈추고 테이블을 만들지 않는다. 이미 테이블이 있는 Dev user가 이 경우다.
-- Dev user에는 이 파일과 member-social-account.sql을 다시 실행하지 않는다.
-- 그 Dev 스키마의 배송지 컬럼은 shipping-address-region.sql, Stripe 테이블은 member-stripe-account.sql,
-- 로그인 세션은 member-login-session.sql이다.
-- 빈 스키마에는 회원, 소셜, 배송지, member_stripe_account, member_payout_account,
-- member_login_session, member_login_session_token과 약관 4건을 만든다.
-- member_query, 더미 회원, 더미 배송지, Stripe 연결 ID는 넣지 않는다.

SET NAMES utf8mb4;

DELIMITER $$

CREATE PROCEDURE apply_member_init()
BEGIN
    DECLARE base_table_count INT DEFAULT 0;

    IF DATABASE() IS NULL THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = '회원 스키마를 선택한 뒤 실행한다';
    END IF;

    SELECT COUNT(*)
      INTO base_table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_type = 'BASE TABLE';

    -- 스키마 이름은 보지 않는다. 베이스 테이블이 있으면 빈 Prod user와 달리 멈춘다.
    IF base_table_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = '테이블이 있는 스키마에는 초기 SQL을 적용하지 않는다';
    END IF;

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

    CREATE TABLE member_social_account (
      id BIGINT NOT NULL AUTO_INCREMENT,
      member_uuid CHAR(36) NOT NULL,
      provider VARCHAR(20) NOT NULL,
      provider_user_id VARCHAR(255) NOT NULL,
      created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
      PRIMARY KEY (id),
      UNIQUE KEY uk_social_provider_user (provider, provider_user_id),
      KEY ix_social_member (member_uuid),
      CONSTRAINT ck_social_provider CHECK (provider IN ('LINE', 'GOOGLE', 'X', 'APPLE'))
    ) COMMENT='소셜 식별자. 한 회원이 여러 공급자를 가질 수 있다';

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
      CONSTRAINT ck_challenge_purpose CHECK (purpose IN ('SIGNUP', 'SOCIAL_SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW'))
    ) COMMENT='인증번호. 회원 행이 생기기 전에도 쓰이며 member_uuid 만 담는다';

    CREATE TABLE email_verification_limit (
      id BIGINT NOT NULL AUTO_INCREMENT,
      email VARCHAR(254) NOT NULL,
      purpose VARCHAR(32) NOT NULL,
      failed_attempt_count INT NOT NULL DEFAULT 0,
      locked_until DATETIME(6) NULL,
      PRIMARY KEY (id),
      UNIQUE KEY uk_email_verification_limit (email, purpose),
      CONSTRAINT ck_email_verification_limit_purpose CHECK (
        purpose IN ('SIGNUP', 'SOCIAL_SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW')
      ),
      CONSTRAINT ck_email_verification_limit_count CHECK (failed_attempt_count >= 0)
    ) COMMENT='이메일·용도별 인증번호 실패 횟수. 재발송으로는 초기화하지 않는다';

    CREATE TABLE shipping_address (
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

    CREATE TABLE member_login_session (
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

    CREATE TABLE member_login_session_token (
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

    INSERT INTO terms_document (
      terms_uuid, terms_code, version_label, title, content_url, required_flag, effective_at
    ) VALUES
      ('a1000001-0000-4000-8000-000000000001', 'SERVICE', '2026-01', '서비스 이용약관', 'https://cdn.respark.local/terms/service-2026-01.html', 1, '2026-01-01 00:00:00.000000'),
      ('a1000001-0000-4000-8000-000000000002', 'PRIVACY', '2026-01', '개인정보 수집 및 이용', 'https://cdn.respark.local/terms/privacy-2026-01.html', 1, '2026-01-01 00:00:00.000000'),
      ('a1000001-0000-4000-8000-000000000003', 'PAYMENT', '2026-01', '안전결제 이용약관', 'https://cdn.respark.local/terms/payment-2026-01.html', 1, '2026-01-01 00:00:00.000000'),
      ('a1000001-0000-4000-8000-000000000004', 'MARKETING', '2026-01', '마케팅 목적 개인정보 수집 및 이용', 'https://cdn.respark.local/terms/marketing-2026-01.html', 0, '2026-01-01 00:00:00.000000');
END$$

DELIMITER ;

CALL apply_member_init();

DROP PROCEDURE IF EXISTS apply_member_init;
