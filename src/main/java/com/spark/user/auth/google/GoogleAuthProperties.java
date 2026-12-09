package com.spark.user.auth.google;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

// 값이 없어도 앱은 기동한다. Google 인증 요청만 실패시킨다.
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "user.google")
public class GoogleAuthProperties {

    private String clientId = "";

    public boolean configured() {
        return clientId != null && !clientId.isBlank();
    }

    public String requiredClientId() {
        return clientId == null ? "" : clientId.trim();
    }
}
