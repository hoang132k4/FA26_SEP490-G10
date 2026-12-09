package com.jeps.modules.learning.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "learner_chat_messages")
public class LearnerChatMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "chat_id", nullable = false)
    public Long chatId;
    @Column(name = "user_id", nullable = false)
    public Long userId;
    @Column(nullable = false, length = 1000)
    public String question;
    @Column(nullable = false, columnDefinition = "TEXT")
    public String answer;
    @Column(name = "token_cost", nullable = false)
    public int tokenCost;
    @Column(name = "created_at", nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();
    @Column(name = "reported_at")
    public LocalDateTime reportedAt;
    @Column(name = "report_reason", length = 500)
    public String reportReason;
}
