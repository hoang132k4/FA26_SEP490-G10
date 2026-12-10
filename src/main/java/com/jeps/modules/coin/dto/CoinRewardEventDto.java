package com.jeps.modules.coin.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

@Getter
@Builder
public class CoinRewardEventDto {
    private Long rewardEventId;
    private Long userId;
    private String userName;
    private String activityType;
    private String sourceType;
    private String sourceId;
    private Long rewardAmount;
    private String eventStatus;
    private OffsetDateTime occurredAt;
    private OffsetDateTime createdAt;
}
