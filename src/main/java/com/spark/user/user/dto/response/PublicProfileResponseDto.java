package com.spark.user.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
@Schema(description = "로그인 없이 보는 판매자 프로필. userId, nickname, profileImageKey만 있다.")
public class PublicProfileResponseDto {

    @Schema(example = "11111111-1111-4111-8111-111111111111")
    private final UUID userId;

    @Schema(example = "respark")
    private final String nickname;

    @Schema(description = "프로필 사진이 없으면 null이다.", nullable = true, example = "profiles/respark.png")
    private final String profileImageKey;
}
