package com.spark.user.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwaggerConfig {

    @Bean
    public OpenAPI userServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("user-service")
                        .description("회원 서비스 API. 경로는 API 정의서를 따른다. 약관 조회와 이메일 회원가입은 저장한다. "
                                + "SIGNUP 확인의 verificationToken은 로컬 초안이며 공유 명세 확정 전이다.")
                        .version("v1"));
    }
}
