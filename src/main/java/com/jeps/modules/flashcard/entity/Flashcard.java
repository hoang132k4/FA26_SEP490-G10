package com.jeps.modules.flashcard.entity;

import jakarta.persistence.*;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "flashcards")
public class Flashcard {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "flashcard_id")
    private Long flashcardId;

    @Column(name = "lesson_id")
    private Long lessonId;

    @Column(name = "creator_id")
    private Long creatorId;

    @Column(name = "custom_deck_name")
    private String customDeckName;

    @Column(name = "is_custom")
    @Builder.Default
    private Boolean isCustom = false;

    @Column(name = "front_content", columnDefinition = "TEXT")
    private String frontContent;

    @Column(name = "back_content", columnDefinition = "TEXT")
    private String backContent;

    @Column(name = "vocabulary", nullable = false)
    private String vocabulary;

    @Column(name = "reading")
    private String reading;

    @Column(name = "meaning", nullable = false, columnDefinition = "TEXT")
    private String meaning;

    @Column(name = "example_sentence", columnDefinition = "TEXT")
    private String exampleSentence;

    @Column(name = "jlpt_level")
    private String jlptLevel; // N5, N4, N3, N2, N1

    /**
     * Cột cũ flashcards.review_status: trạng thái dùng chung cho mọi học viên (sai). Chỉ còn ghi "NEW" khi tạo thẻ
     * để không vi phạm ràng buộc cũ; không đọc / cập nhật nữa. Có thể xóa cột sau migration V7.
     */
    @Column(name = "review_status", updatable = false)
    @Builder.Default
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String legacyReviewStatus = "NEW";

    /**
     * Trạng thái ghi nhớ (NEW, REVIEWING, MASTERED) của học viên đang xem thẻ, lấy từ bảng user_flashcard_progress
     * qua FlashcardService.applyUserReviewStatuses; không lưu trong bảng flashcards.
     */
    @Transient
    @Builder.Default
    private String reviewStatus = "NEW";

    /**
     * Lần cuối học viên đang xem chấm thẻ này (Đã nhớ / Chưa nhớ), lấy cùng lúc với reviewStatus; null nếu chưa chấm.
     * Trang học bài dùng để mở lại đúng thẻ học viên đã dừng trên mọi thiết bị.
     */
    @Transient
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.time.OffsetDateTime lastReviewedAt;

    /**
     * Vai trò của người tạo thẻ (đọc từ bảng users, chỉ đọc). Manager/Admin tạo bộ thẻ cho bài học với creator_id = id
     * của họ và is_custom = true, nên không thể dựa vào creator_id / is_custom để biết thẻ có phải thẻ cá nhân không.
     */
    @org.hibernate.annotations.Formula("(SELECT u.role FROM users u WHERE u.user_id = creator_id)")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String creatorRole;

    /**
     * Thẻ cá nhân do học viên tự tạo: chỉ người tạo được xem / ôn. Thẻ không có người tạo hoặc do Manager/Admin tạo
     * là thẻ chính thức của bài học, dùng chung cho mọi học viên.
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isPersonalCard() {
        return isPersonalCard(creatorId, isCustom, creatorRole);
    }

    public static boolean isPersonalCard(Long creatorId, Boolean isCustom, String creatorRole) {
        return (creatorId != null || Boolean.TRUE.equals(isCustom))
                && !"MANAGER".equalsIgnoreCase(creatorRole)
                && !"ADMIN".equalsIgnoreCase(creatorRole);
    }

    /** Học viên userId được xem thẻ này: thẻ chính thức, hoặc thẻ cá nhân của chính học viên đó. */
    public boolean isVisibleTo(Long userId) {
        return !isPersonalCard() || (userId != null && userId.equals(creatorId));
    }

    public Long getId() {
        return flashcardId;
    }

    public String getStatusBadgeClass() {
        if (reviewStatus == null) return "bg-info text-dark";
        return switch (reviewStatus.toUpperCase()) {
            case "MASTERED" -> "bg-success text-white";
            case "REVIEWING" -> "bg-warning text-dark";
            case "NEW" -> "bg-info text-dark";
            default -> "bg-secondary text-white";
        };
    }

    public String getStatusBadgeLabel() {
        if (reviewStatus == null) return "Mới";
        return switch (reviewStatus.toUpperCase()) {
            case "MASTERED" -> "Đã thuộc";
            case "REVIEWING" -> "Đang ôn";
            case "NEW" -> "Mới";
            default -> reviewStatus;
        };
    }

    public String getLevelBadgeClass() {
        if (jlptLevel == null) return "bg-primary text-white";
        return switch (jlptLevel.toUpperCase()) {
            case "N1" -> "bg-danger text-white";
            case "N2" -> "bg-warning text-dark";
            case "N3" -> "bg-info text-dark";
            case "N4" -> "bg-primary text-white";
            case "N5" -> "bg-success text-white";
            default -> "bg-secondary text-white";
        };
    }
}
