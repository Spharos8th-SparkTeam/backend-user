-- 테이블이 이미 있는 로컬 회원 스키마에 member_social_account 만 추가한다.
-- 빈 스키마는 docs/sql/member-init.sql 을 쓴다. 이 파일로 스키마 전체를 만들지 않는다.
-- 이메일 용도 CHECK는 테이블마다 ALTER 한 번이다. 있으면 DROP+ADD, 없으면 ADD만 한다.
-- 이미 적용된 공유 Dev는 재실행이 필요 없다. 미적용이거나 제약이 깨진 환경용 패치다.
-- 회원 행은 바꾸지 않는다. USE 와 CREATE DATABASE 는 없다.

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS apply_member_social_account;

DELIMITER $$

CREATE PROCEDURE apply_member_social_account()
BEGIN
    IF DATABASE() IS NULL THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = '회원 스키마를 선택한 뒤 실행한다';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM information_schema.tables
         WHERE table_schema = DATABASE()
           AND table_name = 'member'
    ) THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'member 테이블이 있는 기존 스키마에만 실행한다';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM information_schema.tables
         WHERE table_schema = DATABASE()
           AND table_name = 'member_social_account'
    ) THEN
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
    END IF;

    IF EXISTS (
        SELECT 1
          FROM information_schema.table_constraints
         WHERE table_schema = DATABASE()
           AND table_name = 'email_challenge'
           AND constraint_name = 'ck_challenge_purpose'
    ) THEN
        ALTER TABLE email_challenge
            DROP CHECK ck_challenge_purpose,
            ADD CONSTRAINT ck_challenge_purpose CHECK (
                purpose IN ('SIGNUP', 'SOCIAL_SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW')
            );
    ELSEIF EXISTS (
        SELECT 1
          FROM information_schema.tables
         WHERE table_schema = DATABASE()
           AND table_name = 'email_challenge'
    ) THEN
        ALTER TABLE email_challenge
            ADD CONSTRAINT ck_challenge_purpose CHECK (
                purpose IN ('SIGNUP', 'SOCIAL_SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW')
            );
    END IF;

    IF EXISTS (
        SELECT 1
          FROM information_schema.table_constraints
         WHERE table_schema = DATABASE()
           AND table_name = 'email_verification_limit'
           AND constraint_name = 'ck_email_verification_limit_purpose'
    ) THEN
        ALTER TABLE email_verification_limit
            DROP CHECK ck_email_verification_limit_purpose,
            ADD CONSTRAINT ck_email_verification_limit_purpose CHECK (
                purpose IN ('SIGNUP', 'SOCIAL_SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW')
            );
    ELSEIF EXISTS (
        SELECT 1
          FROM information_schema.tables
         WHERE table_schema = DATABASE()
           AND table_name = 'email_verification_limit'
    ) THEN
        ALTER TABLE email_verification_limit
            ADD CONSTRAINT ck_email_verification_limit_purpose CHECK (
                purpose IN ('SIGNUP', 'SOCIAL_SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW')
            );
    END IF;
END$$

DELIMITER ;

CALL apply_member_social_account();

DROP PROCEDURE IF EXISTS apply_member_social_account;
