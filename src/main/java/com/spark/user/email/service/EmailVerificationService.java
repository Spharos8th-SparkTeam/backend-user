package com.spark.user.email.service;

import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.EmailSender;
import com.spark.user.email.EmailVerificationLimitProperties;
import com.spark.user.email.dto.request.EmailVerificationRequestDto;
import com.spark.user.email.dto.response.EmailVerificationResponseDto;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.entity.EmailVerificationLimit;
import com.spark.user.email.repository.EmailChallengeRepository;
import com.spark.user.email.repository.EmailVerificationLimitRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
public class EmailVerificationService {

    // FIXME: 인증번호 유효 시간은 명세에 없다. 임시로 10분 (#4)
    private static final Duration VERIFICATION_CODE_TTL = Duration.ofMinutes(10);
    private static final long SIGNUP_SEND_WINDOW_SECONDS = 3600L;
    private static final int VERIFICATION_TOKEN_BYTES = 32;
    private static final int VERIFICATION_TOKEN_MAX_LENGTH = 128;

    private final ObjectProvider<EmailVerificationService> self;
    private final ObjectProvider<EmailChallengeRepository> emailChallenges;
    private final ObjectProvider<EmailVerificationLimitRepository> emailVerificationLimits;
    private final EmailVerificationLimitProperties limitProperties;
    private final OneWayHasher oneWayHasher;
    private final EmailSender emailSender;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public EmailVerificationService(
            ObjectProvider<EmailVerificationService> self,
            ObjectProvider<EmailChallengeRepository> emailChallenges,
            ObjectProvider<EmailVerificationLimitRepository> emailVerificationLimits,
            EmailVerificationLimitProperties limitProperties,
            OneWayHasher oneWayHasher,
            EmailSender emailSender,
            Clock clock) {
        this.self = self;
        this.emailChallenges = emailChallenges;
        this.emailVerificationLimits = emailVerificationLimits;
        this.limitProperties = limitProperties;
        this.oneWayHasher = oneWayHasher;
        this.emailSender = emailSender;
        this.clock = clock;
    }

    public EmailVerificationResponseDto createEmailVerification(EmailVerificationRequestDto request) {
        if (!proofPurpose(request.getPurpose())) {
            throw new BusinessException(ErrorCode.EMAIL_PURPOSE_NOT_SUPPORTED);
        }
        if (request.confirmationRequested()) {
            return self.getObject().confirmVerification(request);
        }
        return self.getObject().sendVerification(request);
    }

    // 가입 트랜잭션 안에서만 호출한다. 잠금은 그 트랜잭션이 끝날 때까지 유지된다.
    @Transactional(propagation = Propagation.MANDATORY)
    public EmailChallenge requireConsumableSignupProof(String email, String verificationToken) {
        return requireConsumableProof(email, "SIGNUP", verificationToken);
    }

    // 소셜 가입 트랜잭션 안에서만 호출한다. SIGNUP 증표는 여기서 받지 않는다.
    @Transactional(propagation = Propagation.MANDATORY)
    public EmailChallenge requireConsumableSocialSignupProof(String email, String verificationToken) {
        return requireConsumableProof(email, "SOCIAL_SIGNUP", verificationToken);
    }

    private EmailChallenge requireConsumableProof(String email, String purpose, String verificationToken) {
        String sentAddress = email.trim();
        if (!acceptableToken(verificationToken)) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        EmailChallenge challenge = latestChallenge(sentAddress, purpose, ErrorCode.EMAIL_NOT_VERIFIED);
        // DB 대조가 같아도 발송 때 저장한 주소와 다르면 가입으로 받지 않는다.
        if (!sentAddress.equals(challenge.getEmail())) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        if (!purpose.equals(challenge.getPurpose()) || !challenge.verificationCodeConsumed()) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        if (!oneWayHasher.matches(verificationToken, challenge.verificationTokenHash())) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        if (!challenge.getExpiresAt().isAfter(LocalDateTime.now(clock))) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_EXPIRED);
        }
        if (challenge.signupTokenConsumed()) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
        }
        return challenge;
    }

    // member_uuid 연결이 증표 소비다. 가입 저장과 같은 트랜잭션이라 롤백 시 다시 쓸 수 있다.
    @Transactional(propagation = Propagation.MANDATORY)
    public void consumeSignupProof(EmailChallenge challenge, UUID memberUuid) {
        if (challenge.signupTokenConsumed()) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
        }
        challenge.attachToMember(memberUuid);
        challenges().saveAndFlush(challenge);
    }

    // 발송 실패는 챌린지와 이번 트랜잭션에서 만든 한도 행까지 롤백한다.
    @Transactional
    public EmailVerificationResponseDto sendVerification(EmailVerificationRequestDto request) {
        String email = request.getEmail().trim();
        if (proofPurpose(request.getPurpose())) {
            enforceSendLimit(email, request.getPurpose());
        }
        String code = newVerificationCode();
        LocalDateTime expiresAt = LocalDateTime.now(clock).plus(VERIFICATION_CODE_TTL);
        EmailChallenge challenge = EmailChallenge.issue(
                email,
                request.getPurpose(),
                oneWayHasher.hash(code),
                expiresAt);
        EmailChallenge saved = challenges().saveAndFlush(challenge);
        emailSender.sendVerificationCode(email, request.getPurpose(), expiresAt, code);
        log.info("이메일 인증번호 발송. challengeId={}", saved.getChallengeId());
        return response(email, request.getPurpose(), expiresAt, null);
    }

    // 잘못된 번호의 거절 예외가 실패 횟수까지 롤백하지 않게 이 트랜잭션은 커밋한다.
    @Transactional(noRollbackFor = BusinessException.class)
    public EmailVerificationResponseDto confirmVerification(EmailVerificationRequestDto request) {
        String email = request.getEmail().trim();
        String code = request.getVerificationCode() == null ? "" : request.getVerificationCode().trim();
        if (!code.matches("\\d{6}")) {
            throw new BusinessException(ErrorCode.INVALID_VERIFICATION_CODE);
        }
        boolean proof = proofPurpose(request.getPurpose());
        EmailVerificationLimit limit = null;
        LocalDateTime now = LocalDateTime.now(clock);
        // 발송과 같이 제한 행을 먼저 잠근 뒤 챌린지를 본다.
        if (proof) {
            limit = lockExistingLimit(email, request.getPurpose());
        }
        EmailChallenge challenge = latestChallenge(email, request.getPurpose(), ErrorCode.VERIFICATION_NOT_FOUND);
        // DB 대조가 같아도 발송 때 저장한 주소와 다르면 증표를 주지 않는다.
        if (!email.equals(challenge.getEmail())) {
            throw new BusinessException(ErrorCode.VERIFICATION_NOT_FOUND);
        }
        if (proof) {
            limit.releaseIfExpired(now);
            if (limit.isLocked(now)) {
                throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_ATTEMPT_LIMIT);
            }
        }
        if (challenge.verificationCodeConsumed()) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
        }
        if (!challenge.getExpiresAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_EXPIRED);
        }
        if (!oneWayHasher.matches(code, challenge.verificationCodeHash())) {
            if (proof) {
                boolean locked = limit.recordFailure(
                        now,
                        limitProperties.getMaxFailedAttempts(),
                        limitProperties.getAttemptLockDuration());
                limits().saveAndFlush(limit);
                throw new BusinessException(locked
                        ? ErrorCode.EMAIL_VERIFICATION_ATTEMPT_LIMIT
                        : ErrorCode.INVALID_VERIFICATION_CODE);
            }
            throw new BusinessException(ErrorCode.INVALID_VERIFICATION_CODE);
        }
        String verificationToken = null;
        if (proof) {
            verificationToken = newVerificationToken();
            challenge.replaceVerificationCodeWithToken(oneWayHasher.hash(verificationToken), now);
            limit.clearFailures();
            limits().saveAndFlush(limit);
        } else {
            challenge.consume(now);
        }
        challenges().saveAndFlush(challenge);
        log.info("이메일 인증 확인. challengeId={}", challenge.getChallengeId());
        return response(challenge.getEmail(), request.getPurpose(), challenge.getExpiresAt(), verificationToken);
    }

    // 한도 행을 먼저 잠근 뒤 건수를 센다. 읽고 따로 넣는 흐름이면 동시에 한도를 넘길 수 있다.
    private void enforceSendLimit(String email, String purpose) {
        lockLimit(email, purpose);
        long sent = challenges().countSendsInWindow(email, purpose, SIGNUP_SEND_WINDOW_SECONDS);
        if (sent >= limitProperties.getSendLimitPerHour()) {
            throw new BusinessException(ErrorCode.EMAIL_SEND_LIMIT_EXCEEDED);
        }
        if (latestSendInsideInterval(email, purpose)) {
            throw new BusinessException(ErrorCode.EMAIL_SEND_TOO_FREQUENT);
        }
    }

    private boolean latestSendInsideInterval(String email, String purpose) {
        List<Long> latest = challenges().findLatestSendInsideInterval(
                email,
                purpose,
                limitProperties.getResendInterval().toSeconds());
        return latest != null && !latest.isEmpty() && latest.get(0) != null && latest.get(0).longValue() == 1L;
    }

    private EmailVerificationLimit lockLimit(String email, String purpose) {
        EmailVerificationLimitRepository repository = limits();
        repository.insertIgnore(email, purpose);
        return repository.findByEmailAndPurposeForUpdate(email, purpose)
                .orElseThrow(() -> new IllegalStateException("이메일 인증 제한 행을 만들지 못했습니다."));
    }

    private EmailVerificationLimit lockExistingLimit(String email, String purpose) {
        return limits()
                .findByEmailAndPurposeForUpdate(email, purpose)
                .orElseThrow(() -> new BusinessException(ErrorCode.VERIFICATION_NOT_FOUND));
    }

    private static boolean proofPurpose(String purpose) {
        return "SIGNUP".equals(purpose) || "SOCIAL_SIGNUP".equals(purpose);
    }

    private EmailChallenge latestChallenge(String email, String purpose, ErrorCode missing) {
        return challenges()
                .findFirstByEmailAndPurposeOrderByChallengeIdDesc(email, purpose)
                .orElseThrow(() -> new BusinessException(missing));
    }

    private EmailChallengeRepository challenges() {
        EmailChallengeRepository repository = emailChallenges.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("이메일 인증 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private EmailVerificationLimitRepository limits() {
        EmailVerificationLimitRepository repository = emailVerificationLimits.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("이메일 인증 제한 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private static boolean acceptableToken(String verificationToken) {
        return verificationToken != null
                && !verificationToken.isBlank()
                && verificationToken.length() <= VERIFICATION_TOKEN_MAX_LENGTH;
    }

    private String newVerificationCode() {
        int code = secureRandom.nextInt(1_000_000);
        return String.format(Locale.ROOT, "%06d", code);
    }

    private String newVerificationToken() {
        byte[] bytes = new byte[VERIFICATION_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static EmailVerificationResponseDto response(
            String email,
            String purpose,
            LocalDateTime expiresAt,
            String verificationToken) {
        return EmailVerificationResponseDto.builder()
                .email(email)
                .purpose(purpose)
                .expiresAt(expiresAt)
                .verificationToken(verificationToken)
                .build();
    }
}
