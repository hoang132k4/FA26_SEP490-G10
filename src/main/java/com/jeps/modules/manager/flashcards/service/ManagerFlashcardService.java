package com.jeps.modules.manager.flashcards.service;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import org.springframework.cache.annotation.CacheEvict;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetCardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcard;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcardDeck;
import com.jeps.modules.manager.flashcards.repository.ManagerFlashcardRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class ManagerFlashcardService {

    private final ManagerFlashcardRepository flashcardRepository;
    private final LessonRepository lessonRepository;

    public ManagerFlashcardService(ManagerFlashcardRepository flashcardRepository, LessonRepository lessonRepository) {
        this.flashcardRepository = flashcardRepository;
        this.lessonRepository = lessonRepository;
    }

    @Transactional(readOnly = true)
    public List<ManagerFlashcard> findFlashcards() {
        return flashcardRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<ManagerFlashcardDeck> findFlashcardDecks() {
        return flashcardRepository.findDecks();
    }

    @Transactional(readOnly = true)
    public List<ManagerFlashcard> findFlashcardSet(long representativeId) {
        return flashcardRepository.findDeckCards(representativeId);
    }

    @Transactional(readOnly = true)
    public List<Lesson> findLessons() {
        return lessonRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
    }

    @Transactional(readOnly = true)
    public Optional<ManagerFlashcard> findFlashcard(long flashcardId) {
        return flashcardRepository.findById(flashcardId);
    }

    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public List<ManagerFlashcard> createFlashcardSet(ManagerFlashcardSetForm form, long creatorId) {
        Lesson sourceLesson = form.getLessonId() == null
                ? null
                : lessonRepository.findById(form.getLessonId()).orElse(null);
        if (sourceLesson == null) {
            throw new IllegalArgumentException("Bài học đã chọn không tồn tại. Vui lòng chọn lại.");
        }
        String deckName = required(form.getDeckName(), "Tên bộ thẻ");

        Course course = sourceLesson.getCourse();
        int nextOrder = 1;
        if (course != null && course.getId() != null) {
            List<Lesson> courseLessons = lessonRepository.findByCourseIdOrderByOrderIndexAsc(course.getId());
            if (!courseLessons.isEmpty()) {
                Integer maxOrder = courseLessons.get(courseLessons.size() - 1).getOrderIndex();
                nextOrder = (maxOrder == null ? courseLessons.size() : maxOrder) + 1;
            }
        }
        String skillType = sourceLesson.getSkillType();
        String lessonType = (skillType != null && !skillType.isBlank()) ? skillType : "THEORY";
        String lessonTitle = deckName.toLowerCase(java.util.Locale.ROOT).startsWith("flashcard")
                ? deckName
                : "Flashcard: " + deckName;
        if (lessonTitle.length() > 200) {
            lessonTitle = lessonTitle.substring(0, 200);
        }

        Lesson flashcardLesson = Lesson.builder()
                .course(course)
                .title(lessonTitle)
                .sectionName(sourceLesson.getSectionName())
                .skillType(skillType)
                .lessonType(lessonType)
                .orderIndex(nextOrder)
                .durationMinutes(sourceLesson.getDurationMinutes() != null ? sourceLesson.getDurationMinutes() : 10)
                .description("Bộ thẻ flashcard dựa trên bài học: " + sourceLesson.getTitle())
                .status("INACTIVE")
                .isFreePreview(sourceLesson.getIsFreePreview())
                .build();
        Lesson savedLesson = lessonRepository.save(flashcardLesson);
        Long targetLessonId = savedLesson != null && savedLesson.getId() != null
                ? savedLesson.getId()
                : sourceLesson.getId();

        List<ManagerFlashcard> savedCards = new ArrayList<>();
        for (ManagerFlashcardSetCardForm cardForm : form.getCards()) {
            ManagerFlashcard flashcard = new ManagerFlashcard();
            flashcard.setLessonId(targetLessonId);
            flashcard.setVocabulary(required(cardForm.getVocabulary(), "Thuật ngữ"));
            flashcard.setMeaning(required(cardForm.getMeaning(), "Định nghĩa"));
            flashcard.setReading(optional(cardForm.getReading()));
            flashcard.setExampleSentence(optional(cardForm.getExampleSentence()));
            flashcard.setFrontContent(flashcard.getVocabulary());
            flashcard.setBackContent(flashcard.getMeaning());
            flashcard.setJlptLevel(optional(form.getJlptLevel()));
            flashcard.setReviewStatus("NEW");
            flashcard.setCreatorId(creatorId);
            flashcard.setCustomDeckName(deckName);
            flashcard.setCustom(true);
            savedCards.add(flashcard);
        }
        return flashcardRepository.insertAll(savedCards);
    }

    public static void requireEditable(ManagerFlashcard card) {
        if (card.isPersonalCard()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Chỉ được xem bộ thẻ của học viên.");
        }
    }

    @Transactional
    public int updateFlashcardSet(long representativeId, ManagerFlashcardSetForm form) {
        List<ManagerFlashcard> existingCards = flashcardRepository.findDeckCards(representativeId);
        existingCards.forEach(ManagerFlashcardService::requireEditable);
        if (existingCards.isEmpty()) {
            throw new IllegalArgumentException("Không tìm thấy bộ thẻ cần cập nhật.");
        }
        if (form.getCards() == null || form.getCards().isEmpty()) {
            throw new IllegalArgumentException("Bộ thẻ cần có ít nhất một thẻ.");
        }
        if (form.getCards().size() > 200) {
            throw new IllegalArgumentException("Mỗi bộ thẻ tối đa 200 flashcard.");
        }

        requireLesson(form.getLessonId());
        String deckName = required(form.getDeckName(), "Tên bộ thẻ");
        Map<Long, ManagerFlashcard> existingById = new HashMap<>();
        for (ManagerFlashcard card : existingCards) {
            existingById.put(card.getFlashcardId(), card);
        }

        Set<Long> retainedIds = new HashSet<>();
        List<ManagerFlashcard> newCards = new ArrayList<>();
        for (ManagerFlashcardSetCardForm cardForm : form.getCards()) {
            if (cardForm == null) {
                throw new IllegalArgumentException("Thông tin flashcard không hợp lệ.");
            }

            Long cardId = cardForm.getFlashcardId();
            ManagerFlashcard flashcard;
            if (cardId == null) {
                flashcard = new ManagerFlashcard();
                flashcard.setCreatorId(existingCards.get(0).getCreatorId());
                flashcard.setReviewStatus("NEW");
                newCards.add(flashcard);
            } else {
                flashcard = existingById.get(cardId);
                if (flashcard == null || !retainedIds.add(cardId)) {
                    throw new IllegalArgumentException("Flashcard không thuộc bộ thẻ này.");
                }
            }

            flashcard.setLessonId(form.getLessonId());
            flashcard.setVocabulary(required(cardForm.getVocabulary(), "Thuật ngữ"));
            flashcard.setMeaning(required(cardForm.getMeaning(), "Định nghĩa"));
            flashcard.setReading(optional(cardForm.getReading()));
            flashcard.setExampleSentence(optional(cardForm.getExampleSentence()));
            flashcard.setFrontContent(flashcard.getVocabulary());
            flashcard.setBackContent(flashcard.getMeaning());
            flashcard.setJlptLevel(optional(form.getJlptLevel()));
            flashcard.setCustomDeckName(deckName);
            flashcard.setCustom(existingCards.get(0).isCustom());

            if (cardId != null && !flashcardRepository.update(flashcard)) {
                throw new IllegalArgumentException("Flashcard đã bị xóa hoặc không còn tồn tại.");
            }
        }

        for (ManagerFlashcard card : existingCards) {
            if (!retainedIds.contains(card.getFlashcardId()) && !flashcardRepository.delete(card.getFlashcardId())) {
                throw new IllegalArgumentException("Flashcard đã bị xóa hoặc không còn tồn tại.");
            }
        }
        flashcardRepository.insertAll(newCards);
        return form.getCards().size();
    }

    @Transactional
    public ManagerFlashcard updateFlashcard(long flashcardId, ManagerFlashcardForm form) {
        ManagerFlashcard flashcard = flashcardRepository.findById(flashcardId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy flashcard cần cập nhật."));
        requireEditable(flashcard);
        requireLesson(form.getLessonId());
        flashcard.setLessonId(form.getLessonId());
        flashcard.setVocabulary(required(form.getVocabulary(), "Từ vựng"));
        flashcard.setMeaning(required(form.getMeaning(), "Nghĩa của từ"));
        flashcard.setFrontContent(optional(form.getFrontContent()));
        flashcard.setBackContent(optional(form.getBackContent()));
        flashcard.setReading(optional(form.getReading()));
        flashcard.setExampleSentence(optional(form.getExampleSentence()));
        flashcard.setJlptLevel(optional(form.getJlptLevel()));
        flashcard.setReviewStatus(optional(form.getReviewStatus()));
        flashcard.setCustomDeckName(optional(form.getCustomDeckName()));
        flashcard.setCustom(flashcard.getCreatorId() != null && form.isCustom());
        if (!flashcardRepository.update(flashcard)) {
            throw new IllegalArgumentException("Flashcard đã bị xóa hoặc không còn tồn tại.");
        }
        return flashcard;
    }

    private void requireLesson(Long lessonId) {
        if (lessonId == null || !lessonRepository.existsById(lessonId)) {
            throw new IllegalArgumentException("Bài học đã chọn không tồn tại. Vui lòng chọn lại.");
        }
    }

    private String required(String value, String fieldName) {
        String cleaned = value == null ? "" : value.trim();
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " không được để trống.");
        }
        return cleaned;
    }

    private String optional(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.trim();
        return cleaned.isEmpty() ? null : cleaned;
    }
}
