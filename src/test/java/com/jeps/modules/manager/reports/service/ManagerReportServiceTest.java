package com.jeps.modules.manager.reports.service;

import com.jeps.modules.manager.reports.dto.ManagerReportData;
import com.jeps.modules.manager.reports.dto.ManagerReportType;
import com.jeps.modules.manager.reports.repository.ManagerReportRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ManagerReportServiceTest {

    private ManagerReportRepository reportRepository;
    private ManagerReportService reportService;

    @BeforeEach
    void setUp() {
        reportRepository = mock(ManagerReportRepository.class);
        reportService = new ManagerReportService(reportRepository);
    }

    @Test
    void reportTypeFromDefaultsNullAndBlankValuesToExamResults() {
        assertThat(ManagerReportType.from(null)).isEqualTo(ManagerReportType.EXAM_RESULTS);
        assertThat(ManagerReportType.from("")).isEqualTo(ManagerReportType.EXAM_RESULTS);
        assertThat(ManagerReportType.from("   ")).isEqualTo(ManagerReportType.EXAM_RESULTS);
    }

    @Test
    void reportTypeFromNormalizesExamResultAndCourseEnrollmentVariants() {
        for (String value : new String[]{"exam-results", "EXAM-RESULTS", " Exam-Results "}) {
            assertThat(ManagerReportType.from(value)).isEqualTo(ManagerReportType.EXAM_RESULTS);
        }
        for (String value : new String[]{"course-enrollments", "COURSE-ENROLLMENTS", " Course-Enrollments "}) {
            assertThat(ManagerReportType.from(value)).isEqualTo(ManagerReportType.COURSE_ENROLLMENTS);
        }
    }

    @Test
    void reportTypeFromRejectsUnknownNamesAndEnumConstantSpellings() {
        for (String value : new String[]{"revenue", "EXAM_RESULTS", "exam results"}) {
            assertThatThrownBy(() -> ManagerReportType.from(value))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void reportTypesExposeExpectedHeadersAndLabels() {
        assertThat(ManagerReportType.EXAM_RESULTS.headers()).containsExactly(
                "Mã học viên", "Học viên", "Bài thi", "JLPT", "Điểm", "Tỷ lệ (%)", "Kết quả", "Ngày hoàn thành");
        assertThat(ManagerReportType.EXAM_RESULTS.label()).isEqualTo("Báo cáo kết quả thi");
        assertThat(ManagerReportType.COURSE_ENROLLMENTS.headers()).containsExactly(
                "Mã học viên", "Học viên", "Khóa học", "JLPT", "Tiến độ (%)", "Trạng thái", "Ngày đăng ký");
        assertThat(ManagerReportType.COURSE_ENROLLMENTS.label()).isEqualTo("Báo cáo đăng ký khóa học");
    }

    @Test
    void getReportWrapsExamRowsWithTypeMetadataAndDateRange() {
        LocalDate from = LocalDate.parse("2026-10-01");
        LocalDate to = LocalDate.parse("2026-10-31");
        List<List<String>> rows = List.of(List.of("5", "Learner", "N5 mock", "N5", "120", "66.67", "Đạt", "15/10/2026 12:00"));
        when(reportRepository.findReportRows(ManagerReportType.EXAM_RESULTS, from, to)).thenReturn(rows);

        ManagerReportData report = reportService.getReport("exam-results", from, to);

        assertThat(report).isEqualTo(new ManagerReportData(
                "exam-results", ManagerReportType.EXAM_RESULTS.label(),
                ManagerReportType.EXAM_RESULTS.headers(), rows));
        verify(reportRepository).findReportRows(ManagerReportType.EXAM_RESULTS, from, to);
    }

    @Test
    void getReportSupportsCourseWithoutDatesAndNullTypeDefaultsToExamResults() {
        when(reportRepository.findReportRows(ManagerReportType.COURSE_ENROLLMENTS, null, null)).thenReturn(List.of());
        when(reportRepository.findReportRows(ManagerReportType.EXAM_RESULTS, null, null)).thenReturn(List.of());

        ManagerReportData course = reportService.getReport("course-enrollments", null, null);
        ManagerReportData defaultReport = reportService.getReport(null, null, null);

        assertThat(course.type()).isEqualTo("course-enrollments");
        assertThat(course.rows()).isEmpty();
        assertThat(defaultReport.type()).isEqualTo("exam-results");
        verify(reportRepository).findReportRows(ManagerReportType.COURSE_ENROLLMENTS, null, null);
        verify(reportRepository).findReportRows(ManagerReportType.EXAM_RESULTS, null, null);
    }

    @Test
    void getReportPassesOpenEndedFromDateAndRejectsInvalidTypeBeforeQuerying() {
        LocalDate from = LocalDate.parse("2026-06-01");
        when(reportRepository.findReportRows(ManagerReportType.EXAM_RESULTS, from, null)).thenReturn(List.of());

        assertThat(reportService.getReport("exam-results", from, null).rows()).isEmpty();
        verify(reportRepository).findReportRows(ManagerReportType.EXAM_RESULTS, from, null);

        clearInvocations(reportRepository);
        assertThatThrownBy(() -> reportService.getReport("revenue", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(reportRepository);
    }
}
