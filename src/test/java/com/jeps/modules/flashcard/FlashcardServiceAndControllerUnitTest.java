package com.jeps.modules.flashcard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.controller.FlashcardController;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.dto.FlashcardReviewRequest;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.flashcard.service.FlashcardServiceImpl;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FlashcardServiceAndControllerUnitTest {

    @Mock private FlashcardRepository flashcardRepository;
    @Mock private LessonRepository lessonRepository;
    @Mock private UserRepository userRepository;

    private FlashcardServiceImpl flashcardService;
    private FlashcardController flashcardController;
    private Flashcard sysCard;
    private Flashcard userCard;
    private Flashcard otherUserCard;

    @BeforeEach
    void setUp() {
        flashcardService = new FlashcardServiceImpl(flashcardRepository, lessonRepository);
        flashcardController = new FlashcardController(flashcardService, lessonRepository, new ObjectMapper());
        try {
            var field = FlashcardController.class.getDeclaredField("userRepository");
            field.setAccessible(true);
            field.set(flashcardController, userRepository);
        } catch (Exception ignored) {}

        sysCard = Flashcard.builder().flashcardId(1L).lessonId(10L).vocabulary("桜").reading("さくら").meaning("Hoa anh đào")
                .jlptLevel("N4").reviewStatus("NEW").isCustom(false).creatorId(null).build();
        userCard = Flashcard.builder().flashcardId(2L).lessonId(10L).vocabulary("猫").reading("ねこ").meaning("Mèo")
                .jlptLevel("N5").reviewStatus("REVIEWING").isCustom(true).creatorId(100L).customDeckName("MyDeck").build();
        otherUserCard = Flashcard.builder().flashcardId(3L).vocabulary("犬").meaning("Chó")
                .jlptLevel("N5").reviewStatus("MASTERED").isCustom(true).creatorId(200L).customDeckName("OtherDeck").build();
    }

    @Test
    void crudAndReviewStatus_allBranches() {
        when(flashcardRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        Flashcard created = flashcardService.createFlashcard(
                FlashcardRequest.builder().vocabulary("水").meaning("Nước").build(), 100L);
        assertThat(created.getJlptLevel()).isEqualTo("N4");
        assertThat(created.getIsCustom()).isTrue();

        when(flashcardRepository.findById(2L)).thenReturn(Optional.of(userCard));
        Flashcard updated = flashcardService.updateFlashcard(2L,
                FlashcardRequest.builder().vocabulary("猫2").meaning("Mèo2").customDeckName("MyDeck2").jlptLevel("N4").reviewStatus("MASTERED").build());
        assertThat(updated.getVocabulary()).isEqualTo("猫2");

        Flashcard fallback = flashcardService.updateReviewStatus(2L, "UNKNOWN");
        assertThat(fallback.getReviewStatus()).isEqualTo("REVIEWING");

        flashcardService.deleteFlashcard(2L);
        verify(flashcardRepository).delete(userCard);
    }

    @Test
    void statisticsAndDecks_scopedAndFiltered() {
        Course course = Course.builder().id(1L).level("N4").build();
        Lesson lesson = Lesson.builder().course(course).title("L1").sectionName("Ch1").build();
        lesson.setId(10L);
        when(flashcardRepository.findAll()).thenReturn(List.of(sysCard, userCard, otherUserCard));
        when(lessonRepository.findAllById(any())).thenReturn(List.of(lesson));

        Map<String, Long> stats = flashcardService.getStatistics(100L);
        assertThat(stats.get("total")).isEqualTo(2L);
        assertThat(stats.get("new")).isEqualTo(1L);
        assertThat(stats.get("reviewing")).isEqualTo(1L);

        assertThat(flashcardService.getSystemFlashcardDecks(null, "ALL")).hasSize(1);
        assertThat(flashcardService.getUserFlashcardDecks("MyDeck", "N5", 100L)).hasSize(1);
    }

    @Test
    void practiceAndDeckManagement() {
        when(flashcardRepository.findByCustomDeckName("MyDeck")).thenReturn(List.of());
        when(flashcardRepository.findByCustomDeckNameIgnoreCase("MyDeck")).thenReturn(List.of(userCard));
        assertThat(flashcardService.getPracticeFlashcards(null, null, "MyDeck", 1)).hasSize(1);

        when(flashcardRepository.searchFlashcards(null, "N5", null, null)).thenReturn(List.of(sysCard, userCard, otherUserCard));
        assertThat(flashcardService.getPracticeFlashcards("N5", null, null, 2)).hasSize(2);

        when(flashcardRepository.findByCustomDeckName("MyDeck")).thenReturn(List.of(userCard));
        assertThat(flashcardService.updateDeckInfo("MyDeck", "NewDeck", "N3", 100L)).isEqualTo(1);

        when(flashcardRepository.findByCustomDeckNameIgnoreCase("MyDeck")).thenReturn(List.of(userCard, sysCard));
        assertThat(flashcardService.getDeckCards("MyDeck", 100L)).hasSize(1);

        when(flashcardRepository.findById(2L)).thenReturn(Optional.of(userCard));
        when(flashcardRepository.findById(1L)).thenReturn(Optional.of(sysCard));
        int saved = flashcardService.saveFullDeck("MyDeck", "NewDeck", "N4", 10L, 100L,
                List.of(
                        FlashcardRequest.builder().flashcardId(2L).vocabulary("V1").meaning("M1").build(),
                        FlashcardRequest.builder().vocabulary("V2").meaning("M2").build()
                ),
                List.of(1L));
        assertThat(saved).isEqualTo(2);
        verify(flashcardRepository, never()).delete(sysCard);

        assertThat(flashcardService.deleteDeck("MyDeck", 100L)).isEqualTo(1);
    }

    @Test
    void controller_ownershipChecksAndEndpoints() {
        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(100L);
        var auth = new TestingAuthenticationToken("u@jeps.edu.vn", "pw");
        when(userRepository.findByEmailIgnoreCase("u@jeps.edu.vn")).thenReturn(Optional.of(u));

        // System card or other user card -> 403
        when(flashcardRepository.findById(1L)).thenReturn(Optional.of(sysCard));
        assertThatThrownBy(() -> flashcardController.editForm(1L, auth, new ExtendedModelMap()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(flashcardRepository.findById(3L)).thenReturn(Optional.of(otherUserCard));
        assertThatThrownBy(() -> flashcardController.delete(3L, auth, new RedirectAttributesModelMap()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Unauthenticated -> 401
        assertThatThrownBy(() -> flashcardController.editForm(2L, null, new ExtendedModelMap()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        // Owner -> success
        when(flashcardRepository.findById(2L)).thenReturn(Optional.of(userCard));
        when(flashcardRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        var req = FlashcardRequest.builder().vocabulary("V").meaning("M").build();
        assertThat(flashcardController.editSubmit(2L, req, new BeanPropertyBindingResult(req, "flashcardRequest"),
                auth, new ExtendedModelMap(), new RedirectAttributesModelMap())).isEqualTo("redirect:/flashcards/2");
        assertThat(flashcardController.delete(2L, auth, new RedirectAttributesModelMap())).isEqualTo("redirect:/flashcards");

        // Review AJAX
        var rev = new FlashcardReviewRequest(2L, "MASTERED");
        assertThat(flashcardController.updateReviewStatus(rev).getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}

