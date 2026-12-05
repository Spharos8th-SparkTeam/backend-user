package com.spark.user.user.dto.response;

import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
public class MemberSnapshotResponseDto {

    private final UUID userId;
    private final String nickname;
    private final String email;
}
