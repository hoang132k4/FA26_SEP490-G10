package com.jeps.unittest;

import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.manager.flashcards.controller.ManagerFlashcardController;
import com.jeps.modules.manager.flashcards.repository.ManagerFlashcardRepository;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ManagerPersonalDeckTest {
    private MockMvc mvc;
    private JdbcTemplate db;

    @BeforeEach
    void setup() {
        db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"));
        db.batchUpdate("CREATE TABLE users(user_id BIGINT, role VARCHAR, full_name VARCHAR)",
                "INSERT INTO users VALUES(1,'LEARNER','Nguyễn An'),(2,'MANAGER','Minh'),(3,'ADMIN','Bình')",
                "CREATE TABLE flashcards(flashcard_id BIGINT PRIMARY KEY, lesson_id BIGINT, front_content VARCHAR,"
                        + "back_content VARCHAR, vocabulary VARCHAR, reading VARCHAR, meaning VARCHAR, example_sentence VARCHAR,"
                        + "jlpt_level VARCHAR, review_status VARCHAR, creator_id BIGINT, custom_deck_name VARCHAR, is_custom BOOLEAN)",
                "INSERT INTO flashcards(flashcard_id,lesson_id,vocabulary,meaning,creator_id,custom_deck_name,is_custom) VALUES "
                        + "(1,NULL,'猫','mèo',1,'A',true),(2,NULL,'犬','chó',1,'A',true),(3,5,'水','nước',2,'B',true),"
                        + "(4,5,'火','lửa',3,'C',true),(5,5,'山','núi',NULL,'D',false),(6,NULL,'川','sông',NULL,'E',true)");
        var lessons = mock(LessonRepository.class);
        when(lessons.existsById(5L)).thenReturn(true);
        var service = new ManagerFlashcardService(new ManagerFlashcardRepository(db), lessons);
        mvc = Mvc.of(new ManagerFlashcardController(service, mock(UserRepository.class)));
    }

    @Test
    void officialTotalsAndStudentNamesAreSeparate() throws Exception {
        mvc.perform(get("/manager/flashcards"))
                .andExpect(model().attribute("flashcardSetCount", 3))
                .andExpect(model().attribute("flashcardCount", 3))
                .andExpect(model().attribute("personalSets", hasSize(2)))
                .andExpect(model().attribute("personalSets", hasItem(hasProperty("creatorName", is("Nguyễn An")))))
                .andExpect(model().attribute("personalSets", hasItem(hasProperty("creatorName", is("Không xác định")))));
    }

    @Test
    void viewPersonalDeckWithoutEditForm() throws Exception {
        mvc.perform(get("/manager/flashcards/sets/1/view")).andExpect(status().isOk())
                .andExpect(model().attribute("personalCards", hasSize(2)))
                .andExpect(model().attributeDoesNotExist("flashcardSetForm"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "sets/1", "6", "sets/6"})
    void editPagesForbidden(String path) throws Exception {
        mvc.perform(get("/manager/flashcards/" + path + "/edit")).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "sets/1", "6", "sets/6"})
    void cannotEditOrDropStudentCards(String path) throws Exception {
        var response = mvc.perform(post("/manager/flashcards/" + path)
                .param("lessonId","5").param("vocabulary","本").param("meaning","sách")
                .param("deckName","New").param("cards[0].flashcardId",path.endsWith("6") ? "6" : "1")
                .param("cards[0].vocabulary","本").param("cards[0].meaning","sách")).andReturn();
        assertThat(db.queryForList("SELECT vocabulary FROM flashcards ORDER BY flashcard_id", String.class))
                .containsExactly("猫","犬","水","火","山","川");
        assertThat(response.getResponse().getStatus()).isEqualTo(403);
    }

    @ParameterizedTest
    @ValueSource(longs = {3,4,5})
    void officialCardsRemainEditable(long id) throws Exception {
        mvc.perform(post("/manager/flashcards/" + id).param("lessonId","5").param("vocabulary","本").param("meaning","sách"))
                .andExpect(redirectedUrl("/manager/flashcards"));
        assertThat(db.queryForObject("SELECT vocabulary FROM flashcards WHERE flashcard_id=?", String.class, id)).isEqualTo("本");
    }
}
