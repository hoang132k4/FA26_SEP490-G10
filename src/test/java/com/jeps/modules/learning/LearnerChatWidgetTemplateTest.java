package com.jeps.modules.learning;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class LearnerChatWidgetTemplateTest {

    @Test
    void learnerAndPublicLayoutsIncludeSharedChatWidget() throws IOException {
        String learnerLayout = resource("templates/layouts/learner-layout.html");
        String publicLayout = resource("templates/layouts/public-layout.html");

        assertThat(learnerLayout).contains("fragments/learner-chat :: widget");
        assertThat(publicLayout).contains("fragments/learner-chat :: widget");
    }

    @Test
    void chatWidgetIsRenderedOnlyForLearners() throws IOException {
        String widget = resource("templates/fragments/learner-chat.html");

        assertThat(widget)
                .contains("th:if=\"${currentRole == 'LEARNER'}\"")
                .contains("id=\"jlptChat\"")
                .contains("/css/jlpt-chat.css")
                .contains("/js/jlpt-chat.js");
    }

    private String resource(String path) throws IOException {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(path)) {
            assertThat(input).as("resource %s", path).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
