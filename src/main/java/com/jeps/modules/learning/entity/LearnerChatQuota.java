package com.jeps.modules.learning.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "learner_chat_quotas", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "quota_date"}))
public class LearnerChatQuota {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "user_id", nullable = false)
    public Long userId;
    @Column(name = "quota_date", nullable = false)
    public LocalDate date;
    @Column(name = "used_messages", nullable = false)
    public int usedMessages;
    @Column(name = "used_tokens", nullable = false)
    public int usedTokens;
    @Column(name = "last_asked_at")
    public LocalDateTime lastAskedAt;
}
