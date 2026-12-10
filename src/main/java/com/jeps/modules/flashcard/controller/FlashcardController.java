package com.jeps.modules.flashcard.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.dto.FlashcardDeckDto;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.dto.FlashcardReviewRequest;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.service.FlashcardService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.*;

@Slf4j
@Controller
@RequestMapping("/flashcards")
@RequiredArgsConstructor
public class FlashcardController {

    private final FlashcardService flashcardService;
    private final LessonRepository lessonRepository;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.user.repository.UserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.flashcard.repository.FlashcardRepository flashcardRepository;
    /**
     * 1. View Flashcard List (System Decks vs Learner Decks)
     */
    @GetMapping
    public String list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String level,
            @RequestParam(defaultValue = "system") String tab,
            org.springframework.security.core.Authentication authentication,
            Model model
    ) {
        Long currentUserId = getCurrentUserId(authentication);
        List<FlashcardDeckDto> systemDecks = flashcardService.getSystemFlashcardDecks(keyword, level, currentUserId);
        List<FlashcardDeckDto> userDecks = flashcardService.getUserFlashcardDecks(keyword, level, currentUserId);
        Map<String, Long> stats = flashcardService.getStatistics(currentUserId);

        model.addAttribute("systemDecks", systemDecks);
        model.addAttribute("userDecks", userDecks);
        model.addAttribute("totalSystemDecks", systemDecks.size());
        model.addAttribute("totalUserDecks", userDecks.size());
        model.addAttribute("activeTab", tab != null ? tab : "system");
        model.addAttribute("stats", stats);
        model.addAttribute("keyword", keyword);
        model.addAttribute("selectedLevel", level != null ? level : "ALL");

        return "pages/flashcard/list";
    }

    /**
     * 2. View Flashcard Detail
     */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id,
                         org.springframework.security.core.Authentication authentication,
                         Model model) {
        Flashcard flashcard = flashcardService.getFlashcardById(id);
        Long currentUserId = getCurrentUserId(authentication);
        if (!flashcard.isVisibleTo(currentUserId)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Bạn không có quyền xem thẻ Flashcard riêng tư này.");
        }
        flashcardService.applyUserReviewStatuses(List.of(flashcard), currentUserId);
        Lesson lesson = null;
        if (flashcard.getLessonId() != null) {
            lesson = lessonRepository.findById(flashcard.getLessonId()).orElse(null);
        }

        model.addAttribute("flashcard", flashcard);
        model.addAttribute("lesson", lesson);
        return "pages/flashcard/detail";
    }

    /**
     * 3. Create Flashcard - View Form
     */
    @GetMapping("/create")
    public String createForm(
            @RequestParam(required = false) Long lessonId,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String deckName,
            Model model
    ) {
        FlashcardRequest request = FlashcardRequest.builder()
                .lessonId(lessonId)
                .jlptLevel(level != null && !level.isBlank() ? level : "N4")
                .customDeckName(deckName)
                .reviewStatus("NEW")
                .build();

        List<Lesson> lessons = lessonRepository.findAll();
        if (currentUserId != null) {
            java.util.Set<Long> allowedLessonIds = flashcardService.getSystemFlashcardDecks(null, null, currentUserId)
                    .stream()
                    .map(FlashcardDeckDto::getLessonId)
                    .filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            lessons = lessons.stream()
                    .filter(l -> l != null && allowedLessonIds.contains(l.getId()))
                    .toList();
        }
        model.addAttribute("flashcardRequest", request);
        model.addAttribute("initialDeckName", deckName != null ? deckName : "");
        model.addAttribute("lessons", lessons);
        model.addAttribute("isEdit", false);
        return "pages/flashcard/form";
    }

    /**
     * 3. Create Flashcard - Handle Submit
     */
    @PostMapping("/create")
    public String createSubmit(
            @Valid @ModelAttribute("flashcardRequest") FlashcardRequest request,
            BindingResult bindingResult,
            org.springframework.security.core.Authentication authentication,
            Model model,
            RedirectAttributes redirectAttributes
    ) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("lessons", lessonRepository.findAll());
            model.addAttribute("isEdit", false);
            return "pages/flashcard/form";
        }

        Long creatorId = getCurrentUserId(authentication);
        Flashcard created = flashcardService.createFlashcard(request, creatorId);
        redirectAttributes.addFlashAttribute("successMessage",
                "Tạo thẻ Flashcard mới '" + created.getVocabulary() + "' thành công!");
        return "redirect:/flashcards?tab=user";
    }

    private Flashcard requireOwnedCustomFlashcard(Long id, org.springframework.security.core.Authentication authentication) {
        Long currentUserId = getCurrentUserId(authentication);
        if (currentUserId == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để thực hiện thao tác này.");
        }
        Flashcard flashcard = flashcardService.getFlashcardById(id);
        if (flashcard.getCreatorId() == null || !currentUserId.equals(flashcard.getCreatorId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Bạn không có quyền chỉnh sửa hoặc xóa thẻ Flashcard này.");
        }
        return flashcard;
    }

    /**
     * 4. Update Flashcard - View Form
     */
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long id,
                           org.springframework.security.core.Authentication authentication,
                           Model model) {
        Flashcard flashcard = requireOwnedCustomFlashcard(id, authentication);
        flashcardService.applyUserReviewStatuses(List.of(flashcard), flashcard.getCreatorId());
        FlashcardRequest request = FlashcardRequest.builder()
                .flashcardId(flashcard.getFlashcardId())
                .lessonId(flashcard.getLessonId())
                .customDeckName(flashcard.getCustomDeckName())
                .vocabulary(flashcard.getVocabulary())
                .reading(flashcard.getReading())
                .meaning(flashcard.getMeaning())
                .frontContent(flashcard.getFrontContent())
                .backContent(flashcard.getBackContent())
                .exampleSentence(flashcard.getExampleSentence())
                .jlptLevel(flashcard.getJlptLevel())
                .reviewStatus(flashcard.getReviewStatus())
                .build();

        List<Lesson> lessons = lessonRepository.findAll();
        if (currentUserId != null) {
            java.util.Set<Long> allowedLessonIds = flashcardService.getSystemFlashcardDecks(null, null, currentUserId)
                    .stream()
                    .map(FlashcardDeckDto::getLessonId)
                    .filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            lessons = lessons.stream()
                    .filter(l -> l != null && allowedLessonIds.contains(l.getId()))
                    .toList();
        }
        model.addAttribute("flashcardRequest", request);
        model.addAttribute("flashcardId", id);
        model.addAttribute("lessons", lessons);
        model.addAttribute("isEdit", true);
        return "pages/flashcard/form";
    }

    /**
     * 4. Update Flashcard - Handle Submit
     */
    @PostMapping("/{id}/edit")
    public String editSubmit(
            @PathVariable Long id,
            @Valid @ModelAttribute("flashcardRequest") FlashcardRequest request,
            BindingResult bindingResult,
            org.springframework.security.core.Authentication authentication,
            Model model,
            RedirectAttributes redirectAttributes
    ) {
        requireOwnedCustomFlashcard(id, authentication);
        if (bindingResult.hasErrors()) {
            model.addAttribute("flashcardId", id);
            model.addAttribute("lessons", lessonRepository.findAll());
            model.addAttribute("isEdit", true);
            return "pages/flashcard/form";
        }

        Flashcard updated = flashcardService.updateFlashcard(id, request, getCurrentUserId(authentication));
        redirectAttributes.addFlashAttribute("successMessage",
                "Cập nhật thẻ Flashcard '" + updated.getVocabulary() + "' thành công!");
        return "redirect:/flashcards/" + id;
    }

    /**
     * Delete Flashcard
     */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id,
                         org.springframework.security.core.Authentication authentication,
                         RedirectAttributes redirectAttributes) {
        Flashcard flashcard = requireOwnedCustomFlashcard(id, authentication);
        String vocab = flashcard.getVocabulary();
        flashcardService.deleteFlashcard(id);
        redirectAttributes.addFlashAttribute("successMessage",
                "Đã xóa thẻ Flashcard '" + vocab + "' thành công!");
        return "redirect:/flashcards";
    }

    /**
     * 5. Practice Flashcard - Interactive Study (Quizlet style with Flashcards, Match Game, and Test mode)
     */
    @GetMapping("/practice")
    public String practice(
            @RequestParam(required = false) String level,
            @RequestParam(required = false) Long lessonId,
            @RequestParam(required = false) String deckName,
            @RequestParam(required = false) Long courseId,
            @RequestParam(defaultValue = "false") boolean reviewOnly,
            @RequestParam(defaultValue = "flashcard") String mode,
            @RequestParam(defaultValue = "24") Integer limit,
            org.springframework.security.core.Authentication authentication,
            Model model
    ) {
        Long currentUserId = getCurrentUserId(authentication);
        List<Flashcard> cards;
        if (courseId != null && reviewOnly && flashcardRepository != null) {
            List<Flashcard> reviewing = flashcardRepository.findReviewingByCourseId(courseId, currentUserId);
            cards = !reviewing.isEmpty() ? reviewing : flashcardRepository.findUnmasteredByCourseId(courseId, currentUserId);
            if (limit != null && limit > 0 && cards.size() > limit) {
                cards = cards.subList(0, limit);
            }
            flashcardService.applyUserReviewStatuses(cards, currentUserId);
        } else {
            cards = flashcardService.getPracticeFlashcards(level, lessonId, deckName, limit, currentUserId);
        }
        List<Lesson> lessons = lessonRepository.findAll();
        if (currentUserId != null) {
            java.util.Set<Long> allowedLessonIds = flashcardService.getSystemFlashcardDecks(null, null, currentUserId)
                    .stream()
                    .map(FlashcardDeckDto::getLessonId)
                    .filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            lessons = lessons.stream()
                    .filter(l -> l != null && allowedLessonIds.contains(l.getId()))
                    .toList();
        }

        String cardsJson = "[]";
        try {
            cardsJson = com.jeps.common.util.HtmlSanitizer.escapeJsonForHtmlScript(objectMapper.writeValueAsString(cards));
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize flashcards to JSON: {}", e.getMessage());
        }

        model.addAttribute("cards", cards);
        model.addAttribute("cardsJson", cardsJson);
        model.addAttribute("lessons", lessons);
        model.addAttribute("selectedLevel", level != null ? level : "ALL");
        model.addAttribute("selectedLessonId", lessonId);
        model.addAttribute("totalCards", cards.size());
        model.addAttribute("currentMode", mode);

        return "pages/flashcard/practice";
    }

    /**
     * 6. Match Game Mode (Dedicated URL for Quizlet-style Match Game)
     */
    @GetMapping("/match")
    public String match(
            @RequestParam(required = false) String level,
            @RequestParam(required = false) Long lessonId,
            @RequestParam(required = false) String deckName,
            @RequestParam(defaultValue = "16") Integer limit,
            org.springframework.security.core.Authentication authentication,
            Model model
    ) {
        return practice(level, lessonId, deckName, null, false, "match", limit, authentication, model);
    }

    /**
     * 5. Practice Flashcard - AJAX Update Spaced Repetition Rating
     */
    @PostMapping("/practice/review")
    @ResponseBody
    public ResponseEntity<?> updateReviewStatus(
            @RequestBody FlashcardReviewRequest request,
            org.springframework.security.core.Authentication authentication) {
        if (request == null || request.getFlashcardId() == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Thiếu flashcardId"));
        }
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Vui lòng đăng nhập."));
        }
        Flashcard existing = flashcardService.getFlashcardById(request.getFlashcardId());
        Long currentUserId = getCurrentUserId(authentication);
        // Thẻ chính thức (kể cả bộ thẻ Manager tạo) ai cũng ôn được; chỉ chặn thẻ cá nhân của học viên khác.
        if (!existing.isVisibleTo(currentUserId)) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Bạn không có quyền cập nhật thẻ Flashcard của người khác."));
        }
        Flashcard updated = flashcardService.updateReviewStatus(request.getFlashcardId(), request.getStatus(), currentUserId);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "flashcardId", updated.getFlashcardId(),
                "reviewStatus", updated.getReviewStatus()
        ));
    }

    /**
     * 7. Bulk Import Flashcards (from the Bulk Import form panel)
     * Accepts a JSON payload string of vocabulary entries and creates cards in batch.
     */
    @PostMapping("/import-bulk")
    public String importBulk(
            @RequestParam(name = "payload", required = false) String payload,
            @RequestParam(name = "customDeckName", required = false) String customDeckName,
            @RequestParam(name = "jlptLevel", defaultValue = "N4") String jlptLevel,
            @RequestParam(name = "lessonId", required = false) Long lessonId,
            org.springframework.security.core.Authentication authentication,
            RedirectAttributes redirectAttributes
    ) {
        if (payload == null || payload.isBlank()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không có dữ liệu để nhập. Hãy thử lại.");
            return "redirect:/flashcards/create";
        }

        Long creatorId = getCurrentUserId(authentication);
        int successCount = 0;
        int failCount = 0;

        try {
            // Parse JSON array: [{vocabulary, reading, meaning, exampleSentence}, ...]
            List<Map<String, String>> entries = objectMapper.readValue(payload,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));

            for (Map<String, String> entry : entries) {
                String vocab = entry.getOrDefault("vocabulary", "").trim();
                String meaning = entry.getOrDefault("meaning", "").trim();
                if (vocab.isEmpty() || meaning.isEmpty()) { failCount++; continue; }

                FlashcardRequest req = FlashcardRequest.builder()
                        .vocabulary(vocab)
                        .reading(entry.getOrDefault("reading", ""))
                        .meaning(meaning)
                        .exampleSentence(entry.getOrDefault("exampleSentence", ""))
                        .jlptLevel(jlptLevel)
                        .lessonId(lessonId)
                        .customDeckName(customDeckName != null && !customDeckName.isBlank() ? customDeckName : null)
                        .reviewStatus("NEW")
                        .build();

                try {
                    flashcardService.createFlashcard(req, creatorId);
                    successCount++;
                } catch (Exception ex) {
                    log.warn("Bulk import: failed to create card for '{}': {}", vocab, ex.getMessage());
                    failCount++;
                }
            }
        } catch (Exception ex) {
            log.error("Bulk import: failed to parse payload: {}", ex.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage", "Dữ liệu không hợp lệ. Hãy kiểm tra lại định dạng JSON.");
            return "redirect:/flashcards/create";
        }

        if (successCount > 0) {
            String msg = "Đã nhập thành công " + successCount + " thẻ Flashcard!";
            if (failCount > 0) msg += " (" + failCount + " dòng bị lỗi bỏ qua)";
            redirectAttributes.addFlashAttribute("successMessage", msg);
        } else {
            redirectAttributes.addFlashAttribute("errorMessage", "Không có thẻ nào được nhập thành công. Hãy kiểm tra lại dữ liệu.");
        }
        return "redirect:/flashcards?tab=user";
    }

    /**
     * 8. Edit Deck Info & Cards - Show Full Deck Editor
     */
    @GetMapping("/deck-edit")
    public String deckEditForm(
            @RequestParam(name = "deckName") String deckName,
            @RequestParam(name = "jlptLevel", required = false) String jlptLevel,
            org.springframework.security.core.Authentication authentication,
            Model model
    ) {
        Long creatorId = getCurrentUserId(authentication);
        List<Flashcard> cards = flashcardService.getDeckCards(deckName, creatorId);
        List<Lesson> lessons = lessonRepository.findAll();
        if (currentUserId != null) {
            java.util.Set<Long> allowedLessonIds = flashcardService.getSystemFlashcardDecks(null, null, currentUserId)
                    .stream()
                    .map(FlashcardDeckDto::getLessonId)
                    .filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            lessons = lessons.stream()
                    .filter(l -> l != null && allowedLessonIds.contains(l.getId()))
                    .toList();
        }

        String determinedLevel = (jlptLevel != null && !jlptLevel.isBlank()) ? jlptLevel : "N4";
        Long selectedLessonId = null;
        if (!cards.isEmpty()) {
            if (cards.get(0).getJlptLevel() != null && !cards.get(0).getJlptLevel().isBlank()) {
                determinedLevel = cards.get(0).getJlptLevel();
            }
            selectedLessonId = cards.get(0).getLessonId();
        }

        String cardsJson = "[]";
        try {
            cardsJson = com.jeps.common.util.HtmlSanitizer.escapeJsonForHtmlScript(objectMapper.writeValueAsString(cards));
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize deck cards: {}", e.getMessage());
        }

        model.addAttribute("deckName", deckName);
        model.addAttribute("jlptLevel", determinedLevel);
        model.addAttribute("selectedLessonId", selectedLessonId);
        model.addAttribute("cards", cards);
        model.addAttribute("cardsJson", cardsJson);
        model.addAttribute("lessons", lessons);
        model.addAttribute("totalCards", cards.size());

        return "pages/flashcard/deck-edit";
    }

    /**
     * 8. Edit Deck Info & Cards - Save All Changes
     */
    @PostMapping("/deck-edit")
    public String deckEditSubmit(
            @RequestParam(name = "oldDeckName") String oldDeckName,
            @RequestParam(name = "newDeckName") String newDeckName,
            @RequestParam(name = "jlptLevel", defaultValue = "N4") String jlptLevel,
            @RequestParam(name = "lessonId", required = false) Long lessonId,
            @RequestParam(name = "cardsPayload", required = false) String cardsPayload,
            @RequestParam(name = "deletedCardIds", required = false) String deletedCardIdsStr,
            org.springframework.security.core.Authentication authentication,
            RedirectAttributes redirectAttributes
    ) {
        Long creatorId = getCurrentUserId(authentication);
        if (creatorId == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Vui lòng đăng nhập để chỉnh sửa gói flashcard.");
            return "redirect:/auth/login?continue=/flashcards";
        }

        List<FlashcardRequest> cardsList = new ArrayList<>();
        if (cardsPayload != null && !cardsPayload.isBlank()) {
            try {
                cardsList = objectMapper.readValue(cardsPayload,
                        objectMapper.getTypeFactory().constructCollectionType(List.class, FlashcardRequest.class));
            } catch (Exception e) {
                log.error("Failed to parse cardsPayload: {}", e.getMessage());
            }
        }

        List<Long> deletedIds = new ArrayList<>();
        if (deletedCardIdsStr != null && !deletedCardIdsStr.isBlank()) {
            try {
                deletedIds = objectMapper.readValue(deletedCardIdsStr,
                        objectMapper.getTypeFactory().constructCollectionType(List.class, Long.class));
            } catch (Exception e) {
                for (String part : deletedCardIdsStr.split(",")) {
                    try {
                        if (!part.trim().isEmpty()) deletedIds.add(Long.parseLong(part.trim()));
                    } catch (NumberFormatException ignored) {}
                }
            }
        }

        // Fallback for simple metadata update if no cards payload sent
        if (cardsList.isEmpty() && (cardsPayload == null || cardsPayload.isBlank())) {
            int updated = flashcardService.updateDeckInfo(oldDeckName, newDeckName, jlptLevel, creatorId);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã cập nhật thông tin gói \"" + newDeckName + "\" (" + updated + " thẻ) thành công!");
            return "redirect:/flashcards?tab=user";
        }

        int savedCount = flashcardService.saveFullDeck(oldDeckName, newDeckName, jlptLevel, lessonId, creatorId, cardsList, deletedIds);
        redirectAttributes.addFlashAttribute("successMessage",
                "Đã lưu thành công gói \"" + newDeckName + "\" với " + savedCount + " từ vựng!");
        return "redirect:/flashcards?tab=user";
    }

    /**
     * 9. Delete Deck
     */
    @PostMapping("/deck-delete")
    public String deckDelete(
            @RequestParam(name = "deckName") String deckName,
            org.springframework.security.core.Authentication authentication,
            RedirectAttributes redirectAttributes
    ) {
        Long creatorId = getCurrentUserId(authentication);
        if (creatorId == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Vui lòng đăng nhập để xóa gói flashcard.");
            return "redirect:/auth/login?continue=/flashcards";
        }
        int deleted = flashcardService.deleteDeck(deckName, creatorId);
        redirectAttributes.addFlashAttribute("successMessage",
                "Đã xóa gói flashcard \"" + deckName + "\" (" + deleted + " thẻ) thành công!");
        return "redirect:/flashcards?tab=user";
    }

    private Long getCurrentUserId(org.springframework.security.core.Authentication authentication) {
        Long resolved = CurrentUserSession.resolveAuthenticatedUserId(authentication);
        if (resolved != null || authentication == null || !authentication.isAuthenticated() || userRepository == null) {
            return resolved;
        }
        String name = authentication.getName();
        if (name == null || name.isBlank()) {
            return null;
        }
        return userRepository.findByEmailIgnoreCase(name.trim())
                .or(() -> userRepository.findByUsername(name.trim()))
                .map(com.jeps.modules.user.entity.User::getId)
                .orElse(null);
    }
}

