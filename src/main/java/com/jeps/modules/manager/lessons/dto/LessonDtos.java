package com.jeps.modules.manager.lessons.dto;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.course.entity.StudyMaterial;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.entity.Exercise;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Các DTO dùng chung cho module quản lý bài học.
 */
public final class LessonDtos {

    /**
     * Lớp chỉ dùng để gom các DTO, không cho tạo instance.
     */
    private LessonDtos() {
    }

    /**
     * Dữ liệu riêng theo kỹ năng của bài học, lưu ở bảng lesson_details (ngoài bảng lessons).
     */
    public record LessonDetail(
            long lessonId,
            String skillValue,
            Long sourceEntryId,
            String audioUrl,
            String body,
            String payload) {
    }

    /**
     * Dữ liệu thô gửi lên từ form tạo/sửa bài học.
     */
    public record LessonInput(
            String title,
            String sectionName,
            String description,
            String content,
            String skill,
            String status,
            Integer orderIndex,
            Integer durationMinutes,
            boolean freePreview) {
    }

    /**
     * Một dòng bài học như hiển thị trong trang quản lý.
     */
    public record LessonRow(
            long id,
            long courseId,
            int order,
            String title,
            String description,
            String content,
            String sectionName,
            Integer durationMinutes,
            boolean freePreview,
            LessonStatusEnum status,
            String skillValue) {

        /**
         * Dòng thông tin phụ dưới tiêu đề: chương · thời lượng · mô tả ngắn.
         */
        public String meta() {
            List<String> parts = new ArrayList<>(3);
            if (sectionName != null && !sectionName.isBlank()) {
                parts.add(sectionName.trim());
            }
            if (durationMinutes != null && durationMinutes > 0) {
                parts.add(durationMinutes + " phút");
            }
            if (description != null && !description.isBlank()) {
                parts.add(description.trim());
            }
            return String.join(" · ", parts);
        }

        /**
         * Có dòng thông tin phụ để hiển thị không.
         */
        public boolean hasMeta() {
            return !meta().isEmpty();
        }

        /**
         * Bài học có đang hiển thị với học viên không.
         */
        public boolean isVisible() {
            return status != null && status.isVisible();
        }
    }

    /**
     * Một mục trong thư viện kỹ năng (Kanji, Ngữ pháp, Từ vựng), hiển thị giống nhau cho cả ba thư viện.
     */
    public record LibraryItem(
            long id,
            String title,
            String subtitle,
            String level,
            String meta,
            String reading,
            String meaning,
            String example,
            String exampleVi) {
        /**
         * Constructor khi không có câu ví dụ tiếng Việt.
         */
        public LibraryItem(long id, String title, String subtitle, String level, String meta, String reading, String meaning, String example) {
            this(id, title, subtitle, level, meta, reading, meaning, example, null);
        }
    }

    /**
     * Một ô trên dải kỹ năng: luôn hiển thị đủ năm kỹ năng, kể cả kỹ năng chưa có bài.
     */
    public record SkillTab(
            String value,
            String label,
            String glyph,
            int lessonCount,
            boolean selected) {

        /**
         * Kỹ năng này chưa có bài học nào.
         */
        public boolean isEmpty() {
            return lessonCount == 0;
        }
    }

    /**
     * Một cột kỹ năng trong một chương, chứa các bài học thuộc kỹ năng đó.
     */
    public record SkillColumn(String value, String label, String glyph, List<LessonRow> lessons) { }

    /**
     * Một chương gồm số bài học và các cột kỹ năng.
     */
    public record ChapterGroup(String name, int lessonCount, List<SkillColumn> columns) { }

    /**
     * Dữ liệu trang học thử một bài học: tài liệu, flashcard, câu hỏi nghe/đọc, bài luyện tập và chi tiết theo kỹ năng.
     */
    public record LessonStudyView(LessonRow lesson, String skillLabel,
                                  List<StudyMaterial> materials, List<Flashcard> flashcards,
                                  List<Map<String, Object>> listeningQuestions,
                                  String readingPassage, List<Map<String, Object>> readingQuestions,
                                  List<PracticeQuizView> practiceQuizzes,
                                  Map<String, Object> kanjiDetail,
                                  Map<String, Object> grammarDetail,
                                  Map<String, Object> vocabDetail) {

        /**
         * Constructor khi không có chi tiết Ngữ pháp và Từ vựng.
         */
        public LessonStudyView(LessonRow lesson, String skillLabel,
                               List<StudyMaterial> materials, List<Flashcard> flashcards,
                               List<Map<String, Object>> listeningQuestions,
                               String readingPassage, List<Map<String, Object>> readingQuestions,
                               List<PracticeQuizView> practiceQuizzes,
                               Map<String, Object> kanjiDetail) {
            this(lesson, skillLabel, materials, flashcards, listeningQuestions, readingPassage, readingQuestions, practiceQuizzes, kanjiDetail, null, null);
        }

        /**
         * Constructor khi không có chi tiết Kanji, Ngữ pháp và Từ vựng.
         */
        public LessonStudyView(LessonRow lesson, String skillLabel,
                               List<StudyMaterial> materials, List<Flashcard> flashcards,
                               List<Map<String, Object>> listeningQuestions,
                               String readingPassage, List<Map<String, Object>> readingQuestions,
                               List<PracticeQuizView> practiceQuizzes) {
            this(lesson, skillLabel, materials, flashcards, listeningQuestions, readingPassage, readingQuestions, practiceQuizzes, null, null, null);
        }
    }

    /**
     * Một bài luyện tập kèm danh sách câu hỏi.
     */
    public record PracticeQuizView(Exercise exercise, List<QuizQuestionDto> questions) { }

    /** Tổng hợp số liệu thống kê bài học trong khóa học. */
    public record LessonStats(
            int totalLessons,
            int activeCount,
            int inactiveCount,
            int freePreviewCount,
            int totalMinutes,
            int totalHours,
            int remainingMinutes,
            int vocabCount,
            int kanjiCount,
            int grammarCount,
            int readingCount,
            int listeningCount,
            int otherCount,
            int flashcardCount,
            int practiceCount,
            int chapterCount) {

        /**
         * Tổng thời lượng dạng chữ (ví dụ "2h 30m" hoặc "45 phút").
         */
        public String formattedDuration() {
            if (totalMinutes <= 0) return "0 phút";
            if (totalHours > 0) {
                return totalHours + "h " + (remainingMinutes > 0 ? remainingMinutes + "m" : "");
            }
            return totalMinutes + " phút";
        }
    }
}
