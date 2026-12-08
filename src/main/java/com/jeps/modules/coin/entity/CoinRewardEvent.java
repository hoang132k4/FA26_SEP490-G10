package com.jeps.modules.coin.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.util.Map;
import java.time.OffsetDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CoinRewardEvent {
    private Long rewardEventId;

    private Long userId;

    private Long ruleId;

    private String activityType;

    private String sourceType;

    private String sourceId;

    private Long rewardAmount;

    private Long transactionId;

    private String eventStatus;

    private Map<String, Object> metadata;

    private OffsetDateTime occurredAt;

    private OffsetDateTime createdAt;
}
