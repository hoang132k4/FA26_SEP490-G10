package com.jeps.unittest;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.dto.FlashcardDeckDto;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.entity.UserFlashcardProgress;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.flashcard.repository.UserFlashcardProgressRepository;
import com.jeps.modules.flashcard.service.FlashcardServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Report 5.1 – sheet LearnerFlashcardService: flashcard decks of the learner (system decks by lesson/level, personal decks),
 * search/level filter, progress counts and deck editing. Each test carries its report row in the "// @" lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerFlashcardDeckTest {

    @Mock FlashcardRepository cards;
    @Mock LessonRepository lessons;
    @Mock UserFlashcardProgressRepository progress;
    @Mock CourseRegistrationRepository registrations;
    FlashcardServiceImpl service;
    final List<Flashcard> all = new ArrayList<>();
    final List<Lesson> lessonRows = new ArrayList<>();
    final List<UserFlashcardProgress> progressRows = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new FlashcardServiceImpl(cards, lessons, progress);
        when(cards.findAll()).thenAnswer(i -> new ArrayList<>(all));
        when(lessons.findAllById(any())).thenAnswer(i -> {
            Collection<Long> ids = i.getArgument(0);
            return lessonRows.stream().filter(l -> ids.contains(l.getId())).toList();
        });
        when(cards.findByCreatorIdOrderByFlashcardId(anyLong())).thenAnswer(i -> all.stream()
                .filter(c -> i.getArgument(0).equals(c.getCreatorId())).toList());
        when(cards.findForListing(any(), anyLong())).thenAnswer(i -> {
            Collection<Long> ids = i.getArgument(0);
            return all.stream().filter(c -> i.getArgument(1).equals(c.getCreatorId())
                    || c.getLessonId() != null && ids.contains(c.getLessonId())).toList();
        });
        when(lessons.findWithCourseByCourseIds(any())).thenAnswer(i -> new ArrayList<>(lessonRows));
        when(progress.findByUserIdAndFlashcardIdIn(anyLong(), any())).thenAnswer(i -> new ArrayList<>(progressRows));
        when(progress.findByUserId(anyLong())).thenAnswer(i -> new ArrayList<>(progressRows));
    }

    @Test
    void scopedListsPreserveOwnershipAndAvoidFullScans() {
        enrolled(10, 1L, "ACTIVE", 2L, "COMPLETED");
        lesson(11, "A", "N5", 1, null, null);
        lesson(12, "B", "N5", 2, null, null).setStatus("INACTIVE");
        lesson(13, "C", "N5", 3, null, null);
        lesson(14, "D", "N5", 2, null, null).getCourse().setStatus("DRAFT");
        system(1, 11L, "N5", "一");
        system(2, 11L, "N5", "二").setCreatorRole("MANAGER");
        system(3, 12L, "N5", "三");
        system(4, 13L, "N5", "四");
        system(5, 14L, "N5", "五");
        system(6, null, "N5", "六");
        personal(7, 10L, "A", null, "N5");
        personal(8, 10L, "A", 13L, "N5");
        personal(9, 20L, "B", 11L, "N5");
        personal(10, null, "C", 11L, "N5");
        var decks = service.getSystemFlashcardDecks(null, null, 10L);
        assertThat(decks).extracting(FlashcardDeckDto::getLessonId).containsExactly(11L);
        assertThat(decks.get(0).getCards()).extracting(Flashcard::getFlashcardId).containsExactly(1L, 2L);
        assertThat(service.getStatistics(10L)).containsEntry("total", 4L);
        assertThat(service.getUserFlashcardDecks(null, null, 10L)).isNotEmpty();
        verify(registrations, org.mockito.Mockito.times(2)).findByUserIdWithCourse(10L);
        verify(cards, never()).findAll();
        verify(lessons, never()).findAll();
    }

    // ---------- fixtures ----------

    private com.jeps.modules.flashcard.controller.FlashcardController controller() {
        var controller = new com.jeps.modules.flashcard.controller.FlashcardController(service, lessons,
                new com.fasterxml.jackson.databind.ObjectMapper());
        ReflectionTestUtils.setField(controller, "flashcardRepository", cards);
        return controller;
    }

    private final org.springframework.security.core.Authentication learner = com.jeps.unittest.support.Fx.auth(
            10, "learner@test.vn", com.jeps.common.constants.RoleEnum.LEARNER);

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"PENDING_PAYMENT", "DRAFT", "HIDDEN", "NONE"})
    void blockedCourseCardsCannotBeOpenedEvenInPreview(String state) throws Exception {
        Lesson l = lesson(11, "A", "N5", 1, null, null);
        l.setIsFreePreview(true);
        l.setStatus(state.equals("HIDDEN") ? "INACTIVE" : "ACTIVE");
        l.getCourse().setStatus(state.equals("DRAFT") ? "DRAFT" : "PUBLISHED");
        if (state.equals("NONE")) enrolled(10);
        else enrolled(10, 1L, state.equals("PENDING_PAYMENT") ? state : "ACTIVE");
        when(cards.findById(1L)).thenReturn(java.util.Optional.of(system(1, 11L, "N5", "一")));
        var mvc = com.jeps.unittest.support.Mvc.of(controller());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/flashcards/1").principal(learner))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }

    @Test
    void cannotWriteProgressForRestrictedCard() {
        enrolled(10);
        when(cards.findById(1L)).thenReturn(java.util.Optional.of(system(1, 11L, "N5", "一")));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.updateReviewStatus(1L, "MASTERED", 10L))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        org.mockito.Mockito.verifyNoInteractions(progress);
    }

    @Test
    void namedDeckAndListRespectHiddenLessonsAndDraftCourses() {
        enrolled(10, 1L, "ACTIVE", 2L, "COMPLETED", 3L, "ACTIVE");
        lesson(11, "A", "N5", 1, null, null).setStatus("INACTIVE");
        lesson(21, "B", "N5", 2, null, null).getCourse().setStatus("ARCHIVED");
        lesson(31, "C", "N5", 3, null, null).getCourse().setStatus("DRAFT");
        system(1, 11L, "N5", "一");
        system(2, 21L, "N5", "二");
        system(3, 31L, "N5", "三");
        system(4, 41L, "N5", "四");
        personal(5, 10L, "Mine", 11L, "N5");
        personal(6, 20L, "Other", 11L, "N5");
        when(cards.findByCustomDeckName("A")).thenReturn(all);
        assertThat(service.getPracticeFlashcards(null, null, "A", 20, 10L))
                .extracting(Flashcard::getFlashcardId).containsExactlyInAnyOrder(2L, 5L);
        assertThat(service.getSystemFlashcardDecks(null, null, 10L)).extracting(FlashcardDeckDto::getLessonId)
                .containsExactly(21L);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void reviewFiltersBeforeLimitAndFallback(boolean reviewing) {
        enrolled(10, 1L, "ACTIVE");
        lesson(11, "A", "N5", 1, null, null).setStatus("INACTIVE");
        lesson(12, "B", "N5", 1, null, null);
        Flashcard hidden = system(1, 11L, "N5", "一");
        Flashcard visible = system(2, 12L, "N5", "二");
        when(cards.findReviewingByCourseId(1L, 10L)).thenReturn(reviewing ? List.of(hidden, visible) : List.of(hidden));
        when(cards.findUnmasteredByCourseId(1L, 10L)).thenReturn(List.of(hidden, visible));
        var model = new org.springframework.ui.ExtendedModelMap();
        controller().practice(null, null, null, 1L, true, "flashcard", 1, learner, model);
        assertThat(model.get("cards")).isEqualTo(List.of(visible));
    }

    private Flashcard system(long id, Long lessonId, String level, String vocab) {
        Flashcard f = Flashcard.builder().flashcardId(id).lessonId(lessonId).isCustom(false).vocabulary(vocab)
                .meaning("nghĩa " + id).reading("よみ" + id).jlptLevel(level).build();
        all.add(f);
        return f;
    }

    private Flashcard personal(long id, Long creator, String deck, Long lessonId, String level) {
        Flashcard f = Flashcard.builder().flashcardId(id).creatorId(creator).customDeckName(deck).lessonId(lessonId)
                .isCustom(true).vocabulary("語" + id).meaning("nghĩa " + id).jlptLevel(level).build();
        all.add(f);
        return f;
    }

    private Lesson lesson(long id, String title, String courseLevel, long courseId, String description, String section) {
        Lesson l = Lesson.builder().title(title).description(description).sectionName(section)
                .course(Course.builder().id(courseId).level(courseLevel).build()).build();
        l.setId(id);
        lessonRows.add(l);
        return l;
    }

    private void status(long userId, long cardId, String status) {
        UserFlashcardProgress p = new UserFlashcardProgress();
        p.setUserId(userId);
        p.setFlashcardId(cardId);
        p.setReviewStatus(status);
        progressRows.add(p);
    }

    private static FlashcardDeckDto deck(List<FlashcardDeckDto> decks, String id) {
        return decks.stream().filter(d -> id.equals(d.getDeckId())).findFirst().orElseThrow();
    }

    private void enrolled(long userId, Object... courseAndStatus) {
        List<CourseRegistration> regs = new ArrayList<>();
        for (int i = 0; i < courseAndStatus.length; i += 2) {
            regs.add(CourseRegistration.builder().course(Course.builder().id((Long) courseAndStatus[i]).build())
                    .status((String) courseAndStatus[i + 1]).build());
        }
        regs.add(null);
        regs.add(CourseRegistration.builder().build());
        when(registrations.findByUserIdWithCourse(userId)).thenReturn(regs);
        ReflectionTestUtils.setField(service, "courseRegistrationRepository", registrations);
    }

    // ---------- getSystemFlashcardDecks ----------

    // @G getSystemFlashcardDecks(String keyword, String level, Long currentUserId)
    // @T Normal
    // @P System cards: #1, #2 of lesson #11 ("Bài 1", course level N4, section "Chào hỏi"), #3 of lesson #99 (deleted, card level N3), #4 and #5 without lesson (N5 and no level); personal card #6 of user 10; learner #10 has #1 MASTERED, #2 REVIEWING
    // @I keyword=null, level=null, currentUserId=10 (no registration filter configured)
    // @E Return: 4 decks sorted N5, N4, N4, N3: "Gói từ vựng tổng hợp N5", lesson-11 "Gói từ vựng: Bài 1" (N4, icon bi-brightness-high-fill, topic "Chào hỏi", 2 cards, 1 mastered, 1 reviewing, mastery 50), general-n4 for card without level, lesson-99 "Gói từ vựng chuyên đề #99" (N3, lessonTitle "Bài học #99", default description); personal card excluded
    @Test
    @DisplayName("UTC_LFS_012 system decks grouped by lesson and level")
    void UTC_LFS_012() {
        lesson(11, "Bài 1", "N4", 1, null, "Chào hỏi");
        system(1, 11L, "N5", "こんにちは");
        system(2, 11L, "N5", "さようなら");
        system(3, 99L, "N3", "経済");
        system(4, null, "N5", "水");
        system(5, null, null, "火");
        personal(6, 10L, "Sổ tay", null, "N5");
        status(10, 1, "mastered");
        status(10, 2, "REVIEWING");
        List<FlashcardDeckDto> decks = service.getSystemFlashcardDecks(null, null, 10L);
        assertThat(decks).extracting(FlashcardDeckDto::getDeckId).containsExactly("general-n5", "lesson-11", "general-n4", "lesson-99");
        FlashcardDeckDto l11 = deck(decks, "lesson-11");
        assertThat(l11.getTitle()).isEqualTo("Gói từ vựng: Bài 1");
        assertThat(l11.getJlptLevel()).isEqualTo("N4");
        assertThat(l11.getIconClass()).isEqualTo("bi-brightness-high-fill");
        assertThat(l11.getTopicName()).isEqualTo("Chào hỏi");
        assertThat(l11.getTotalCards()).isEqualTo(2);
        assertThat(l11.getMasteredCount()).isEqualTo(1);
        assertThat(l11.getReviewingCount()).isEqualTo(1);
        assertThat(l11.getMasteryRate()).isEqualTo(50);
        assertThat(l11.getDeckType()).isEqualTo("SYSTEM");
        FlashcardDeckDto l99 = deck(decks, "lesson-99");
        assertThat(l99.getTitle()).isEqualTo("Gói từ vựng chuyên đề #99");
        assertThat(l99.getLessonTitle()).isEqualTo("Bài học #99");
        assertThat(l99.getIconClass()).isEqualTo("bi-briefcase-fill");
        assertThat(l99.getDescription()).isEqualTo("Tổng hợp các thẻ ghi nhớ từ vựng, Hán tự và ví dụ mẫu chuẩn giáo trình JLPT.");
        assertThat(deck(decks, "general-n5").getTitle()).isEqualTo("Gói từ vựng tổng hợp N5");
        assertThat(deck(decks, "general-n5").getNewCount()).isEqualTo(1);
    }

    // @G getSystemFlashcardDecks(String keyword, String level, Long currentUserId)
    // @T Normal
    // @P Learner #10 has an ACTIVE registration in course #1 and a CANCELLED one in course #2; lesson #11 (course #1, N5, description "Mô tả bài 1"), lesson #21 (course #2, N2); system cards #1 (lesson #11), #2 (lesson #21), #3 (no lesson)
    // @I keyword=null, level=null, currentUserId=10
    // @E Return: only deck lesson-11 (cards of enrolled courses); the card without a lesson still opens directly
    @Test
    @DisplayName("UTC_LFS_013 system decks only from enrolled courses")
    void UTC_LFS_013() {
        lesson(11, "Bài 1", "N5", 1, "Mô tả bài 1", null);
        lesson(21, "Bài 21", "N2", 2, null, null);
        system(1, 11L, "N5", "一");
        system(2, 21L, "N2", "二");
        system(3, null, "N5", "三");
        enrolled(10, 1L, "active", 2L, "CANCELLED");
        List<FlashcardDeckDto> decks = service.getSystemFlashcardDecks(null, null, 10L);
        assertThat(decks).extracting(FlashcardDeckDto::getDeckId).containsExactly("lesson-11");
        assertThat(service.accessibleCards(all, 10L)).extracting(Flashcard::getFlashcardId).containsExactly(1L, 3L);
        assertThat(deck(decks, "lesson-11").getDescription()).isEqualTo("Mô tả bài 1");
        assertThat(deck(decks, "lesson-11").getIconClass()).isEqualTo("bi-flower1");
        assertThat(deck(decks, "lesson-11").getTopicName()).isEqualTo("Chủ đề bài học");
    }

    // @G getSystemFlashcardDecks(String keyword, String level, Long currentUserId)
    // @T Boundary
    // @P Learner #10 has no ACTIVE or COMPLETED registration; system cards #1 (lesson #11), #2 (no lesson)
    // @I keyword=null, level=null, currentUserId=10
    // @E Return: empty list; lessons are not loaded
    @Test
    @DisplayName("UTC_LFS_014 no enrolled course gives no system deck")
    void UTC_LFS_014() {
        system(1, 11L, "N5", "一");
        system(2, null, "N5", "二");
        enrolled(10, 1L, "CANCELLED");
        assertThat(service.getSystemFlashcardDecks(null, null, 10L)).isEmpty();
        verify(lessons, never()).findAll();
    }

    // @G getSystemFlashcardDecks(String keyword, String level, Long currentUserId)
    // @T Normal
    // @P Visitor (no user); system cards: #1 "水" (N5, no lesson), #2 "経済" (N3, no lesson, reading "けいざい"), #3 legacy custom card without creator (N5); lesson #11 N1 with card #4, lesson #12 course level "N6" with card #5
    // @I (1) keyword=" けいざい ", level="all"; (2) keyword=null, level=" n5 "; (3) keyword=null, level=null
    // @E Return: (1) only general-n3 (match on reading); (2) only general-n5 with 1 card (legacy card hidden, all NEW); (3) lesson-11 icon bi-trophy-fill, lesson-12 icon bi-card-text and sorted last
    @Test
    @DisplayName("UTC_LFS_015 system decks keyword and level filter")
    void UTC_LFS_015() {
        system(1, null, "N5", "水");
        Flashcard f2 = system(2, null, "N3", "経済");
        f2.setReading("けいざい");
        all.add(Flashcard.builder().flashcardId(3L).isCustom(true).vocabulary("旧").meaning("cũ").jlptLevel("N5").build());
        lesson(11, "Bài N1", "N1", 1, null, null);
        lesson(12, "Bài lạ", "N6", 1, null, null);
        system(4, 11L, "N1", "四");
        system(5, 12L, "N1", "五");
        assertThat(service.getSystemFlashcardDecks(" けいざい ", "all", null)).extracting(FlashcardDeckDto::getDeckId)
                .containsExactly("general-n3");
        List<FlashcardDeckDto> n5 = service.getSystemFlashcardDecks(null, " n5 ", null);
        assertThat(n5).extracting(FlashcardDeckDto::getDeckId).containsExactly("general-n5");
        assertThat(n5.get(0).getTotalCards()).isEqualTo(1);
        assertThat(n5.get(0).getNewCount()).isEqualTo(1);
        List<FlashcardDeckDto> every = service.getSystemFlashcardDecks(null, null, null);
        assertThat(deck(every, "lesson-11").getIconClass()).isEqualTo("bi-trophy-fill");
        assertThat(deck(every, "lesson-12").getIconClass()).isEqualTo("bi-card-text");
        assertThat(every.get(every.size() - 1).getDeckId()).isEqualTo("lesson-12");
        verify(progress, never()).findByUserIdAndFlashcardIdIn(anyLong(), any());
    }

    // @G getSystemFlashcardDecks(String keyword, String level, Long currentUserId)
    // @T Normal
    // @P System decks: lesson #11 "Bài Chào hỏi" (N5) with card "こんにちは", general N4 deck with card meaning "trường học"
    // @I (1) keyword="chào"; (2) keyword="TRƯỜNG"; (3) keyword="xyz"
    // @E Return: (1) lesson-11 (match on title); (2) general-n4 (match on card meaning); (3) empty list
    @Test
    @DisplayName("UTC_LFS_016 system deck keyword on title and card")
    void UTC_LFS_016() {
        lesson(11, "Bài Chào hỏi", "N5", 1, null, null);
        system(1, 11L, "N5", "こんにちは");
        Flashcard school = system(2, null, "N4", "学校");
        school.setMeaning("trường học");
        assertThat(service.getSystemFlashcardDecks("chào", null, null)).extracting(FlashcardDeckDto::getDeckId).containsExactly("lesson-11");
        assertThat(service.getSystemFlashcardDecks("TRƯỜNG", null, null)).extracting(FlashcardDeckDto::getDeckId).containsExactly("general-n4");
        assertThat(service.getSystemFlashcardDecks("xyz", null, null)).isEmpty();
    }

    // ---------- getUserFlashcardDecks ----------

    // @G getUserFlashcardDecks(String keyword, String level, Long currentUserId)
    // @T Normal
    // @P Learner #10 cards: #1, #2 in deck " Sổ tay N3 " (N3), #3 without deck in lesson #11 "Bài 1", #4 without deck in lesson #99 (deleted), #5 without deck and lesson (no level); card #6 of user 20; system card #7; #1 MASTERED
    // @I keyword=null, level=null, currentUserId=10
    // @E Return: 4 USER decks titled "Sổ tay N3" (2 cards, mastery 50), "Gói bài học: Bài 1", "Gói bài học #99", "Sổ tay từ vựng tự do N4"; ids user-deck-1..4; all custom with creatorId 10; sorted by level (N5 first, N3 last)
    @Test
    @DisplayName("UTC_LFS_017 personal decks grouped by name")
    void UTC_LFS_017() {
        lesson(11, "Bài 1", "N5", 1, null, null);
        personal(1, 10L, " Sổ tay N3 ", null, "N3");
        personal(2, 10L, "Sổ tay N3", null, "N3");
        personal(3, 10L, null, 11L, "N5");
        personal(4, 10L, " ", 99L, "N5");
        personal(5, 10L, null, null, null);
        personal(6, 20L, "Của người khác", null, "N5");
        system(7, null, "N5", "水");
        status(10, 1, "MASTERED");
        List<FlashcardDeckDto> decks = service.getUserFlashcardDecks(null, null, 10L);
        assertThat(decks).extracting(FlashcardDeckDto::getTitle)
                .containsExactly("Gói bài học: Bài 1", "Gói bài học #99", "Sổ tay từ vựng tự do N4", "Sổ tay N3");
        FlashcardDeckDto notebook = decks.get(3);
        assertThat(notebook.getDeckId()).isEqualTo("user-deck-1");
        assertThat(notebook.getTotalCards()).isEqualTo(2);
        assertThat(notebook.getMasteryRate()).isEqualTo(50);
        assertThat(notebook.getJlptLevel()).isEqualTo("N3");
        assertThat(decks).allSatisfy(d -> {
            assertThat(d.getDeckType()).isEqualTo("USER");
            assertThat(d.isCustom()).isTrue();
            assertThat(d.getCreatorId()).isEqualTo(10L);
        });
        assertThat(decks.get(0).getLessonId()).isEqualTo(11L);
    }

    // @G getUserFlashcardDecks(String keyword, String level, Long currentUserId)
    // @T Boundary
    // @P Learner #10 has personal cards in deck "Kanji N2" (N2) and "Ngữ pháp N5" (N5), none linked to lessons
    // @I (1) currentUserId=null; (2) keyword="kanji", currentUserId=10; (3) level="N5", currentUserId=10
    // @E Return: (1) empty list; (2) only "Kanji N2"; (3) only "Ngữ pháp N5"; lessons are never loaded
    @Test
    @DisplayName("UTC_LFS_018 personal decks filter and visitor")
    void UTC_LFS_018() {
        personal(1, 10L, "Kanji N2", null, "N2");
        personal(2, 10L, "Ngữ pháp N5", null, "N5");
        assertThat(service.getUserFlashcardDecks(null, null, null)).isEmpty();
        assertThat(service.getUserFlashcardDecks("kanji", null, 10L)).extracting(FlashcardDeckDto::getTitle).containsExactly("Kanji N2");
        assertThat(service.getUserFlashcardDecks(null, "N5", 10L)).extracting(FlashcardDeckDto::getTitle).containsExactly("Ngữ pháp N5");
        verify(lessons, never()).findAllById(any());
    }

    // ---------- deck editing ----------

    // @G updateDeckInfo(String oldDeckName, String newDeckName, String newJlptLevel, Long creatorId)
    // @T Normal
    // @P Deck "Sổ tay" has cards #1, #2 of learner #10 and #3 of learner #20
    // @I (1) oldDeckName=" Sổ tay ", newDeckName=" Sổ tay mới ", newJlptLevel=" N3 ", creatorId=10; (2) oldDeckName="Sổ tay", newDeckName=" ", newJlptLevel=null, creatorId=20
    // @E Return: (1) 2; cards #1, #2 renamed "Sổ tay mới" and level N3, card #3 unchanged; (2) 1, card #3 keeps its name and level
    @Test
    @DisplayName("UTC_LFS_019 rename personal deck")
    void UTC_LFS_019() {
        Flashcard c1 = personal(1, 10L, "Sổ tay", null, "N5");
        Flashcard c2 = personal(2, 10L, "Sổ tay", null, "N5");
        Flashcard c3 = personal(3, 20L, "Sổ tay", null, "N5");
        when(cards.findByCustomDeckName("Sổ tay")).thenAnswer(i -> List.of(c1, c2, c3));
        assertThat(service.updateDeckInfo(" Sổ tay ", " Sổ tay mới ", " N3 ", 10L)).isEqualTo(2);
        assertThat(List.of(c1, c2)).allSatisfy(c -> {
            assertThat(c.getCustomDeckName()).isEqualTo("Sổ tay mới");
            assertThat(c.getJlptLevel()).isEqualTo("N3");
        });
        assertThat(c3.getCustomDeckName()).isEqualTo("Sổ tay");
        assertThat(service.updateDeckInfo("Sổ tay", " ", null, 20L)).isEqualTo(1);
        assertThat(c3.getCustomDeckName()).isEqualTo("Sổ tay");
        assertThat(c3.getJlptLevel()).isEqualTo("N5");
        verify(cards, org.mockito.Mockito.times(2)).saveAll(anyList());
    }

    // @G updateDeckInfo(String oldDeckName, String newDeckName, String newJlptLevel, Long creatorId)
    // @T Boundary
    // @P No precondition
    // @I oldDeckName=" " (blank), newDeckName="Mới", creatorId=10
    // @E Return: 0; the repository is not searched
    @Test
    @DisplayName("UTC_LFS_020 rename deck with blank name")
    void UTC_LFS_020() {
        assertThat(service.updateDeckInfo(" ", "Mới", "N4", 10L)).isZero();
        verify(cards, never()).findByCustomDeckName(anyString());
    }

    // @G getDeckCards(String deckName, Long creatorId)
    // @T Normal
    // @P Deck "sổ tay" (case-insensitive) has cards #5, #2 of learner #10, a card without id of learner #10 and card #3 of learner #20; learner #10 marked #2 MASTERED
    // @I deckName="SỔ TAY", creatorId=10
    // @E Return: cards of learner #10 sorted by id #2, #5, then the card without id; #2 status MASTERED, #5 NEW
    @Test
    @DisplayName("UTC_LFS_021 personal deck cards sorted")
    void UTC_LFS_021() {
        Flashcard c5 = personal(5, 10L, "sổ tay", null, "N5");
        Flashcard c2 = personal(2, 10L, "sổ tay", null, "N5");
        Flashcard noId = Flashcard.builder().creatorId(10L).isCustom(true).customDeckName("sổ tay").build();
        Flashcard other = personal(3, 20L, "sổ tay", null, "N5");
        when(cards.findByCustomDeckNameIgnoreCase(eq("SỔ TAY"))).thenReturn(List.of(c5, noId, other, c2));
        status(10, 2, "MASTERED");
        List<Flashcard> result = service.getDeckCards("SỔ TAY", 10L);
        assertThat(result).containsExactly(c2, c5, noId);
        assertThat(c2.getReviewStatus()).isEqualTo("MASTERED");
        assertThat(c5.getReviewStatus()).isEqualTo("NEW");
    }

    // @G deleteDeck(String deckName, Long creatorId)
    // @T Boundary
    // @P Deck "Trống" has only a card of learner #20
    // @I deckName="Trống", creatorId=10
    // @E Return: 0; nothing is deleted
    @Test
    @DisplayName("UTC_LFS_022 delete deck with no own card")
    void UTC_LFS_022() {
        Flashcard other = personal(3, 20L, "Trống", null, "N5");
        when(cards.findByCustomDeckNameIgnoreCase("Trống")).thenReturn(List.of(other));
        assertThat(service.deleteDeck("Trống", 10L)).isZero();
        verify(cards, never()).deleteAll(anyList());
    }
}
