package com.jeps.modules.exam.controller;

import com.jeps.common.constants.JlptLevelEnum;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseBatchPreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphrasePreview;
import com.jeps.modules.exam.dto.ExamQuestionForm;
import com.jeps.modules.exam.dto.GeneratePreview;
import com.jeps.modules.exam.dto.ManagerExamForm;
import com.jeps.modules.exam.service.JlptExamStructure;
import com.jeps.modules.exam.service.ManagerExamService;
import com.jeps.modules.exam.service.ExamImportArchive;
import com.jeps.modules.question.controller.ManagerQuestionController;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import jakarta.validation.Valid;
import com.jeps.common.util.PageLinks;
import com.jeps.common.util.UserMessages;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpSession;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Controller
@RequestMapping("/manager/exams")
public class ManagerExamController {

    private final ManagerExamService managerExamService;
    private final QuestionRepository questionRepository;

    public ManagerExamController(ManagerExamService managerExamService, QuestionRepository questionRepository) {
        this.managerExamService = managerExamService;
        this.questionRepository = questionRepository;
    }

    // ── Exam CRUD ──

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String search,
                       @RequestParam(defaultValue = "") String examType,
                       @RequestParam(defaultValue = "") String jlptLevel,
                       @RequestParam(defaultValue = "") String status,
                       @RequestParam(defaultValue = "0") int page,
                       Model model) {
        model.addAttribute("exams", managerExamService.search(search, examType, jlptLevel, status, page));
        model.addAttribute("pageUrl", PageLinks.of("/manager/exams", "search", search, "examType", examType,
                "jlptLevel", jlptLevel, "status", status));
        model.addAttribute("search", search);
        model.addAttribute("examType", examType);
        model.addAttribute("jlptLevel", jlptLevel);
        model.addAttribute("status", status);
        model.addAttribute("options", managerExamService.options());
        var counts = managerExamService.countsByType();
        model.addAttribute("placementCount", counts.getOrDefault("PLACEMENT_TEST", 0L));
        model.addAttribute("mockCount", counts.getOrDefault("JLPT_MOCK", 0L));
        model.addAttribute("jlptStructures", JlptExamStructure.all().values());
        model.addAttribute("jlptStructureMap", JlptExamStructure.all());
        return "pages/manager/exam/list";
    }

    @GetMapping("/new")
    public String createPage(@RequestParam(value = "examType", required = false) String examType,
                             @RequestParam(value = "jlptLevel", required = false) String jlptLevel,
                             Model model) {
        ManagerExamForm form = managerExamService.newForm();
        if (examType != null && !examType.isBlank()) {
            form.setExamType(examType.trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (jlptLevel != null && !jlptLevel.isBlank()) {
            form.setJlptLevel(jlptLevel.trim().toUpperCase(java.util.Locale.ROOT));
        }
        return formPage(form, model, null);
    }

    @GetMapping("/{examId}/edit")
    public String editPage(@PathVariable long examId, Model model, RedirectAttributes redirectAttributes) {
        try {
            var exam = managerExamService.findById(examId);
            model.addAttribute("storedDurationMinutes", exam.getDurationMinutes());
            return formPage(managerExamService.toForm(exam), model, examId);
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("examError", exception.getMessage());
            return "redirect:/manager/exams";
        }
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("examForm") ManagerExamForm form,
                         BindingResult result, Model model, RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) return formPage(form, model, null);
        try {
            managerExamService.create(form);
            redirectAttributes.addFlashAttribute("examSuccess", "Đã tạo đề thi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            model.addAttribute("examError", UserMessages.of(exception));
            return formPage(form, model, null);
        }
        return "redirect:/manager/exams";
    }

    @PostMapping("/{examId}")
    public String update(@PathVariable long examId, @Valid @ModelAttribute("examForm") ManagerExamForm form,
                         BindingResult result, Model model, RedirectAttributes redirectAttributes) {
        form.setExamId(examId);
        if (result.hasErrors()) return formPage(form, model, examId);
        try {
            managerExamService.update(examId, form);
            redirectAttributes.addFlashAttribute("examSuccess", "Đã cập nhật đề thi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            model.addAttribute("examError", UserMessages.of(exception));
            return formPage(form, model, examId);
        }
        return "redirect:/manager/exams";
    }

    @GetMapping("/maintenance-courses")
    @ResponseBody
    public List<String> maintenanceCourses(@RequestParam List<Long> ids, @RequestParam String status) {
        return managerExamService.maintenanceCourses(ids, status);
    }

    @PostMapping("/bulk-status")
    public String bulkUpdateStatus(@RequestParam List<Long> ids,
                                   @RequestParam(defaultValue = "false") boolean confirmMaintenance,
                                   @RequestParam String status,
                                   RedirectAttributes redirectAttributes) {
        try {
            int count = managerExamService.bulkUpdateStatus(ids, status, confirmMaintenance);
            redirectAttributes.addFlashAttribute("examSuccess", "Đã cập nhật trạng thái " + count + " đề thi sang " + status + ".");
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("examError", exception.getMessage());
        }
        return "redirect:/manager/exams";
    }

    // ── Exam-Question Management ──

    @GetMapping("/{examId}/questions")
    public String questionsPage(@PathVariable long examId,
                                @RequestParam(defaultValue = "") String jlptLevel,
                                @RequestParam(defaultValue = "") String skillType,
                                @RequestParam(defaultValue = "0") int page,
                                Model model, RedirectAttributes redirectAttributes) {
        try {
            var exam = managerExamService.findById(examId);
            model.addAttribute("exam", exam);
            var examQuestions = managerExamService.getExamQuestions(examId);
            var availableQuestions = managerExamService.findAvailableQuestions(examId, exam.getJlptLevel(), skillType, page);
            model.addAttribute("examQuestions", examQuestions);
            model.addAttribute("availableQuestions", availableQuestions);
            model.addAttribute("aiSourceQuestions", managerExamService.findAiSourceQuestions(exam.getJlptLevel(), skillType));
            model.addAttribute("pageUrl", PageLinks.of("/manager/exams/" + examId + "/questions",
                    "skillType", skillType));
            model.addAttribute("addForm", new ExamQuestionForm());
            model.addAttribute("sectionProgress", managerExamService.sectionProgress(exam));
            model.addAttribute("jlptLevels", Arrays.stream(JlptLevelEnum.values()).map(Enum::name).toList());
            model.addAttribute("skillTypes", SkillTypeEnum.questionSkillNames());
            model.addAttribute("filterJlptLevel", jlptLevel);
            model.addAttribute("filterSkillType", skillType);
            Set<Long> parentIds = new HashSet<>();
            Set<Long> passageIds = new HashSet<>();
            examQuestions.forEach(row -> {
                if (row.parentId() != null) parentIds.add(row.parentId());
                if ("PASSAGE".equals(row.questionType())) passageIds.add(row.questionId());
            });
            availableQuestions.forEach(question -> {
                if (question.getParentId() != null) parentIds.add(question.getParentId());
                if ("PASSAGE".equals(question.getQuestionType())) passageIds.add(question.getId());
            });
            Map<Long, Map<String, String>> parentData = new HashMap<>();
            if (!parentIds.isEmpty()) {
                questionRepository.findAllById(parentIds)
                        .forEach(question -> parentData.put(question.getId(), questionDetailData(question)));
            }
            Map<Long, Map<String, String>> sampleChildData = new HashMap<>();
            for (Long passageId : passageIds) {
                var children = questionRepository.findByParentIdOrderById(passageId);
                if (!children.isEmpty()) sampleChildData.put(passageId, questionDetailData(children.get(0)));
            }
            model.addAttribute("parentData", parentData);
            model.addAttribute("sampleChildData", sampleChildData);
            return "pages/manager/exam/questions";
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("examError", exception.getMessage());
            return "redirect:/manager/exams";
        }
    }

    private Map<String, String> questionDetailData(Question question) {
        Map<String, String> data = new HashMap<>();
        data.put("content", question.getContent());
        data.put("options", question.getOptions());
        data.put("answerKey", question.getAnswerKey());
        return data;
    }

    @PostMapping("/{examId}/questions/add")
    public String addQuestions(@PathVariable long examId,
                               @ModelAttribute("addForm") ExamQuestionForm form,
                               RedirectAttributes redirectAttributes) {
        try {
            managerExamService.addQuestionsToExam(examId, form);
            redirectAttributes.addFlashAttribute("examSuccess", "Đã thêm câu hỏi vào đề thi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
        }
        return "redirect:/manager/exams/" + examId + "/questions";
    }

    @PostMapping("/{examId}/questions/generate")
    public String previewGenerate(@PathVariable long examId, HttpSession session,
                                   Model model, RedirectAttributes redirectAttributes) {
        try {
            GeneratePreview preview = managerExamService.previewQuestions(examId);
            session.setAttribute("generatePreview_" + examId, preview);
            var exam = managerExamService.findById(examId);
            model.addAttribute("exam", exam);
            model.addAttribute("preview", preview);
            model.addAttribute("sectionLabels", JlptExamStructure.SECTION_LABELS);
            model.addAttribute("sectionProgress", managerExamService.sectionProgress(exam));
            return "pages/manager/exam/generate-preview";
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
            return "redirect:/manager/exams/" + examId + "/questions";
        }
    }

    @PostMapping("/{examId}/questions/generate/regenerate")
    public String regenerateSection(@PathVariable long examId, @RequestParam String section,
                                     HttpSession session, Model model, RedirectAttributes redirectAttributes) {
        try {
            GeneratePreview current = (GeneratePreview) session.getAttribute("generatePreview_" + examId);
            if (current == null) {
                redirectAttributes.addFlashAttribute("examError", "Phiên preview đã hết hạn. Hãy bấm lại nút Tự động chọn câu.");
                return "redirect:/manager/exams/" + examId + "/questions";
            }
            GeneratePreview updated = managerExamService.regenerateSection(examId, section, current);
            session.setAttribute("generatePreview_" + examId, updated);
            var exam = managerExamService.findById(examId);
            model.addAttribute("exam", exam);
            model.addAttribute("preview", updated);
            model.addAttribute("sectionLabels", JlptExamStructure.SECTION_LABELS);
            model.addAttribute("sectionProgress", managerExamService.sectionProgress(exam));
            model.addAttribute("examSuccess", "Đã chọn lại phần " + JlptExamStructure.SECTION_LABELS.get(section) + ".");
            return "pages/manager/exam/generate-preview";
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
            return "redirect:/manager/exams/" + examId + "/questions";
        }
    }

    @PostMapping("/{examId}/questions/generate/confirm")
    public String confirmGenerate(@PathVariable long examId, HttpSession session,
                                   RedirectAttributes redirectAttributes) {
        try {
            GeneratePreview preview = (GeneratePreview) session.getAttribute("generatePreview_" + examId);
            if (preview == null) {
                redirectAttributes.addFlashAttribute("examError", "Phiên preview đã hết hạn. Hãy bấm lại nút Tự động chọn câu.");
                return "redirect:/manager/exams/" + examId + "/questions";
            }
            int count = managerExamService.confirmGenerate(examId, preview);
            session.removeAttribute("generatePreview_" + examId);
            redirectAttributes.addFlashAttribute("examSuccess",
                    "Đã xác nhận và gắn " + count + " câu hỏi vào đề thi. Hãy xem lại trước khi đăng đề.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
        }
        return "redirect:/manager/exams/" + examId + "/questions";
    }

    @PostMapping("/{examId}/questions/ai-paraphrase")
    public String previewAiParaphrase(@PathVariable long examId,
                                      @RequestParam long sourceQuestionId,
                                      @RequestParam(defaultValue = "2") int numVariants,
                                      HttpSession session, Model model, RedirectAttributes redirectAttributes) {
        try {
            AiParaphrasePreview preview = managerExamService.previewAiParaphrase(examId, sourceQuestionId, numVariants);
            session.setAttribute("aiParaphrasePreview_" + examId, preview);
            var exam = managerExamService.findById(examId);
            model.addAttribute("exam", exam);
            model.addAttribute("preview", preview);
            model.addAttribute("sourceInExam", managerExamService.isQuestionInExam(examId, sourceQuestionId));
            model.addAttribute("sectionLabels", JlptExamStructure.SECTION_LABELS);
            return "pages/manager/exam/ai-paraphrase-preview";
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
            return "redirect:/manager/exams/" + examId + "/questions";
        }
    }

    @PostMapping("/{examId}/questions/ai-paraphrase/confirm")
    public String confirmAiParaphrase(@PathVariable long examId,
                                      @RequestParam(value = "selectedIndices", required = false) java.util.List<Integer> selectedIndices,
                                      @RequestParam(defaultValue = "false") boolean replaceSource,
                                      HttpSession session, RedirectAttributes redirectAttributes) {
        try {
            AiParaphrasePreview preview = (AiParaphrasePreview) session.getAttribute("aiParaphrasePreview_" + examId);
            if (preview == null) {
                redirectAttributes.addFlashAttribute("examError", "Phiên xem trước AI Paraphrase đã hết hạn. Hãy thử lại.");
                return "redirect:/manager/exams/" + examId + "/questions";
            }
            int count = managerExamService.confirmAiParaphrase(examId, preview, selectedIndices, replaceSource);
            session.removeAttribute("aiParaphrasePreview_" + examId);
            redirectAttributes.addFlashAttribute("examSuccess",
                    (replaceSource ? "Đã thay thế câu gốc bằng " : "Đã lưu ") + count
                            + " câu hỏi mới từ AI Paraphrase vào đề thi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
        }
        return "redirect:/manager/exams/" + examId + "/questions";
    }

    @PostMapping("/{examId}/questions/ai-paraphrase/batch")
    public String previewBatchAiParaphrase(@PathVariable long examId,
                                           @RequestParam(value = "sourceQuestionIds", required = false) List<Long> sourceQuestionIds,
                                           @RequestParam(value = "newExamTitle", required = false) String newExamTitle,
                                           @RequestParam(defaultValue = "true") boolean cloneToNewExam,
                                           HttpSession session, Model model, RedirectAttributes redirectAttributes) {
        try {
            AiParaphraseBatchPreview preview = managerExamService.previewBatchAiParaphrase(
                    examId, sourceQuestionIds, newExamTitle, cloneToNewExam);
            session.setAttribute("aiParaphraseBatchPreview_" + examId, preview);
            model.addAttribute("exam", managerExamService.findById(examId));
            model.addAttribute("preview", preview);
            model.addAttribute("sectionLabels", JlptExamStructure.SECTION_LABELS);
            return "pages/manager/exam/ai-paraphrase-batch-preview";
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
            return "redirect:/manager/exams/" + examId + "/questions";
        }
    }

    @PostMapping("/{examId}/questions/ai-paraphrase/batch/confirm")
    public String confirmBatchAiParaphrase(@PathVariable long examId,
                                           @RequestParam(value = "approvedSourceIds", required = false) List<Long> approvedSourceIds,
                                           HttpSession session, RedirectAttributes redirectAttributes) {
        try {
            AiParaphraseBatchPreview preview = (AiParaphraseBatchPreview) session.getAttribute("aiParaphraseBatchPreview_" + examId);
            if (preview == null) {
                redirectAttributes.addFlashAttribute("examError", "Phiên xem trước Paraphrase hàng loạt đã hết hạn. Hãy thử lại.");
                return "redirect:/manager/exams/" + examId + "/questions";
            }
            long targetExamId = managerExamService.confirmBatchAiParaphrase(examId, preview, approvedSourceIds);
            session.removeAttribute("aiParaphraseBatchPreview_" + examId);
            redirectAttributes.addFlashAttribute("examSuccess",
                    preview.cloneToNewExam()
                            ? "Đã nhân bản thành công đề thi mới với các câu hỏi AI Paraphrase đã duyệt!"
                            : "Đã cập nhật các câu hỏi được duyệt trong đề thi!");
            return "redirect:/manager/exams/" + targetExamId + "/questions";
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
            return "redirect:/manager/exams/" + examId + "/questions";
        }
    }

    @PostMapping("/{examId}/questions/reorder")
    @ResponseBody
    public ResponseEntity<String> reorderQuestions(@PathVariable long examId,
                                                   @RequestParam String section,
                                                   @RequestParam(name = "questionIds", required = false) List<Long> questionIds) {
        try {
            managerExamService.reorderSection(examId, section, questionIds == null ? List.of() : questionIds);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException | DataAccessException exception) {
            return ResponseEntity.badRequest().body(UserMessages.of(exception));
        }
    }

    @PostMapping("/{examId}/questions/{questionId}/remove")
    public String removeQuestion(@PathVariable long examId, @PathVariable long questionId,
                                  RedirectAttributes redirectAttributes) {
        try {
            managerExamService.removeQuestionFromExam(examId, questionId);
            redirectAttributes.addFlashAttribute("examSuccess", "Đã gỡ câu hỏi khỏi đề thi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
        }
        return "redirect:/manager/exams/" + examId + "/questions";
    }

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> importTemplate() {
        return ManagerQuestionController.excelResponse(managerExamService.importTemplate(), "mau-import-de-thi.xlsx");
    }

    @PostMapping("/{examId}/import")
    public String importQuestions(@PathVariable long examId, @RequestParam("file") MultipartFile file,
                                  @RequestParam(value = "audioFiles", required = false) List<MultipartFile> audioFiles,
                                  RedirectAttributes redirectAttributes) {
        try {
            String filename = file.getOriginalFilename();
            int count;
            if (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                var archive = ExamImportArchive.read(file);
                count = managerExamService.importQuestions(examId, archive.workbook(), archive.audioFiles());
            } else if (audioFiles == null || audioFiles.stream().allMatch(audio -> audio == null || audio.isEmpty())) {
                count = managerExamService.importQuestions(examId, file);
            } else {
                count = managerExamService.importQuestions(examId, file, audioFiles);
            }
            redirectAttributes.addFlashAttribute("examSuccess", "Đã import và gắn " + count + " câu hỏi vào đề thi.");
        } catch (QuestionImportException exception) {
            redirectAttributes.addFlashAttribute("examError", "Import thất bại, chưa có dữ liệu nào được lưu. Sửa các lỗi sau rồi thử lại:");
            redirectAttributes.addFlashAttribute("importErrors", exception.getErrors());
        } catch (IllegalArgumentException | DataAccessException exception) {
            redirectAttributes.addFlashAttribute("examError", UserMessages.of(exception));
        }
        return "redirect:/manager/exams/" + examId + "/questions";
    }

    // ── Helpers ──

    private String formPage(ManagerExamForm form, Model model, Long examId) {
        model.addAttribute("examForm", form);
        model.addAttribute("options", managerExamService.options());
        model.addAttribute("jlptStructures", JlptExamStructure.all());
        model.addAttribute("isEdit", examId != null);
        if (examId != null) {
            var exam = managerExamService.findById(examId);
            if (!model.containsAttribute("storedDurationMinutes")) {
                model.addAttribute("storedDurationMinutes", exam == null ? null : exam.getDurationMinutes());
            }
            boolean examLocked = exam != null
                    && ("PUBLISHED".equals(exam.getStatus()) || "ACTIVE".equals(exam.getStatus()));
            model.addAttribute("examLocked", examLocked);
            if (examLocked) model.addAttribute("examLockedMessage", ManagerExamService.lockedEditMessage(exam.getStatus()));
            model.addAttribute("sectionProgress", managerExamService.sectionProgress(examId));
        }
        return "pages/manager/exam/form";
    }
}
