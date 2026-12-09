-- 옛 member-schema.sql만 적용한 로컬 스키마에 email_verification_limit만 추가한다.
-- Workbench에서는 대상 스키마를 선택한 뒤 이 파일 전체를 실행한다.
-- mysql 클라이언트는 데이터베이스 이름으로 스키마를 지정한다.
-- USE와 CREATE DATABASE는 없다. 선택한 스키마만 바꾼다.
-- 회원 행과 약관 행은 넣거나 고치지 않는다.
-- 같은 이름의 테이블이 있으면 이 문장은 그 테이블을 바꾸지 않는다.
-- 공유 Dev·Prod의 user 스키마에는 실행하지 않는다.

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS email_verification_limit (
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
