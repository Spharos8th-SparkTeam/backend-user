-- 이슈 #4 SIGNUP 인증 시도 제한. 로컬 검증용이며 docs/ReSpark.sql에는 없다.
-- 공유 Dev·Prod DB에는 실행하지 않는다.
--
-- 적용 순서
-- 1. 새 로컬 DB: docs/sql/member-schema.sql 을 먼저 적용한다.
-- 2. 이미 member-schema.sql 이 적용된 로컬 DB: 이 파일만 적용한다.
-- 3. 이 파일은 CREATE TABLE IF NOT EXISTS 라 로컬에서 다시 실행해도 기존 횟수를 지우지 않는다.
--
-- 예) docker exec -i member-mysql mysql -uroot -p member < docs/sql/email-verification-limit.sql

SET NAMES utf8mb4;
USE member;

CREATE TABLE IF NOT EXISTS email_verification_limit (
  id BIGINT NOT NULL AUTO_INCREMENT,
  email VARCHAR(254) NOT NULL,
  purpose VARCHAR(32) NOT NULL,
  failed_attempt_count INT NOT NULL DEFAULT 0,
  locked_until DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_email_verification_limit (email, purpose),
  CONSTRAINT ck_email_verification_limit_purpose CHECK (
    purpose IN ('SIGNUP', 'PASSWORD_RESET', 'PASSWORD_CHANGE', 'WITHDRAW')
  ),
  CONSTRAINT ck_email_verification_limit_count CHECK (failed_attempt_count >= 0)
) COMMENT='이메일·용도별 인증번호 실패 횟수. 재발송으로는 초기화하지 않는다';
