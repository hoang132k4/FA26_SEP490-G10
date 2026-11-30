package com.jeps.modules.dashboard.controller;

import com.jeps.modules.manager.reports.dto.ManagerReportData;
import com.jeps.modules.manager.reports.dto.ManagerReportType;
import com.jeps.modules.manager.reports.service.ManagerReportService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.ui.ExtendedModelMap;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ManagerReportExportTest {

    @Test
    void managerHomeRedirectsToDashboard() {
        ManagerController controller = new ManagerController(mock(ManagerReportService.class));

        assertThat(controller.managerHome()).isEqualTo("redirect:/manager/dashboard");
    }

    @Test
    void reportsDefaultsToExamResultsAndPassesInclusiveDateRange() {
        ManagerReportService reportService = mock(ManagerReportService.class);
        ManagerReportData defaultReport = new ManagerReportData(
                "exam-results", "Báo cáo kết quả thi", ManagerReportType.EXAM_RESULTS.headers(), List.of());
        LocalDate sameDay = LocalDate.parse("2026-10-01");
        ManagerReportData courseReport = new ManagerReportData(
                "course-enrollments", ManagerReportType.COURSE_ENROLLMENTS.label(),
                ManagerReportType.COURSE_ENROLLMENTS.headers(), List.of());
        when(reportService.getReport("exam-results", null, null)).thenReturn(defaultReport);
        when(reportService.getReport("course-enrollments", sameDay, sameDay)).thenReturn(courseReport);
        ManagerController controller = new ManagerController(reportService);
        ExtendedModelMap defaultModel = new ExtendedModelMap();
        ExtendedModelMap sameDayModel = new ExtendedModelMap();

        assertThat(controller.reports(null, null, null, defaultModel))
                .isEqualTo("pages/manager/report/manager-reports");
        assertThat(defaultModel.getAttribute("selectedType")).isEqualTo("exam-results");
        assertThat(defaultModel.getAttribute("from")).isEqualTo("");
        assertThat(defaultModel.getAttribute("to")).isEqualTo("");
        assertThat((ManagerReportType[]) defaultModel.getAttribute("reportTypes"))
                .containsExactly(ManagerReportType.EXAM_RESULTS, ManagerReportType.COURSE_ENROLLMENTS);
        assertThat(defaultModel.getAttribute("reportError")).isNull();
        assertThat(defaultModel.getAttribute("report")).isEqualTo(defaultReport);

        assertThat(controller.reports("course-enrollments", sameDay, sameDay, sameDayModel))
                .isEqualTo("pages/manager/report/manager-reports");
        assertThat(sameDayModel.getAttribute("from")).isEqualTo(sameDay);
        assertThat(sameDayModel.getAttribute("to")).isEqualTo(sameDay);
        assertThat(sameDayModel.getAttribute("reportError")).isNull();
        assertThat(sameDayModel.getAttribute("report")).isEqualTo(courseReport);
        verify(reportService).getReport("exam-results", null, null);
        verify(reportService).getReport("course-enrollments", sameDay, sameDay);
    }

    @Test
    void exportsCsvWithEscapedCellsAndFormulaProtection() {
        ManagerReportService reportService = mock(ManagerReportService.class);
        when(reportService.getReport("exam-results", null, null)).thenReturn(new ManagerReportData(
                "exam-results", "Báo cáo kết quả thi", List.of("Học viên", "Bài thi"),
                List.of(List.of("=1+1", "Bài thi \"N5\""))));
        ManagerController controller = new ManagerController(reportService);

        ResponseEntity<byte[]> response = controller.exportReport("exam-results", null, null);
        String csv = new String(response.getBody(), StandardCharsets.UTF_8);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"manager-report-exam-results.csv\"");
        assertThat(csv).startsWith("\uFEFF\"Học viên\",\"Bài thi\"");
        assertThat(csv).contains("\"'=1+1\",\"Bài thi \"\"N5\"\"\"");
    }

    @Test
    void exportsCourseReportAsUtf8CsvAttachmentWithBomAndRows() {
        ManagerReportService reportService = mock(ManagerReportService.class);
        ManagerReportData report = new ManagerReportData(
                "course-enrollments", ManagerReportType.COURSE_ENROLLMENTS.label(),
                ManagerReportType.COURSE_ENROLLMENTS.headers(),
                List.of(List.of("12", "Nguyễn Văn A", "N5 Cơ bản", "N5", "100", "COMPLETED", "15/10/2026 12:00")));
        when(reportService.getReport("course-enrollments", null, null)).thenReturn(report);

        ResponseEntity<byte[]> response = new ManagerController(reportService)
                .exportReport("course-enrollments", null, null);
        String csv = new String(response.getBody(), StandardCharsets.UTF_8);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"manager-report-course-enrollments.csv\"");
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(new MediaType("text", "csv", StandardCharsets.UTF_8));
        assertThat(csv).startsWith("\uFEFF");
        assertThat(csv).contains("\"12\",\"Nguyễn Văn A\",\"N5 Cơ bản\",\"N5\",\"100\",\"COMPLETED\"");
        assertThat(csv).endsWith("\r\n");
    }

    @Test
    void exportsHeaderOnlyForEmptyReportAndProtectsFormulaLikeAndNullCells() {
        ManagerReportService reportService = mock(ManagerReportService.class);
        List<String> headers = List.of("A", "B", "C", "D", "E", "F");
        List<String> row = Arrays.asList("=1+1", "+SUM(A1)", "@cmd", "-5", "Tên \"đặc biệt\"", null);
        when(reportService.getReport("exam-results", null, null)).thenReturn(
                new ManagerReportData("exam-results", "Exam", headers, List.of()),
                new ManagerReportData("exam-results", "Exam", headers, List.of(row)));
        ManagerController controller = new ManagerController(reportService);

        String emptyCsv = new String(controller.exportReport("exam-results", null, null).getBody(),
                StandardCharsets.UTF_8);
        String escapedCsv = new String(controller.exportReport("exam-results", null, null).getBody(),
                StandardCharsets.UTF_8);

        assertThat(emptyCsv).isEqualTo("\uFEFF\"A\",\"B\",\"C\",\"D\",\"E\",\"F\"\r\n");
        assertThat(escapedCsv).contains(
                "\"'=1+1\",\"'+SUM(A1)\",\"'@cmd\",\"'-5\",\"Tên \"\"đặc biệt\"\"\",\"\"");
    }

    @Test
    void reportPageFallsBackForUnknownTypeAndSkipsQueryForReversedDateRange() {
        ManagerReportService reportService = mock(ManagerReportService.class);
        ManagerReportData report = new ManagerReportData(
                "exam-results", "Báo cáo kết quả thi", List.of("Học viên"), List.of());
        when(reportService.getReport("exam-results", null, null)).thenReturn(report);
        ManagerController controller = new ManagerController(reportService);
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.reports("unknown", null, null, model))
                .isEqualTo("pages/manager/report/manager-reports");
        assertThat(model.getAttribute("selectedType")).isEqualTo("exam-results");
        assertThat(model.getAttribute("reportError")).isNotNull();
        assertThat(model.getAttribute("report")).isEqualTo(report);
        verify(reportService).getReport("exam-results", null, null);

        ManagerReportService reversedRangeService = mock(ManagerReportService.class);
        ManagerController reversedRangeController = new ManagerController(reversedRangeService);
        ExtendedModelMap reversedRangeModel = new ExtendedModelMap();
        LocalDate from = LocalDate.parse("2026-10-02");
        LocalDate to = LocalDate.parse("2026-10-01");

        assertThat(reversedRangeController.reports("course-enrollments", from, to, reversedRangeModel))
                .isEqualTo("pages/manager/report/manager-reports");
        assertThat(reversedRangeModel.getAttribute("report"))
                .isEqualTo(new ManagerReportData(
                        "course-enrollments", ManagerReportType.COURSE_ENROLLMENTS.label(),
                        ManagerReportType.COURSE_ENROLLMENTS.headers(), List.of()));
        assertThat(reversedRangeModel.getAttribute("reportError")).isNotNull();
        verifyNoInteractions(reversedRangeService);
    }

    @Test
    void reportPageUsesEmptyReportWhenDataAccessFails() {
        ManagerReportService reportService = mock(ManagerReportService.class);
        LocalDate from = LocalDate.parse("2026-10-01");
        LocalDate to = LocalDate.parse("2026-10-31");
        when(reportService.getReport("course-enrollments", from, to))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        ManagerController controller = new ManagerController(reportService);
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.reports("course-enrollments", from, to, model))
                .isEqualTo("pages/manager/report/manager-reports");
        assertThat(model.getAttribute("reportError")).isNotNull();
        assertThat(((ManagerReportData) model.getAttribute("report")).rows()).isEmpty();
        verify(reportService).getReport("course-enrollments", from, to);
    }

    @Test
    void rejectsInvalidExportRequestsAndReturnsUnavailableWhenExportQueryFails() {
        ManagerReportService invalidRequestService = mock(ManagerReportService.class);
        ManagerController invalidRequestController = new ManagerController(invalidRequestService);

        ResponseEntity<byte[]> unknownType = invalidRequestController.exportReport("unknown", null, null);
        ResponseEntity<byte[]> reversedRange = invalidRequestController.exportReport(
                "exam-results", LocalDate.parse("2026-10-02"), LocalDate.parse("2026-10-01"));

        assertThat(unknownType.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(reversedRange.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(invalidRequestService);

        ManagerReportService failingService = mock(ManagerReportService.class);
        when(failingService.getReport("exam-results", null, null))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        ResponseEntity<byte[]> failedExport = new ManagerController(failingService)
                .exportReport("exam-results", null, null);

        assertThat(failedExport.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verify(failingService).getReport("exam-results", null, null);
    }
}
