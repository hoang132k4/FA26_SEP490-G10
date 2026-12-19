package com.jeps.modules.quiz.controller;

import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.quiz.dto.QuizQuestionForm;
import com.jeps.modules.quiz.dto.ManagerQuizForm;
import com.jeps.modules.quiz.dto.QuizGenerateForm;
import com.jeps.modules.quiz.service.ManagerQuizService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import jakarta.validation.Valid;
import com.jeps.common.util.PageLinks;
import com.jeps.common.util.UserMessages;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.*;

@Controller
@RequestMapping("/manager/quizzes")
public class ManagerQuizController {

    private final ManagerQuizService managerQuizService;
    private final QuestionRepository questionRepository;

    public ManagerQuizController(ManagerQuizService managerQuizService, QuestionRepository questionRepository) {
        this.managerQuizService = managerQuizService;
        this.questionRepository = questionRepository;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String search,
                       @RequestParam(defaultValue = "") String level,
                       @RequestParam(defaultValue = "") String section,
                       @RequestParam(defaultValue = "") String status,
                       @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("quizzes", managerQuizService.search(search, level, section, status, page));
        model.addAttribute("pageUrl", PageLinks.of("/manager/quizzes", "search", search, "level", level,
                "section", section, "status", status));
        model.addAttribute("search", search);
        model.addAttribute("level", level);
        model.addAttribute("section", section);
        model.addAttribute("levelSections", managerQuizService.levelSections());
        model.addAttribute("status", status);
        model.addAttribute("statuses", managerQuizService.statuses());
        model.addAttribute("quizCount", managerQuizService.count());
        return "pages/manager/quiz/list";
    }

    @GetMapping("/new")
    public String createPage(Model model) {
        model.addAttribute("quizForm", new ManagerQuizForm());
        addOptions(model);
        model.addAttribute("isEdit", false);
        return "pages/manager/quiz/form";
    }

    @GetMapping("/{id}/edit")
    public String editPage(@PathVariable long id, Model model, RedirectAttributes redirectAttributes) {
        try {
            var quiz = managerQuizService.findById(id);
            model.addAttribute("quizForm", managerQuizService.toForm(quiz));
            model.addAttribute("published", "PUBLISHED".equals(quiz.status()));
            addOptions(model);
            model.addAttribute("isEdit", true);
            model.addAttribute("linkedCount", managerQuizService.countQuizQuestions(id));
            return "pages/manager/quiz/form";
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("quizError", exception.getMessage());
            return "redirect:/manager/quizzes";
        }
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("quizForm") ManagerQuizForm form,
                         BindingResult result, Model model, RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) return formPage(form, model, false);
        try {
            managerQuizService.create(form);
            redirectAttributes.addFlashAttribute("quizSuccess", "Đã tạo quiz.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            model.addAttribute("quizError", UserMessages.of(exception));
            return formPage(form, model, false);
        }
        return "redirect:/manager/quizzes";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable long id, @Valid @ModelAttribute("quizForm") ManagerQuizForm form,
                         BindingResult result, Model model, RedirectAttributes redirectAttributes) {
        form.setId(id);
        if (result.hasErrors()) return formPage(form, model, true);
        try {
            managerQuizService.update(id, form);
            redirectAttributes.addFlashAttribute("quizSuccess", "Đã cập nhật quiz.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            model.addAttribute("quizError", UserMessages.of(exception));
            return formPage(form, model, true);
        }
        return "redirect:/manager/quizzes";
    }

    @PostMapping("/bulk-status")
    public String bulkUpdateStatus(@RequestParam List<Long> ids,
                                   @RequestParam String status,
                                   RedirectAttributes redirectAttributes) {
        try {
            int count = managerQuizService.bulkUpdateStatus(ids, status);
            redirectAttributes.addFlashAttribute("quizSuccess", "Đã cập nhật trạng thái " + count + " quiz sang " + status + ".");
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("quizError", exception.getMessage());
        }
        return "redirect:/manager/quizzes";
    }

    private String formPage(ManagerQuizForm form, Model model, boolean isEdit) {
        model.addAttribute("quizForm", form);
        addOptions(model);
        model.addAttribute("isEdit", isEdit);
        if (isEdit) {
            model.addAttribute("published", managerQuizService.isPublished(form.getId()));
            model.addAttribute("linkedCount", managerQuizService.countQuizQuestions(form.getId()));
        }
        return "pages/manager/quiz/form";
    }

    // ── Quiz-Question Management ──

    @GetMapping("/{id}/questions")
    public String questionsPage(@PathVariable long id,
                                @RequestParam(defaultValue = "") String jlptLevel,
                                @RequestParam(defaultValue = "") String skillType,
                                @RequestParam(defaultValue = "0") int page,
                                Model model, RedirectAttributes redirectAttributes) {
        try {
            var quiz = managerQuizService.findById(id);
            var filterOptions = managerQuizService.questionFilterOptions();
            model.addAttribute("quiz", quiz);
            model.addAttribute("availableQuestions", managerQuizService.findAvailableQuestions(id, jlptLevel, skillType, page));
            model.addAttribute("pageUrl", PageLinks.of("/manager/quizzes/" + id + "/questions",
                    "jlptLevel", jlptLevel, "skillType", skillType));
            model.addAttribute("addForm", new QuizQuestionForm());
            model.addAttribute("jlptLevels", filterOptions.jlptLevels());
            model.addAttribute("skillTypes", filterOptions.skillTypes());
            model.addAttribute("skillOptions", SkillTypeEnum.questionSkills());
            model.addAttribute("filterJlptLevel", jlptLevel);
            model.addAttribute("filterSkillType", skillType);

            var quizQs = managerQuizService.getQuizQuestions(id);
            model.addAttribute("quizQuestions", quizQs);
            model.addAttribute("scoredCount", quizQs.stream().filter(q -> !"PASSAGE".equalsIgnoreCase(q.questionType())).count());
            Set<Long> parentIds = new HashSet<>();
            Set<Long> passageIds = new HashSet<>();
            quizQs.forEach(row -> {
                if (row.parentId() != null) parentIds.add(row.parentId());
                if ("PASSAGE".equals(row.questionType())) passageIds.add(row.questionId());
            });
            Map<Long, Map<String, String>> parentData = new HashMap<>();
            if (!parentIds.isEmpty()) {
                questionRepository.findAllById(parentIds)
                        .forEach(q -> parentData.put(q.getId(), questionDetailData(q)));
            }
            Map<Long, Map<String, String>> sampleChildData = new HashMap<>();
            for (Long passageId : passageIds) {
                var children = questionRepository.findByParentIdOrderById(passageId);
                if (!children.isEmpty()) sampleChildData.put(passageId, questionDetailData(children.get(0)));
            }
            model.addAttribute("parentData", parentData);
            model.addAttribute("sampleChildData", sampleChildData);
            return "pages/manager/quiz/questions";
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("quizError", exception.getMessage());
            return "redirect:/manager/quizzes";
        }
    }

    @PostMapping("/{id}/questions/add")
    public String addQuestions(@PathVariable long id,
                               @ModelAttribute("addForm") QuizQuestionForm form,
                               RedirectAttributes redirectAttributes) {
        try {
            managerQuizService.addQuestionsToQuiz(id, form);
            redirectAttributes.addFlashAttribute("quizSuccess", "Đã thêm câu hỏi vào quiz.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("quizError", UserMessages.of(exception));
        }
        return "redirect:/manager/quizzes/" + id + "/questions";
    }

    @PostMapping("/{id}/questions/generate")
    public String generateQuestions(@PathVariable long id,
                                    @ModelAttribute("generateForm") QuizGenerateForm form,
                                    RedirectAttributes redirectAttributes) {
        try {
            int count = managerQuizService.generateQuestions(id, form);
            redirectAttributes.addFlashAttribute("quizSuccess", "Đã tự động chọn " + count + " câu hỏi từ ngân hàng câu hỏi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("quizError", UserMessages.of(exception));
        }
        return "redirect:/manager/quizzes/" + id + "/questions";
    }

    @PostMapping("/{id}/questions/{questionId}/remove")
    public String removeQuestion(@PathVariable long id, @PathVariable long questionId,
                                  RedirectAttributes redirectAttributes) {
        try {
            managerQuizService.removeQuestionFromQuiz(id, questionId);
            redirectAttributes.addFlashAttribute("quizSuccess", "Đã gỡ câu hỏi khỏi quiz.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("quizError", UserMessages.of(exception));
        }
        return "redirect:/manager/quizzes/" + id + "/questions";
    }

    // ── Helpers ──

    private void addOptions(Model model) {
        model.addAttribute("lessonGroups", managerQuizService.lessonGroups());
        model.addAttribute("statuses", managerQuizService.statuses());
    }

    private Map<String, String> questionDetailData(Question question) {
        Map<String, String> data = new HashMap<>();
        data.put("content", question.getContent());
        data.put("options", question.getOptions());
        data.put("answerKey", question.getAnswerKey());
        return data;
    }
}
