package com.jeps.modules.course.controller;

import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.manager.lessons.repository.LessonRepository.LessonKindIds;
import com.jeps.modules.manager.lessons.service.LessonService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared view-model helpers for learner and public course controllers.
 */
final class CourseViewHelper {

    private static final List<SkillTypeEnum> LESSON_LIST_SKILL_ORDER = List.of(
            SkillTypeEnum.VOCABULARY,
            SkillTypeEnum.KANJI,
            SkillTypeEnum.GRAMMAR,
            SkillTypeEnum.READING);

    private static final String LESSON_LIST_OTHER_KEY = "OTHER";

    private static final Set<String> LESSON_LIST_GROUPS_WITH_SUBGROUPS = Set.of(
            SkillTypeEnum.VOCABULARY.name(),
            SkillTypeEnum.KANJI.name(),
            SkillTypeEnum.GRAMMAR.name());

    private static final String LESSON_KIND_LESSON = "LESSON";
    private static final String LESSON_KIND_FLASHCARD = "FLASHCARD";
    private static final String LESSON_KIND_PRACTICE = "PRACTICE";

    private CourseViewHelper() {
    }

    static void populateMidtermLockedLessons(
            List<Lesson> orderedLessons,
            Set<Long> completedLessonIds,
            Set<Long> lockedIds,
            Map<Long, String> lockMessages) {
        if (orderedLessons == null || orderedLessons.isEmpty()) {
            return;
        }
        String blockingTitle = null;
        for (Lesson item : orderedLessons) {
            if (item == null || item.getId() == null) {
                continue;
            }
            if (blockingTitle != null && !item.isExam()) {
                lockedIds.add(item.getId());
                lockMessages.put(item.getId(),
                        "Cần hoàn thành \"" + blockingTitle + "\" để mở khóa bài học này.");
            }
            if (item.isExam()
                    && (completedLessonIds == null || !completedLessonIds.contains(item.getId()))) {
                if (blockingTitle == null) {
                    blockingTitle = (item.getTitle() != null && !item.getTitle().isBlank())
                            ? item.getTitle()
                            : "Bài thi giữa kì";
                }
            }
        }
    }

    static Map<String, Map<String, Object>> buildSectionSkillGroups(
            LessonService managerLessonService,
            Map<String, List<Lesson>> groupedLessons,
            Set<Long> completedLessonIds,
            int completedCount,
            Long currentLessonId,
            Long courseId) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        if (groupedLessons == null) {
            return result;
        }
        List<String> groupOrder = new ArrayList<>();
        LESSON_LIST_SKILL_ORDER.forEach(skill -> groupOrder.add(skill.name()));
        groupOrder.add(LESSON_LIST_OTHER_KEY);

        LessonKindIds lessonKinds = managerLessonService != null && courseId != null
                ? managerLessonService.findLessonKindIds(courseId)
                : new LessonKindIds(Set.of(), Set.of());
        Set<Long> flashcardLessonIds = lessonKinds.flashcardLessonIds();
        Set<Long> practiceLessonIds = lessonKinds.practiceLessonIds();

        for (Map.Entry<String, List<Lesson>> section : groupedLessons.entrySet()) {
            Map<String, List<Map<String, Object>>> rowsByBucket = new LinkedHashMap<>();
            Map<String, int[]> statsByBucket = new LinkedHashMap<>();
            List<Map<String, Object>> exams = new ArrayList<>();
            List<Lesson> sectionLessons = section.getValue() == null ? List.of() : section.getValue();
            for (int i = 0; i < sectionLessons.size(); i++) {
                Lesson lesson = sectionLessons.get(i);
                if (lesson == null) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("lesson", lesson);
                row.put("rowIndex", i);
                if (lesson.isExam()) {
                    exams.add(row);
                    continue;
                }
                SkillTypeEnum skill = resolveLessonSkill(lesson);
                String groupKey = skill == null ? LESSON_LIST_OTHER_KEY : skill.name();
                String kind = LESSON_LIST_GROUPS_WITH_SUBGROUPS.contains(groupKey)
                        ? resolveLessonKind(lesson, flashcardLessonIds, practiceLessonIds)
                        : LESSON_KIND_LESSON;
                String bucket = groupKey + "|" + kind;
                rowsByBucket.computeIfAbsent(bucket, key -> new ArrayList<>()).add(row);

                int position = lesson.getOrderIndex() != null ? lesson.getOrderIndex() : i + 1;
                boolean done = completedLessonIds != null && !completedLessonIds.isEmpty()
                        ? completedLessonIds.contains(lesson.getId())
                        : position <= completedCount;
                int[] stats = statsByBucket.computeIfAbsent(bucket, key -> new int[2]);
                if (done) {
                    stats[0]++;
                }
                boolean openHere = currentLessonId != null
                        ? currentLessonId.equals(lesson.getId())
                        : !done && position == completedCount + 1;
                if (openHere) {
                    stats[1] = 1;
                }
            }

            List<Map<String, Object>> skills = new ArrayList<>();
            for (String groupKey : groupOrder) {
                List<Map<String, Object>> rows = rowsByBucket.getOrDefault(groupKey + "|" + LESSON_KIND_LESSON, List.of());
                int[] lessonStats = statsByBucket.getOrDefault(groupKey + "|" + LESSON_KIND_LESSON, new int[2]);
                int count = rows.size();
                int completed = lessonStats[0];
                boolean open = lessonStats[1] == 1;

                List<Map<String, Object>> subgroups = new ArrayList<>();
                for (String kind : List.of(LESSON_KIND_FLASHCARD, LESSON_KIND_PRACTICE)) {
                    List<Map<String, Object>> subRows = rowsByBucket.get(groupKey + "|" + kind);
                    if (subRows == null || subRows.isEmpty()) {
                        continue;
                    }
                    int[] subStats = statsByBucket.getOrDefault(groupKey + "|" + kind, new int[2]);
                    Map<String, Object> subgroup = new LinkedHashMap<>();
                    subgroup.put("key", kind);
                    subgroup.put("label", LESSON_KIND_FLASHCARD.equals(kind) ? "Flashcard" : "Luyện tập");
                    subgroup.put("icon", LESSON_KIND_FLASHCARD.equals(kind) ? "bi-card-text" : "bi-pencil-square");
                    subgroup.put("rows", subRows);
                    subgroup.put("count", subRows.size());
                    subgroup.put("completed", subStats[0]);
                    subgroup.put("open", subStats[1] == 1);
                    subgroups.add(subgroup);
                    count += subRows.size();
                    completed += subStats[0];
                    open = open || subStats[1] == 1;
                }
                if (count == 0) {
                    continue;
                }

                SkillTypeEnum skill = LESSON_LIST_OTHER_KEY.equals(groupKey)
                        ? null
                        : SkillTypeEnum.valueOf(groupKey);
                Map<String, Object> group = new LinkedHashMap<>();
                group.put("key", groupKey);
                group.put("label", skill == null ? "Khác" : lessonListSkillLabel(skill));
                group.put("glyph", skill == null ? "他" : skill.getGlyph());
                group.put("icon", skill == null ? "bi-three-dots" : skill.getIcon());
                group.put("rows", rows);
                group.put("subgroups", subgroups);
                group.put("count", count);
                group.put("completed", completed);
                group.put("open", open);
                skills.add(group);
            }
            Map<String, Object> sectionView = new LinkedHashMap<>();
            sectionView.put("skills", skills);
            sectionView.put("exams", exams);
            result.put(section.getKey(), sectionView);
        }
        return result;
    }

    private static String lessonListSkillLabel(SkillTypeEnum skill) {
        return switch (skill) {
            case VOCABULARY -> "Từ vựng";
            case KANJI -> "Chữ Hán";
            case GRAMMAR -> "Ngữ pháp";
            case READING, LISTENING -> "Đọc hiểu - Nghe hiểu";
        };
    }

    private static SkillTypeEnum resolveLessonSkill(Lesson lesson) {
        if (lesson == null || lesson.isExam()) {
            return null;
        }
        SkillTypeEnum skill = SkillTypeEnum.fromParam(lesson.getSkillType());
        if (skill == null) {
            skill = SkillTypeEnum.fromParam(lesson.getLessonType());
        }
        return skill == SkillTypeEnum.LISTENING ? SkillTypeEnum.READING : skill;
    }

    private static String resolveLessonKind(Lesson lesson, Set<Long> flashcardLessonIds, Set<Long> practiceLessonIds) {
        String title = lesson.getTitle() == null ? "" : lesson.getTitle().trim().toLowerCase(Locale.ROOT);
        if (title.startsWith("flashcard") || flashcardLessonIds.contains(lesson.getId())) {
            return LESSON_KIND_FLASHCARD;
        }
        if (title.startsWith("luyện tập") || title.startsWith("quiz") || practiceLessonIds.contains(lesson.getId())) {
            return LESSON_KIND_PRACTICE;
        }
        return LESSON_KIND_LESSON;
    }

    static void populateExamPrerequisites(
            ExamService examService,
            Long userId,
            List<Lesson> lessons,
            Exam midtermExam,
            Exam finalExam,
            Set<Long> unlockedExamIds,
            Map<Long, ExamPrerequisiteResult> examPrereqMap) {
        if (userId == null || examService == null) {
            return;
        }
        for (Lesson lesson : lessons) {
            if (lesson.isExam() && lesson.getExamId() != null) {
                recordPrerequisite(examService, lesson.getExamId(), userId, unlockedExamIds, examPrereqMap);
            }
        }
        if (midtermExam != null) {
            recordPrerequisite(examService, midtermExam.getExamId(), userId, unlockedExamIds, examPrereqMap);
        }
        if (finalExam != null) {
            recordPrerequisite(examService, finalExam.getExamId(), userId, unlockedExamIds, examPrereqMap);
        }
    }

    private static void recordPrerequisite(
            ExamService examService,
            Long examId,
            Long userId,
            Set<Long> unlockedExamIds,
            Map<Long, ExamPrerequisiteResult> examPrereqMap) {
        if (examPrereqMap.containsKey(examId)) return;
        ExamPrerequisiteResult res = examService.checkExamPrerequisites(examId, userId);
        examPrereqMap.put(examId, res);
        if (res != null && res.isUnlocked()) {
            unlockedExamIds.add(examId);
        }
    }
}
