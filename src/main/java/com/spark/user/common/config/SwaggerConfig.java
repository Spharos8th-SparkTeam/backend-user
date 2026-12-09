package com.spark.user.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwaggerConfig {

    public static final String BEARER_AUTH = "bearerAuth";
    public static final String SERVICE_AUTH = "serviceAuth";

    @Bean
    public OpenAPI userServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("user-service")
                        .description("회원 서비스 API. 경로는 API 정의서를 따른다. 약관 조회와 이메일 회원가입은 저장한다. "
                                + "이메일 가입은 확인 200의 verificationToken을 받고, 닉네임은 서버가 만든다. "
                                + "발송 201에는 증표가 없다. "
                                + "가입 201은 계정 생성이며 로그인 토큰은 주지 않는다. "
                                + "토큰은 POST /api/v1/auth/login 200의 Authorization 헤더다. "
                                + "Authorize에는 Bearer를 뺀 토큰 문자열만 넣는다. "
                                + "회원 탈퇴는 이메일 인증의 WITHDRAW 발송 201, 확인 200의 verificationToken, "
                                + "본인 Bearer, currentPassword를 DELETE /api/v1/users/{userId}에 넣어 204를 받는다. "
                                + "자동 로그인, 갱신, 로그아웃은 연결하지 않았다.")
                        .version("v1"))
                .components(new Components()
                        .addSecuritySchemes(
                                BEARER_AUTH,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("로그인 200의 Authorization에서 Bearer 뒤를 뺀 토큰 문자열만 넣는다. "
                                                + "Swagger가 Authorization 헤더에 Bearer를 한 번 붙인다."))
                        .addSecuritySchemes(
                                SERVICE_AUTH,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.APIKEY)
                                        .in(SecurityScheme.In.HEADER)
                                        .name("X-Service-Token")
                                        .description("서비스 간 호출에만 쓴다. 브라우저 로그인 Bearer로는 열리지 않는다. "
                                                + "값은 INTERNAL_SERVICE_TOKEN과 같다. 예시 값은 넣지 않는다.")));
    }
}
