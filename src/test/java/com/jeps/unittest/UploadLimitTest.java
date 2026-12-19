package com.jeps.unittest;

import com.jeps.common.config.UploadLimitAdvice;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartResolver;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
class UploadLimitTest {
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = Mvc.of(new UploadLimitAdvice());
        MultipartResolver resolver = mock(MultipartResolver.class);
        when(resolver.isMultipart(any())).thenReturn(true);
        when(resolver.resolveMultipart(any())).thenThrow(new MaxUploadSizeExceededException(52428800));
        ReflectionTestUtils.setField(mvc.getDispatcherServlet(), "multipartResolver", resolver);
    }

    @Test
    void returnsToLocalFormWithoutQueryAndShowsBothLimits() throws Exception {
        mvc.perform(post("/manager/questions/7").contentType(MediaType.MULTIPART_FORM_DATA)
                        .header("Referer", "http://localhost/manager/questions/7/edit?draft=1"))
                .andExpect(redirectedUrl("/manager/questions/7/edit"))
                .andExpect(flash().attribute("errorMessage", allOf(containsString("50 MB"), containsString("60 MB"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.org/manager/questions/new", "http://localhost:9000/profile",
            "//example.org/path", "http://localhost//example.org/path", "invalid url"})
    void unsafeRefererFallsBackToList(String referer) throws Exception {
        mvc.perform(post("/manager/exams/7/import").contentType(MediaType.MULTIPART_FORM_DATA).header("Referer", referer))
                .andExpect(redirectedUrl("/manager/exams")).andExpect(flash().attributeExists("errorMessage"));
    }

    @Test
    void missingRefererFallsBackToProfile() throws Exception {
        mvc.perform(post("/profile/avatar").contentType(MediaType.MULTIPART_FORM_DATA))
                .andExpect(redirectedUrl("/profile")).andExpect(flash().attributeExists("errorMessage"));
    }

    @Test
    void ajaxReceivesPayloadTooLarge() throws Exception {
        mvc.perform(post("/manager/lessons").contentType(MediaType.MULTIPART_FORM_DATA)
                        .header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.message", containsString("50 MB")));
    }

    @Test
    void jsonReceivesPayloadTooLarge() throws Exception {
        mvc.perform(post("/manager/courses").contentType(MediaType.MULTIPART_FORM_DATA).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.message", containsString("60 MB")));
    }
}
