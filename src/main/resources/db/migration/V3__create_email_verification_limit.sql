-- SIGNUP 인증 시도 제한. docs/ReSpark.sql 에는 없고, 가입 코드가 이미 사용한다.

SET NAMES utf8mb4;

CREATE TABLE email_verification_limit (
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
