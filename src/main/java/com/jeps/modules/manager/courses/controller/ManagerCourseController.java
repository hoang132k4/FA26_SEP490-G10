package com.jeps.modules.manager.courses.controller;

import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.courses.service.CourseImageStorageService;
import com.jeps.modules.course.service.CoursePriceCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import com.jeps.modules.manager.courses.repository.CourseExamRepository.CourseExam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.text.NumberFormat;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Trang quản lý khóa học (/manager/courses): danh sách, thêm, sửa, xem chi tiết và chuyển trạng thái khóa học.
 */
@Controller
@RequestMapping("/manager/courses")
public class ManagerCourseController {

    private static final Logger log = LoggerFactory.getLogger(ManagerCourseController.class);
    private final CourseService courseService;
    private final CourseImageStorageService courseImageStorageService;
    private final CoursePriceCalculator priceCalculator;

    /**
     * Khởi tạo controller với các service cần dùng.
     */
    public ManagerCourseController(
            CourseService courseService,
            CourseImageStorageService courseImageStorageService,
            CoursePriceCalculator priceCalculator) {
        this.courseService = courseService;
        this.courseImageStorageService = courseImageStorageService;
        this.priceCalculator = priceCalculator;
    }

    /**
     * Hiển thị danh sách khóa học; lỗi kết nối database thì hiển thị danh sách rỗng kèm thông báo.
     */
    @GetMapping
    public String courses(Model model) {
        List<Map<String, Object>> courses;
        try {
            // ID tăng dần theo lúc tạo nên ID lớn nhất là khóa mới nhất.
            courses = courseService.findCourses().stream()
                    .sorted(Comparator.comparingLong(CourseOption::id).reversed())
                    .map(this::toCourseView).toList();
        } catch (DataAccessException | TransactionException exception) {
            courses = List.of();
            model.addAttribute("courseError", "Không kết nối được Supabase. Kiểm tra file .env và thông tin Session Pooler rồi tải lại.");
        }
        model.addAttribute("courses", courses);
        model.addAttribute("courseCount", courses.size());
        model.addAttribute("courseForm", model.containsAttribute("courseForm") ? model.getAttribute("courseForm") : null);
        if (model.getAttribute("courseForm") instanceof Map<?, ?> form) {
            String level = String.valueOf(form.get("level"));
            String id = String.valueOf(form.get("id"));
            if (!id.isBlank()) {
                courseService.findCourse(Long.parseLong(id)).filter(c -> CourseService.isPublicStatus(c.status()))
                        .ifPresent(c -> model.addAttribute("maintenanceTitle", c.title()));
            }
            for (String type : List.of("MIDTERM", "FINAL")) {
                boolean linked = !id.isBlank() && courseService.hasExam(Long.parseLong(id), type);
                model.addAttribute("linked" + type, linked);
                model.addAttribute("available" + type, linked ? List.of() : courseService.findAvailableExams(level, type));
            }
        }
        return "pages/manager/course/manager-courses";
    }

    @GetMapping("/available-exams")
    @ResponseBody
    public List<CourseExam> availableExams(@RequestParam String level, @RequestParam String type) {
        return courseService.findAvailableExams(level, type);
    }

    /**
     * Mở form thêm khóa học với các giá trị mặc định.
     */
    @GetMapping("/new")
    public String newCourse(Model model) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("id", ""); form.put("name", ""); form.put("level", "N5");
        form.put("code", ""); form.put("price", "0"); form.put("discountPrice", "");
        form.put("shortDescription", ""); form.put("description", "");
        form.put("thumbnailUrl", "");
        form.put("imageMode", "file");
        form.put("objectives", ""); form.put("prerequisites", ""); form.put("targetAudience", "");
        model.addAttribute("courseForm", form);
        return courses(model);
    }

    /**
     * Mở form sửa khóa học với dữ liệu hiện tại; không tìm thấy thì quay về danh sách.
     */
    @GetMapping("/{courseId}/edit")
    public String editCourse(@PathVariable long courseId, Model model, RedirectAttributes redirectAttributes) {
        return courseService.findCourseDetails(courseId).map(course -> {
            Map<String, Object> form = new LinkedHashMap<>();
            form.put("id", courseId);
            form.put("name", getCourseValue(course, "course_title", "title"));
            form.put("code", getCourseValue(course, "code", "course_code"));
            form.put("level", getCourseValue(course, "jlpt_level", "level"));
            form.put("status", normalizedCourseStatus(String.valueOf(getCourseValue(course, "status"))));
            form.put("price", formatPriceForForm(getCourseValue(course, "price", "course_price")));
            form.put("discountPrice", formatPriceForForm(getCourseValue(course, "discount_price", "course_discount_price")));
            form.put("shortDescription", getCourseValue(course, "short_description", "course_description"));
            form.put("description", getCourseValue(course, "full_description", "description"));
            form.put("thumbnailUrl", getCourseValue(course, "thumbnail_url", "course_thumbnail", "thumbnail"));
            form.put("imageMode", "url");
            form.put("objectives", getCourseValue(course, "objectives"));
            form.put("prerequisites", getCourseValue(course, "prerequisites"));
            form.put("targetAudience", getCourseValue(course, "target_audience"));
            model.addAttribute("courseForm", form);
            return courses(model);
        }).orElseGet(() -> {
            redirectAttributes.addFlashAttribute("courseError", "Không tìm thấy khóa học cần sửa.");
            return "redirect:/manager/courses";
        });
    }

    /**
     * Hiển thị trang chi tiết khóa học kèm trạng thái có thể chuyển tiếp; không tìm thấy thì quay về danh sách.
     */
    @GetMapping("/{courseId}/view")
    public String viewCourse(@PathVariable long courseId, Model model, RedirectAttributes redirectAttributes) {
        return courseService.findCourseDetails(courseId).map(course -> {
            model.addAttribute("courseDetails", course);
            model.addAttribute("courseId", courseId);
            String currentStatus = normalizedCourseStatus(String.valueOf(getCourseValue(course, "status")))
                    .toUpperCase(Locale.ROOT);
            String nextStatus = switch (currentStatus) {
                case "PUBLISHED" -> "ARCHIVED";
                case "ARCHIVED" -> "DRAFT";
                default -> "PUBLISHED";
            };
            model.addAttribute("courseNextStatus", nextStatus);
            model.addAttribute("courseNextStatusLabel", switch (nextStatus) {
                case "ARCHIVED" -> "Archived";
                case "DRAFT" -> "Unpublished";
                default -> "Published";
            });
            model.addAttribute("courseFields", toCourseDetailFields(course));
            Object thumbnail = getCourseValue(course, "thumbnail_url");
            String thumbnailUrl = thumbnail == null ? null : thumbnail.toString().trim();
            if (thumbnailUrl != null && !thumbnailUrl.isBlank()
                    && !thumbnailUrl.matches("(?i)^https?://.*") && thumbnailUrl.matches("(?i)^www\\..*")) {
                thumbnailUrl = "https://" + thumbnailUrl;
            }
            model.addAttribute("thumbnailUrl", thumbnailUrl == null || thumbnailUrl.isBlank() ? null : thumbnailUrl);
            return "pages/manager/course/course-detail";
        }).orElseGet(() -> {
            redirectAttributes.addFlashAttribute("courseError", "Không tìm thấy khóa học.");
            return "redirect:/manager/courses";
        });
    }

    /**
     * Tạo khóa học mới: kiểm tra dữ liệu form, lưu ảnh (tải lên hoặc URL) rồi tạo khóa học ở trạng thái DRAFT.
     */
    @PostMapping
    public String createCourse(@RequestParam(required = false) Long finalExamId,
                               @RequestParam(required = false) Long midtermExamId,
                               @RequestParam(required = false) String name,
                               @RequestParam(required = false) String level, @RequestParam(required = false) String price,
                               @RequestParam(required = false) String shortDescription, @RequestParam(required = false) String description,
                               @RequestParam(required = false) String objectives,
                               @RequestParam(required = false) String prerequisites, @RequestParam(required = false) String targetAudience,
                               @RequestParam(required = false) String thumbnailUrl, @RequestParam(required = false) String imageMode,
                               @RequestParam(required = false) MultipartFile imageFile, Model model,
                               RedirectAttributes redirectAttributes) {
        // Mã khóa học do hệ thống tự sinh khi lưu (CourseService.buildCourseCode), không nhận từ form.
        // Giá ưu đãi chỉ đặt khi sửa khóa học: tạo mới luôn không có ưu đãi, bỏ qua discountPrice nếu client gửi lên.
        Map<String, String> errors = validateCourseForm(name, level, price, null, shortDescription,
                description, objectives, prerequisites, targetAudience, thumbnailUrl, imageMode, imageFile, null);
        if (!errors.isEmpty()) return showInvalidCourseForm(model, errors,
                courseFormValues("", name, "", level, price, null, shortDescription, description,
                        objectives, prerequisites, targetAudience, thumbnailUrl, imageMode));
        try {
            String savedThumbnail = resolveThumbnailUrl(thumbnailUrl, imageFile);
            courseService.createCourse(clean(name), validLevel(level), validPrice(price), null,
                    cleanOptional(shortDescription), cleanOptional(description), savedThumbnail, cleanOptional(objectives),
                    cleanOptional(prerequisites), cleanOptional(targetAudience), finalExamId, midtermExamId);
            redirectAttributes.addFlashAttribute("courseSuccess", "Đã thêm khóa học.");
        } catch (IllegalArgumentException exception) {
            errors.put("imageFile", exception.getMessage());
            return showInvalidCourseForm(model, errors, courseFormValues("", name, "", level, price, null,
                    shortDescription, description, objectives, prerequisites, targetAudience, thumbnailUrl, imageMode));
        } catch (java.io.IOException exception) {
            log.error("Could not store course image", exception);
            errors.put("imageFile", "Không thể lưu ảnh khóa học. Vui lòng thử lại.");
            return showInvalidCourseForm(model, errors, courseFormValues("", name, "", level, price, null,
                    shortDescription, description, objectives, prerequisites, targetAudience, thumbnailUrl, imageMode));
        } catch (DataAccessException exception) {
            log.error("Could not create course", exception);
            redirectAttributes.addFlashAttribute("courseError", "Không thể hoàn tất thao tác thêm khóa học. Kiểm tra log ứng dụng để biết chi tiết.");
        }
        return "redirect:/manager/courses";
    }

    /**
     * Cập nhật khóa học: kiểm tra dữ liệu form, lưu ảnh mới nếu có rồi cập nhật thông tin.
     */
    @PostMapping("/{courseId}")
    public String updateCourse(@RequestParam(required = false) Long finalExamId,
                               @RequestParam(defaultValue = "false") boolean confirmMaintenance,
                               @RequestParam(required = false) Long midtermExamId,
                               @PathVariable long courseId, @RequestParam(required = false) String name,
                               @RequestParam(required = false) String level,
                               @RequestParam(required = false) String price, @RequestParam(required = false) String discountPrice,
                               @RequestParam(required = false) String shortDescription, @RequestParam(required = false) String description,
                               @RequestParam(required = false) String objectives, @RequestParam(required = false) String prerequisites,
                               @RequestParam(required = false) String targetAudience, @RequestParam(required = false) String thumbnailUrl,
                               @RequestParam(required = false) String imageMode, @RequestParam(required = false) MultipartFile imageFile,
                               Model model, RedirectAttributes redirectAttributes) {
        // Mã khóa học và cấp độ JLPT không sửa được: bỏ qua cấp độ gửi lên, luôn dùng cấp độ hiện có của khóa học.
        String currentLevel = existingCourseLevel(courseId);
        if (!currentLevel.isBlank()) level = currentLevel;
        Map<String, String> errors = validateCourseForm(name, level, price, discountPrice, shortDescription,
                description, objectives, prerequisites, targetAudience, thumbnailUrl, imageMode, imageFile, courseId);
        if (!errors.isEmpty()) return showInvalidCourseForm(model, errors,
                courseFormValues(String.valueOf(courseId), name, existingCourseCode(courseId), level, price, discountPrice,
                        shortDescription, description, objectives, prerequisites, targetAudience, thumbnailUrl, imageMode));
        try {
            if (!confirmMaintenance && (finalExamId != null || midtermExamId != null)
                    && courseService.findCourse(courseId).filter(c -> CourseService.isPublicStatus(c.status())).isPresent()) {
                throw new IllegalArgumentException("Vui lòng xác nhận chuyển khóa học về bản nháp và thông báo bảo trì.");
            }
            String savedThumbnail = resolveThumbnailUrl(thumbnailUrl, imageFile);
            courseService.updateCourse(courseId, clean(name), validLevel(level), validPrice(price), parseOptionalPrice(discountPrice),
                    cleanOptional(shortDescription), cleanOptional(description), savedThumbnail, cleanOptional(objectives),
                    cleanOptional(prerequisites), cleanOptional(targetAudience), finalExamId, midtermExamId, confirmMaintenance);
            redirectAttributes.addFlashAttribute("courseSuccess", "Đã cập nhật khóa học.");
        } catch (IllegalArgumentException exception) {
            errors.put("imageFile", exception.getMessage());
            return showInvalidCourseForm(model, errors, courseFormValues(String.valueOf(courseId), name,
                    existingCourseCode(courseId), level, price, discountPrice, shortDescription, description,
                    objectives, prerequisites, targetAudience, thumbnailUrl, imageMode));
        } catch (java.io.IOException exception) {
            log.error("Could not store image for course {}", courseId, exception);
            errors.put("imageFile", "Không thể lưu ảnh khóa học. Vui lòng thử lại.");
            return showInvalidCourseForm(model, errors, courseFormValues(String.valueOf(courseId), name,
                    existingCourseCode(courseId), level, price, discountPrice, shortDescription, description,
                    objectives, prerequisites, targetAudience, thumbnailUrl, imageMode));
        } catch (DataAccessException exception) {
            log.error("Could not update course {}", courseId, exception);
            redirectAttributes.addFlashAttribute("courseError", "Không thể hoàn tất thao tác cập nhật khóa học. Kiểm tra log ứng dụng để biết chi tiết.");
        }
        return "redirect:/manager/courses";
    }

    /**
     * Chuyển trạng thái khóa học (xuất bản, chuyển về nháp, lưu trữ).
     */
    @PostMapping("/{courseId}/status")
    public String transitionCourseStatus(@PathVariable long courseId, @RequestParam String status,
                                         RedirectAttributes redirectAttributes) {
        try {
            courseService.transitionCourseStatus(courseId, status);
            redirectAttributes.addFlashAttribute("courseSuccess", "Đã chuyển trạng thái khóa học.");
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("courseError", exception.getMessage());
        } catch (DataAccessException exception) {
            log.error("Could not transition course {} status", courseId, exception);
            redirectAttributes.addFlashAttribute("courseError", "Không thể chuyển trạng thái khóa học. Kiểm tra log ứng dụng để biết chi tiết.");
        }
        return "redirect:/manager/courses/" + courseId + "/view";
    }

    /**
     * Chuyển dữ liệu khóa học thành danh sách trường có nhãn tiếng Việt để hiển thị ở trang chi tiết.
     */
    private List<Map<String, Object>> toCourseDetailFields(Map<String, Object> course) {
        Map<String, String> labels = Map.ofEntries(
                Map.entry("id", "Mã khóa học"), Map.entry("course_id", "Mã khóa học"),
                Map.entry("title", "Tên khóa học"), Map.entry("course_title", "Tên khóa học"),
                Map.entry("slug", "Đường dẫn thân thiện"), Map.entry("code", "Mã khóa học"),
                Map.entry("level", "Cấp độ JLPT"), Map.entry("jlpt_level", "Cấp độ JLPT"),
                Map.entry("short_description", "Mô tả ngắn"), Map.entry("full_description", "Mô tả chi tiết"),
                Map.entry("description", "Mô tả"), Map.entry("price", "Giá khóa học"),
                Map.entry("discount_price", "Giá ưu đãi"), Map.entry("duration_hours", "Thời lượng (giờ)"),
                Map.entry("duration", "Thời lượng"), Map.entry("lesson_count", "Số bài học"),
                Map.entry("covered_skills", "Kỹ năng bao gồm"), Map.entry("objectives", "Mục tiêu khóa học"),
                Map.entry("target_audience", "Đối tượng học viên"), Map.entry("prerequisites", "Điều kiện tiên quyết"),
                Map.entry("status", "Trạng thái"), Map.entry("is_featured", "Khóa học nổi bật"),
                Map.entry("featured", "Khóa học nổi bật"), Map.entry("enrollment_count", "Số lượt đăng ký"),
                Map.entry("created_at", "Ngày tạo"),
                Map.entry("created_date", "Ngày tạo"), Map.entry("updated_at", "Ngày cập nhật"),
                Map.entry("published_at", "Ngày xuất bản"), Map.entry("published_date", "Ngày xuất bản"));
        NumberFormat moneyFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        Set<String> hiddenFields = Set.of("thumbnail_url", "id", "title", "course_title", "created_at",
                "created_date", "is_featured", "featured", "slug", "rating");
        return course.entrySet().stream().filter(entry -> !hiddenFields.contains(entry.getKey().toLowerCase(Locale.ROOT)))
                .map(entry -> {
            String key = entry.getKey(); Object value = entry.getValue();
            Map<String, Object> field = new LinkedHashMap<>();
            field.put("label", labels.getOrDefault(key.toLowerCase(Locale.ROOT), key));
            field.put("status", "status".equalsIgnoreCase(key));
            if ("status".equalsIgnoreCase(key)) {
                String status = value == null ? "" : value.toString();
                String normalizedStatus = normalizedCourseStatus(status);
                field.put("displayValue", courseStatusLabel(status));
                field.put("statusClass", "PUBLISHED".equalsIgnoreCase(normalizedStatus) || "published".equalsIgnoreCase(normalizedStatus)
                        ? "bg-success"
                        : "ARCHIVED".equalsIgnoreCase(normalizedStatus) ? "bg-secondary" : "bg-warning text-dark");
            } else if (("price".equalsIgnoreCase(key) || "discount_price".equalsIgnoreCase(key)) && value instanceof Number number) {
                field.put("displayValue", moneyFormat.format(number.doubleValue()) + " VND");
            } else {
                field.put("displayValue", value == null ? "—" : value);
            }
            return field;
        }).toList();
    }

    /**
     * Kiểm tra dữ liệu form khóa học (tên, mã, cấp độ, giá, mô tả, ảnh...) và trả về map lỗi theo từng trường.
     */
    private Map<String, String> validateCourseForm(String name, String level, String price,
            String discountPrice, String shortDescription, String description, String objectives,
            String prerequisites, String targetAudience, String thumbnailUrl, String imageMode,
            MultipartFile imageFile, Long courseId) {
        Map<String, String> errors = new LinkedHashMap<>();
        String cleanName = name == null ? "" : name.trim();

        if (cleanName.isEmpty()) errors.put("name", "Vui lòng nhập tên khóa học.");
        else if (cleanName.length() > 255) errors.put("name", "Tên khóa học tối đa 255 ký tự.");
        else if (courseService.isTitleInUse(cleanName, courseId)) errors.put("name", "Tên khóa học này đã được sử dụng.");

        try { validLevel(level); }
        catch (IllegalArgumentException exception) { errors.put("level", exception.getMessage()); }

        Double basePrice = parsePriceField(price, "price", true, errors);
        Double promotionalPrice = parsePriceField(discountPrice, "discountPrice", false, errors);
        // Bỏ trống = không có giá ưu đãi; nhập 0 = khóa học miễn phí.
        if (promotionalPrice != null && promotionalPrice > 0
                && basePrice != null && promotionalPrice >= basePrice) {
            errors.put("discountPrice", "Giá ưu đãi phải thấp hơn giá gốc (nhập 0 nếu muốn miễn phí, bỏ trống nếu không có ưu đãi).");
        }

        String cleanShortDesc = shortDescription == null ? "" : shortDescription.trim();
        if (cleanShortDesc.isEmpty()) errors.put("shortDescription", "Vui lòng nhập mô tả ngắn.");
        else if (cleanShortDesc.length() > 500) errors.put("shortDescription", "Mô tả ngắn tối đa 500 ký tự.");

        String cleanObjectives = objectives == null ? "" : objectives.trim();
        if (cleanObjectives.isEmpty()) errors.put("objectives", "Vui lòng nhập mục tiêu khóa học.");
        else if (cleanObjectives.length() > 5000) errors.put("objectives", "Mục tiêu khóa học tối đa 5000 ký tự.");

        checkMaxLength(description, 2000, "description", "Mô tả chi tiết", errors);
        checkMaxLength(prerequisites, 2000, "prerequisites", "Điều kiện tiên quyết", errors);
        checkMaxLength(targetAudience, 2000, "targetAudience", "Đối tượng học viên", errors);

        boolean fileMode = "file".equalsIgnoreCase(imageMode)
                || (imageMode == null && courseImageStorageService.hasFile(imageFile));
        if (fileMode && courseImageStorageService.hasFile(imageFile)) {
            try { courseImageStorageService.validate(imageFile); }
            catch (IllegalArgumentException exception) { errors.put("imageFile", exception.getMessage()); }
            catch (java.io.IOException exception) { errors.put("imageFile", "Không thể đọc file ảnh đã chọn."); }
        } else if (!fileMode) {
            try { validThumbnailUrl(thumbnailUrl); }
            catch (IllegalArgumentException exception) { errors.put("thumbnailUrl", exception.getMessage()); }
        }
        return errors;
    }

    /**
     * Đọc giá từ form (số nguyên từ 0 trở lên); bỏ trống trường bắt buộc, sai định dạng hoặc âm thì ghi lỗi vào map và trả về null.
     */
    private Double parsePriceField(String rawValue, String field, boolean required, Map<String, String> errors) {
        String value = rawValue == null ? "" : rawValue.trim();
        if (value.isEmpty()) {
            if (required) errors.put(field, "Vui lòng nhập giá khóa học.");
            return null;
        }
        try {
            // Giá lưu trong DB là Double nên form sửa điền sẵn dạng "500000.0": chấp nhận phần thập phân bằng 0.
            java.math.BigDecimal parsed = new java.math.BigDecimal(value);
            if (parsed.signum() < 0) {
                errors.put(field, "Giá phải là số nguyên từ 0 trở lên.");
                return null;
            }
            if (parsed.stripTrailingZeros().scale() > 0) {
                errors.put(field, "Vui lòng nhập một số nguyên hợp lệ.");
                return null;
            }
            return (double) parsed.longValueExact();
        } catch (NumberFormatException | ArithmeticException exception) {
            errors.put(field, "Vui lòng nhập một số nguyên hợp lệ.");
            return null;
        }
    }

    /**
     * Ghi lỗi nếu giá trị vượt quá độ dài tối đa.
     */
    private void checkMaxLength(String value, int max, String field, String label, Map<String, String> errors) {
        if (value != null && value.length() > max) errors.put(field, label + " tối đa " + max + " ký tự.");
    }

    /**
     * Gom dữ liệu đã nhập để hiển thị lại form khi có lỗi.
     */
    private Map<String, Object> courseFormValues(String id, String name, String code, String level,
            String price, String discountPrice, String shortDescription, String description,
            String objectives, String prerequisites, String targetAudience, String thumbnailUrl, String imageMode) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("id", id); form.put("name", name == null ? "" : name); form.put("code", code == null ? "" : code);
        form.put("level", level == null || level.isBlank() ? "N5" : level);
        form.put("price", price == null ? "" : price); form.put("discountPrice", discountPrice == null ? "" : discountPrice);
        form.put("shortDescription", shortDescription == null ? "" : shortDescription);
        form.put("description", description == null ? "" : description);
        form.put("objectives", objectives == null ? "" : objectives);
        form.put("prerequisites", prerequisites == null ? "" : prerequisites);
        form.put("targetAudience", targetAudience == null ? "" : targetAudience);
        form.put("thumbnailUrl", thumbnailUrl == null ? "" : thumbnailUrl);
        form.put("imageMode", "url".equalsIgnoreCase(imageMode) ? "url" : "file");
        return form;
    }

    /**
     * Hiển thị lại trang danh sách với form khóa học và các lỗi kiểm tra.
     */
    private String showInvalidCourseForm(Model model, Map<String, String> errors, Map<String, Object> form) {
        model.addAttribute("courseErrors", errors);
        model.addAttribute("courseForm", form);
        model.addAttribute("courseError", "Vui lòng kiểm tra các trường được đánh dấu.");
        return courses(model);
    }

    /**
     * Chuyển một khóa học thành dữ liệu hiển thị ở trang danh sách (giá cuối, thời lượng, trạng thái...).
     */
    private Map<String, Object> toCourseView(CourseOption row) {
        Map<String, Object> course = new LinkedHashMap<>();
        course.put("id", row.id()); course.put("name", row.title()); course.put("code", row.code()); course.put("level", row.level());
        course.put("description", row.shortDescription()); course.put("thumbnailUrl", row.thumbnailUrl());
        course.put("price", row.price()); course.put("discountPrice", row.discountPrice());
        try {
            course.put("finalPrice", priceCalculator.calculateFinalPrice(row.price(), row.discountPrice()));
            course.put("priceInvalid", false);
        } catch (IllegalArgumentException exception) {
            course.put("priceInvalid", true);
        }
        course.put("durationLabel", row.durationMinutes() == null ? "Chưa xác định" : formatDuration(row.durationMinutes()));
        course.put("coveredSkills", row.coveredSkills());
        course.put("featured", row.featured()); course.put("status", row.status());
        course.put("statusLabel", courseStatusLabel(row.status()));
        course.put("statusFilterValue", normalizedCourseStatus(row.status()));
        course.put("lessonCount", row.lessonCount()); course.put("createdAt", "-");
        return course;
    }

    /**
     * Lấy giá trị đầu tiên khác null theo danh sách tên cột (không phân biệt hoa thường).
     */
    private Object getCourseValue(Map<String, Object> course, String... keys) {
        for (String key : keys) {
            for (Map.Entry<String, Object> entry : course.entrySet()) {
                if (key.equalsIgnoreCase(entry.getKey()) && entry.getValue() != null) return entry.getValue();
            }
        }
        return "";
    }

    /**
     * Cắt khoảng trắng, chuỗi rỗng thì trả về null.
     */
    private String cleanOptional(String value) { if (value == null) return null; String cleaned = value.trim(); return cleaned.isEmpty() ? null : cleaned; }
    /**
     * Cấp độ JLPT hiện có của khóa học; cấp độ cố định từ lúc tạo vì đề giữa kỳ/cuối kỳ được dựng theo cấp độ này.
     * Không đọc được thì trả về chuỗi rỗng.
     */
    private String existingCourseLevel(long courseId) {
        try {
            return courseService.findCourseDetails(courseId)
                    .map(course -> getCourseValue(course, "jlpt_level", "level"))
                    .map(String::valueOf)
                    .orElse("");
        } catch (DataAccessException exception) {
            log.warn("Could not read level of course {}", courseId, exception);
            return "";
        }
    }
    /**
     * Mã hiện có của khóa học (để hiển thị lại trên form sửa khi có lỗi); không đọc được thì trả về chuỗi rỗng.
     */
    private String existingCourseCode(long courseId) {
        try {
            return courseService.findCourseDetails(courseId)
                    .map(course -> getCourseValue(course, "code", "course_code"))
                    .map(String::valueOf)
                    .orElse("");
        } catch (DataAccessException exception) {
            log.warn("Could not read code of course {}", courseId, exception);
            return "";
        }
    }
    /**
     * Đổi số phút sang dạng chữ (ví dụ "2 giờ 30 phút").
     */
    private String formatDuration(Integer minutes) {
        int total = minutes == null ? 0 : Math.max(0, minutes);
        int hours = total / 60;
        int remainingMinutes = total % 60;
        if (hours == 0) return total + " phút";
        return remainingMinutes == 0 ? hours + " giờ" : hours + " giờ " + remainingMinutes + " phút";
    }
    /**
     * Kiểm tra đường dẫn ảnh: URL http/https hợp lệ hoặc ảnh đã tải lên (/uploads/courses/...), tối đa 500 ký tự.
     */
    private String validThumbnailUrl(String value) {
        String url = cleanOptional(value);
        if (url == null) return null;
        boolean publicUrl = false;
        try {
            java.net.URI parsed = java.net.URI.create(url);
            publicUrl = ("http".equalsIgnoreCase(parsed.getScheme()) || "https".equalsIgnoreCase(parsed.getScheme()))
                    && parsed.getHost() != null && parsed.getUserInfo() == null;
        } catch (IllegalArgumentException ignored) { }
        boolean uploadedImage = url.matches("^/uploads/courses/[A-Za-z0-9-]+\\.(?i:jpg|jpeg|png)$");
        if (url.length() > 500 || (!publicUrl && !uploadedImage)) {
            throw new IllegalArgumentException("Đường dẫn ảnh phải là URL http/https hợp lệ hoặc ảnh đã tải lên, tối đa 500 ký tự.");
        }
        return url;
    }
    /**
     * Ưu tiên ảnh tải lên, nếu không có thì dùng URL ảnh đã nhập.
     */
    private String resolveThumbnailUrl(String value, MultipartFile imageFile) throws java.io.IOException {
        if (courseImageStorageService.hasFile(imageFile)) return courseImageStorageService.store(imageFile);
        return validThumbnailUrl(value);
    }
    /** Hiển thị giá dạng số nguyên ("500000" thay vì "500000.0") để form sửa gửi lại đúng định dạng. */
    private Object formatPriceForForm(Object value) {
        if (value instanceof Number number) {
            double amount = number.doubleValue();
            if (amount == Math.rint(amount) && !Double.isInfinite(amount)) return String.valueOf((long) amount);
            return java.math.BigDecimal.valueOf(amount).toPlainString();
        }
        return value;
    }
    /**
     * Đọc giá, để trống thì là 0.
     */
    private Double validPrice(String price) {
        Double parsed = parseOptionalPrice(price);
        return parsed == null ? 0d : parsed;
    }
    /**
     * Đọc giá, để trống thì trả về null.
     */
    private Double parseOptionalPrice(String price) {
        if (price == null || price.isBlank()) return null;
        return Double.parseDouble(price.trim());
    }
    /**
     * Kiểm tra tên khóa học không trống và tối đa 255 ký tự.
     */
    private String clean(String name) { String value = name == null ? "" : name.trim(); if (value.isBlank() || value.length() > 255) throw new IllegalArgumentException("Tên khóa học không được để trống và tối đa 255 ký tự."); return value; }
    /**
     * Kiểm tra cấp độ JLPT thuộc N5–N1.
     */
    private String validLevel(String level) { String value = level == null ? "" : level.trim().toUpperCase(); if (!List.of("N5", "N4", "N3", "N2", "N1").contains(value)) throw new IllegalArgumentException("Vui lòng chọn cấp độ JLPT hợp lệ."); return value; }
    /**
     * Nhãn hiển thị của trạng thái khóa học (Published, Unpublished, Archived).
     */
    private String courseStatusLabel(String status) {
        if ("PUBLISHED".equalsIgnoreCase(status) || "ACTIVE".equalsIgnoreCase(status)) return "Published";
        if ("UNPUBLISHED".equalsIgnoreCase(status) || "INACTIVE".equalsIgnoreCase(status) || "DRAFT".equalsIgnoreCase(status)) return "Unpublished";
        if ("ARCHIVED".equalsIgnoreCase(status)) return "Archived";
        return status;
    }
    /**
     * Chuẩn hóa trạng thái cũ (ACTIVE, INACTIVE, UNPUBLISHED) về trạng thái hiện dùng.
     */
    private String normalizedCourseStatus(String status) {
        if ("ACTIVE".equalsIgnoreCase(status)) return "published";
        if ("INACTIVE".equalsIgnoreCase(status) || "UNPUBLISHED".equalsIgnoreCase(status)) return "DRAFT";
        return status == null ? null : status.toUpperCase();
    }
}
