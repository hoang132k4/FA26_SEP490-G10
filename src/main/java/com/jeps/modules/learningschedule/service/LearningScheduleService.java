package com.jeps.modules.learningschedule.service;

import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.*;


public interface LearningScheduleService {

    /**
     * Lấy thông tin lịch trình học tập thực tế của học viên đang đăng nhập (UC-27).
     * Tuyệt đối không sinh dữ liệu giả lập. Nếu chưa có, trả về hasPath = false.
     *
     * @param username Email hoặc username của học viên đã xác thực
     * @return DTO lịch trình học tập thực tế
     */
    LearningScheduleResponse getLearningSchedule(String username);

    /**
     * Lấy thông tin lịch trình học tập thực tế của học viên cho một khóa học cụ thể mà học viên đã đăng ký.
     *
     * @param username Email hoặc username của học viên đã xác thực
     * @param courseId ID khóa học cần xem lộ trình (phải là khóa học người dùng đã đăng ký)
     * @return DTO lịch trình học tập thực tế
     */
    LearningScheduleResponse getLearningSchedule(String username, Long courseId);

    /**
     * Lưu gói ôn tập bổ trợ AI đã được học viên Chấp nhận (Accept) vào DB kèm mốc Thứ 7 kết thúc tuần.
     */
    String saveAcceptedAiPlan(String username, Long courseId, String planJson);

    /**
     * Lấy danh sách lịch sử các gói ôn bổ trợ AI đã lưu/cập nhật cho khóa học.
     */
    java.util.List<LearningRecommendationHistoryDto> getRecommendationHistory(String username, Long courseId);
}

