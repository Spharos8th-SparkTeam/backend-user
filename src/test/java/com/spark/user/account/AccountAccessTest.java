package com.spark.user.account;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.account.entity.PayoutAccount;
import com.spark.user.account.repository.PayoutAccountRepository;
import com.spark.user.auth.LoginJwtTestSupport;
import com.spark.user.auth.NonDatabaseTransactionConfig;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
@Import(NonDatabaseTransactionConfig.class)
class AccountAccessTest {

    private static final String ACCOUNT_NUMBER = "123-456-7890";
    private static final String NEXT_NUMBER = "999-000-1111";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        AccountEncryptionTestSupport.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountNumberCipher accountNumberCipher;

    @MockitoBean
    private PayoutAccountRepository accountRepository;

    @MockitoBean
    private MemberRepository memberRepository;

    private final List<PayoutAccount> rows = new ArrayList<>();
    private Member owner;
    private Member other;

    @BeforeEach
    void storeRowsInMemory() {
        rows.clear();
        owner = Member.createForSignup("account-owner@example.com", "owner", "ko");
        other = Member.createForSignup("account-other@example.com", "other", "ko");
        when(memberRepository.findByMemberUuid(any())).thenAnswer(invocation -> storedMember(invocation.getArgument(0)));
        when(memberRepository.findByMemberUuidForUpdate(any()))
                .thenAnswer(invocation -> storedMember(invocation.getArgument(0)));
        when(accountRepository.saveAndFlush(any(PayoutAccount.class))).thenAnswer(invocation -> {
            PayoutAccount account = invocation.getArgument(0);
            rows.removeIf(existing -> existing.getAccountUuid().equals(account.getAccountUuid()));
            rows.add(account);
            return account;
        });
        when(accountRepository.saveAllAndFlush(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(accountRepository.findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(any()))
                .thenAnswer(invocation -> activeFor(invocation.getArgument(0)));
        when(accountRepository.findByMemberUuidAndDefaultAccountTrueAndDeletedAtIsNull(any()))
                .thenAnswer(invocation -> activeFor(invocation.getArgument(0)).stream()
                        .filter(PayoutAccount::isDefaultAccount)
                        .toList());
        when(accountRepository.findByAccountUuidAndDeletedAtIsNull(any())).thenAnswer(invocation -> rows.stream()
                .filter(account -> account.getAccountUuid().equals(invocation.getArgument(0)))
                .filter(account -> account.getDeletedAt() == null)
                .findFirst());
    }

    @Test
    void createListUpdateDeleteAndHideAccountNumber() throws Exception {
        mockMvc.perform(get(list(owner))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        String created = mockMvc.perform(post(list(owner))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content(accountJson("홍길동", ACCOUNT_NUMBER, true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(owner.getMemberUuid().toString()))
                .andExpect(jsonPath("$.holderName").value("홍길동"))
                .andExpect(jsonPath("$.defaultAccount").value(true))
                .andExpect(jsonPath("$.accountNumber").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(created).doesNotContain(ACCOUNT_NUMBER);
        String accountId = JsonPath.read(created, "$.accountId");
        PayoutAccount stored = find(UUID.fromString(accountId));
        assertThat(stored.getAccountNumberCipher()).doesNotContain(ACCOUNT_NUMBER);
        assertThat(accountNumberCipher.decrypt(stored.getAccountNumberCipher())).isEqualTo(ACCOUNT_NUMBER);

        mockMvc.perform(get(list(owner))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accountId").value(accountId))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(ACCOUNT_NUMBER))));

        String previousCipher = stored.getAccountNumberCipher();
        String updated = mockMvc.perform(patch(item(owner, accountId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content(accountJson("김수정", NEXT_NUMBER, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.holderName").value("김수정"))
                .andExpect(jsonPath("$.bankName").value("예시은행"))
                .andExpect(jsonPath("$.accountNumber").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(updated).doesNotContain(NEXT_NUMBER).doesNotContain(previousCipher);
        assertThat(stored.getAccountNumberCipher()).isNotEqualTo(previousCipher);
        assertThat(stored.getAccountNumberCipher()).doesNotContain(NEXT_NUMBER);
        assertThat(accountNumberCipher.decrypt(stored.getAccountNumberCipher())).isEqualTo(NEXT_NUMBER);

        mockMvc.perform(delete(item(owner, accountId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mockMvc.perform(get(list(owner))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        assertThat(stored.getDeletedAt()).isNotNull();
    }

    @Test
    void rejectedCallsKeepStoredCipher() throws Exception {
        String accountId = createAccount(owner, "유지", ACCOUNT_NUMBER, true);
        String foreignId = createAccount(other, "타인", NEXT_NUMBER, true);
        PayoutAccount own = find(UUID.fromString(accountId));
        PayoutAccount foreign = find(UUID.fromString(foreignId));
        String ownCipher = own.getAccountNumberCipher();
        String foreignCipher = foreign.getAccountNumberCipher();

        mockMvc.perform(patch(item(owner, accountId))
                        .contentType("application/json")
                        .content("""
                                {"holderName":"거절","accountNumber":"000-000-0000"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(delete(item(owner, accountId)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(patch(item(other, foreignId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"holderName":"거절"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(patch(item(owner, foreignId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"holderName":"거절","defaultAccount":true}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(delete(item(owner, foreignId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));

        assertThat(own.getHolderName()).isEqualTo("유지");
        assertThat(own.getAccountNumberCipher()).isEqualTo(ownCipher);
        assertThat(own.isDefaultAccount()).isTrue();
        assertThat(own.getDeletedAt()).isNull();
        assertThat(foreign.getHolderName()).isEqualTo("타인");
        assertThat(foreign.getAccountNumberCipher()).isEqualTo(foreignCipher);
        assertThat(foreign.getDeletedAt()).isNull();
    }

    private String createAccount(Member member, String holderName, String accountNumber, boolean defaultAccount)
            throws Exception {
        String body = mockMvc.perform(post(list(member))
                        .header("Authorization", LoginJwtTestSupport.bearer(member.getMemberUuid()))
                        .contentType("application/json")
                        .content(accountJson(holderName, accountNumber, defaultAccount)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(body).doesNotContain(accountNumber);
        return JsonPath.read(body, "$.accountId");
    }

    private Optional<Member> storedMember(UUID memberUuid) {
        if (memberUuid.equals(owner.getMemberUuid())) {
            return Optional.of(owner);
        }
        if (memberUuid.equals(other.getMemberUuid())) {
            return Optional.of(other);
        }
        return Optional.empty();
    }

    private List<PayoutAccount> activeFor(UUID memberUuid) {
        return rows.stream()
                .filter(account -> account.getMemberUuid().equals(memberUuid))
                .filter(account -> account.getDeletedAt() == null)
                .toList();
    }

    private PayoutAccount find(UUID accountId) {
        return rows.stream()
                .filter(account -> account.getAccountUuid().equals(accountId))
                .findFirst()
                .orElseThrow();
    }

    private static String list(Member member) {
        return "/api/v1/users/" + member.getMemberUuid() + "/account";
    }

    private static String item(Member member, String accountId) {
        return list(member) + "/" + accountId;
    }

    private static String accountJson(String holderName, String accountNumber, boolean defaultAccount) {
        return """
                {
                  "holderName": "%s",
                  "bankName": "예시은행",
                  "bankCode": "000",
                  "accountNumber": "%s",
                  "defaultAccount": %s
                }
                """.formatted(holderName, accountNumber, defaultAccount);
    }
}
