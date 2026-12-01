-- 이슈 #4 SIGNUP 인증 시도 제한. docs/ReSpark.sql에는 없다.
-- 앱이 적용하는 본은 src/main/resources/db/migration/V3__create_email_verification_limit.sql 이다.
-- 이 파일은 설계 참고다. 공유 DB에 따로 실행하지 않는다.
--
-- 빈 DB는 앱 기동 때 V1, V2, V3가 순서대로 적용된다.
-- 테이블이 이미 있는 DB는 flyway_schema_history 가 없으면 앱이 멈추므로, 상태를 확인한 뒤 적용한다.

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
