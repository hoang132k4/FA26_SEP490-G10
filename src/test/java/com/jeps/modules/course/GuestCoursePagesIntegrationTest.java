package com.jeps.modules.course;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GuestCoursePagesIntegrationTest {

    private static final String LEARNER_EMAIL = "public_course_integration@jeps.test";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private CourseRepository courseRepository;
    @Autowired
    private CourseRegistrationRepository registrationRepository;
    @Autowired
    private LessonRepository lessonRepository;
    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void clearPublicCatalogCaches() {
        clearCache("courses");
        clearCache("courseDetails");
        clearCache("exams");
    }

    @Test
    void guestCanOpenHomePage() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-home"))
                .andExpect(model().attribute("activeMenu", "home"))
                .andExpect(model().attribute("currentRole", "GUEST"))
                .andExpect(model().attribute("isAuthenticated", false))
                .andExpect(model().attributeDoesNotExist("learner"));
    }

    @Test
    void homePageShowsPublicCoursesRegardlessOfFeaturedFlag() throws Exception {
        Course published = saveCourse("Public feature case", "N0", "PUBLISHED", 100000, null, false,
                "featured-case-1");
        Course draft = saveCourse("Draft feature case", "N0", "DRAFT", 100000, null, true, "featured-case-2");
        User learner = saveLearner("popular-course");
        saveRegistration(learner, published, CourseRegistration.STATUS_ACTIVE, 0);

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("featuredCourses", org.hamcrest.Matchers.hasItem(published)))
                .andExpect(model().attribute("featuredCourses", not(org.hamcrest.Matchers.hasItem(draft))));
    }

    @Test
    void homePageShowsAtMostSixFeaturedCourses() throws Exception {
        for (int i = 1; i <= 7; i++) {
            saveCourse("Featured limit " + i, "N0", "PUBLISHED", 100000, null, false,
                    "featured-limit-" + i);
        }

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("featuredCourses", hasSize(6)));
    }

    @Test
    void homepageFeaturedCourseCardsHideRating() throws Exception {
        saveCourse("Featured without rating", "N0", "PUBLISHED", 100000, null, false,
                "featured-without-rating");

        String page = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        int gridStart = page.indexOf("id=\"featuredCoursesGrid\"");
        int sectionEnd = page.indexOf("</section>", gridStart);

        assertTrue(gridStart >= 0);
        assertTrue(sectionEnd > gridStart);
        String featuredSection = page.substring(gridStart, sectionEnd);
        assertFalse(featuredSection.contains("bi-star-fill"));
        assertTrue(featuredSection.contains("lượt đăng ký"));
    }

    @Test
    void loggedInLearnerHomeShowsActiveCourseProgressAndNextLesson() throws Exception {
        User learner = saveLearner();
        Course course = saveCourse("Progress course", "N0", "PUBLISHED", 399000, null, false, "progress-course");
        Lesson first = saveLesson(course, "Progress lesson 1", 1);
        Lesson second = saveLesson(course, "Progress lesson 2", 2);
        saveLesson(course, "Progress lesson 3", 3);
        saveLesson(course, "Progress lesson 4", 4);
        saveRegistration(learner, course, CourseRegistration.STATUS_ACTIVE, 25);

        mockMvc.perform(learnerGet("/"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("registeredCourseCount", 1))
                .andExpect(model().attribute("totalLessons", 4))
                .andExpect(model().attribute("completedLessons", 1))
                .andExpect(model().attribute("activeCourse", course))
                .andExpect(model().attribute("nextLesson", second))
                .andExpect(model().attribute("enrolledCourseIds", Set.of(course.getId())));
    }

    @Test
    void learnerHomeIgnoresPendingPaymentRegistrations() throws Exception {
        User learner = saveLearner();
        Course course = saveCourse("Pending course", "N0", "PUBLISHED", 399000, null, false, "pending-home");
        saveRegistration(learner, course, CourseRegistration.STATUS_PENDING_PAYMENT, 0);

        mockMvc.perform(learnerGet("/"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("registeredCourseCount", 0))
                .andExpect(model().attribute("activeCourse", (Object) null))
                .andExpect(model().attribute("enrolledCourseIds", Set.of()));
    }

    @Test
    void learnerWithFullProgressHasNextLessonCappedAtLastLesson() throws Exception {
        User learner = saveLearner();
        Course course = saveCourse("Completed course", "N0", "PUBLISHED", 0, null, false, "completed-home");
        saveLesson(course, "Completed lesson 1", 1);
        Lesson last = saveLesson(course, "Completed lesson 2", 2);
        saveRegistration(learner, course, CourseRegistration.STATUS_COMPLETED, 100);

        mockMvc.perform(learnerGet("/"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("completedLessons", 2))
                .andExpect(model().attribute("nextLesson", last));
    }

    @Test
    void guestCourseListShowsPublishedCoursesAndHidesDrafts() throws Exception {
        Course published = saveCourse("Catalog status public", "N0", "PUBLISHED", 100000, null, false,
                "catalog-status-public");
        Course draft = saveCourse("Catalog status draft", "N0", "DRAFT", 100000, null, false,
                "catalog-status-draft");

        mockMvc.perform(get("/courses"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-courses"))
                .andExpect(model().attribute("courses", org.hamcrest.Matchers.hasItem(published)))
                .andExpect(model().attribute("courses", not(org.hamcrest.Matchers.hasItem(draft))))
                .andExpect(model().attribute("selectedLevel", ""))
                .andExpect(model().attribute("searchQuery", ""));
    }

    @Test
    void courseListFiltersByLevel() throws Exception {
        Course n2 = saveCourse("Level filter N2", "N2", "PUBLISHED", 100000, null, false, "level-filter-n2");
        Course n1 = saveCourse("Level filter N1", "N1", "PUBLISHED", 100000, null, false, "level-filter-n1");
        mockMvc.perform(get("/courses").param("level", " n2 "))
                .andExpect(status().isOk())
                .andExpect(model().attribute("selectedLevel", "N2"))
                .andExpect(model().attribute("courses", org.hamcrest.Matchers.hasItem(n2)))
                .andExpect(model().attribute("courses", not(org.hamcrest.Matchers.hasItem(n1))));
    }

    @Test
    void courseListSearchesByKeywordInTitleOrDescription() throws Exception {
        Course titleMatch = saveCourse("Kanji master title", "N0", "PUBLISHED", 100000, null, false,
                "title-search-case");
        Course descriptionMatch = saveCourse("Description match", "N0", "PUBLISHED", 100000, null, false,
                "description-search-case");
        descriptionMatch.setShortDescription("KANJI MASTER practice");
        courseRepository.saveAndFlush(descriptionMatch);
        saveCourse("Unrelated course", "N0", "PUBLISHED", 100000, null, false, "unrelated-search-case");

        mockMvc.perform(get("/courses").param("q", " KANJI MASTER "))
                .andExpect(status().isOk())
                .andExpect(model().attribute("searchQuery", "KANJI MASTER"))
                .andExpect(model().attribute("courses", containsInAnyOrder(titleMatch, descriptionMatch)))
                .andExpect(model().attribute("courseCount", 2));
    }

    @Test
    void courseListCombinesLevelAndKeyword() throws Exception {
        String keyword = "matrix" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Course matching = saveCourse(keyword + " kanji course", "N5", "PUBLISHED", 100000, null, false,
                "combined-match");
        saveCourse(keyword + " kanji course", "N4", "PUBLISHED", 100000, null, false, "combined-wrong-level");
        saveCourse("Grammar course", "N5", "PUBLISHED", 100000, null, false, "combined-wrong-title");

        mockMvc.perform(get("/courses").param("level", "N5").param("q", keyword))
                .andExpect(status().isOk())
                .andExpect(model().attribute("courses", List.of(matching)));
    }

    @Test
    void courseListWithNoMatchShowsZeroCourses() throws Exception {
        mockMvc.perform(get("/courses").param("q", "no-such-course-keyword"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("courseCount", 0))
                .andExpect(model().attribute("courses", List.of()));
    }

    @Test
    void courseListForLearnerMarksEnrolledCourses() throws Exception {
        User learner = saveLearner();
        Course course = saveCourse("Enrolled catalog course", "N0", "PUBLISHED", 100000, null, false,
                "enrolled-list");
        saveRegistration(learner, course, CourseRegistration.STATUS_ACTIVE, 0);

        mockMvc.perform(learnerGet("/courses"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("learner", learner))
                .andExpect(model().attribute("registeredCourseCount", 1))
                .andExpect(model().attribute("enrolledCourseIds", Set.of(course.getId())));
    }

    @Test
    void guestCanViewPublishedCourseDetailWithLessonsAndPrice() throws Exception {
        Course course = saveCourse("Detail discount course", "N0", "PUBLISHED", 500000, 399000.0, false,
                "detail-discount");
        saveLesson(course, "Discount course lesson 1", 1);
        saveLesson(course, "Discount course lesson 2", 2);

        mockMvc.perform(get("/courses/" + course.getId()))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/learning/course-detail"))
                .andExpect(model().attribute("finalCoursePrice", BigDecimal.valueOf(399000.0)))
                .andExpect(model().attribute("isFreeCourse", false))
                .andExpect(model().attribute("lessonCount", 2))
                .andExpect(model().attribute("isEnrolled", false))
                .andExpect(content().string(containsString("Detail discount course")))
                .andExpect(content().string(containsString("Discount course lesson 1")));
    }

    @Test
    void freeCourseDetailIsMarkedFree() throws Exception {
        Course course = saveCourse("Free course detail", "N0", "PUBLISHED", 0, null, false, "detail-free");

        mockMvc.perform(get("/courses/" + course.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("finalCoursePrice", BigDecimal.ZERO))
                .andExpect(model().attribute("isFreeCourse", true))
                .andExpect(model().attribute("lessonCount", 0));
    }

    @Test
    void courseDetailWithoutDiscountUsesBasePrice() throws Exception {
        Course course = saveCourse("Base price detail", "N0", "PUBLISHED", 450000, null, false, "detail-base");

        mockMvc.perform(get("/courses/" + course.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("finalCoursePrice", BigDecimal.valueOf(450000.0)))
                .andExpect(model().attribute("isFreeCourse", false));
    }

    @Test
    void draftCourseDetailReturns404() throws Exception {
        Course draft = saveCourse("Hidden draft detail", "N0", "DRAFT", 100000, null, false, "detail-draft");

        mockMvc.perform(get("/courses/" + draft.getId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void unknownCourseDetailReturns404() throws Exception {
        mockMvc.perform(get("/courses/987654321"))
                .andExpect(status().isNotFound());
    }

    @Test
    void courseDetailListsRelatedCoursesOfSameLevel() throws Exception {
        String level = "Z" + UUID.randomUUID().toString().replace("-", "").substring(0, 7);
        Course current = saveCourse("Related current", level, "PUBLISHED", 100000, null, false, "related-current");
        for (int i = 1; i <= 4; i++) {
            saveCourse("Related same level " + i, level, "PUBLISHED", 100000, null, false, "related-same-" + i);
        }
        saveCourse("Related other level", level + "X", "PUBLISHED", 100000, null, false, "related-other");

        mockMvc.perform(get("/courses/" + current.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("relatedCourses", not(org.hamcrest.Matchers.hasItem(current))))
                .andExpect(model().attribute("relatedCourses", hasSize(3)))
                .andExpect(model().attribute("relatedCourses",
                        everyItem(org.hamcrest.Matchers.hasProperty("level", is(level)))));
    }

    @Test
    void enrolledLearnerSeesCourseDetailAsEnrolled() throws Exception {
        User learner = saveLearner();
        Course course = saveCourse("Enrolled detail course", "N0", "PUBLISHED", 100000, null, false,
                "enrolled-detail");
        saveRegistration(learner, course, CourseRegistration.STATUS_ACTIVE, 0);

        mockMvc.perform(learnerGet("/courses/" + course.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("isEnrolled", true))
                .andExpect(model().attribute("registration",
                        org.hamcrest.Matchers.hasProperty("status", org.hamcrest.Matchers.is("ACTIVE"))))
                .andExpect(model().attribute("learner", learner));
    }

    @Test
    void learnerWithPendingPaymentIsNotEnrolled() throws Exception {
        User learner = saveLearner();
        Course course = saveCourse("Pending detail course", "N0", "PUBLISHED", 100000, null, false,
                "pending-detail");
        saveRegistration(learner, course, CourseRegistration.STATUS_PENDING_PAYMENT, 0);

        mockMvc.perform(learnerGet("/courses/" + course.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("isEnrolled", false));
    }

    private void clearCache(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache != null) {
            cache.clear();
        }
    }

    private Course saveCourse(String title, String level, String status, double price,
                              Double discountPrice, boolean featured, String description) {
        return courseRepository.saveAndFlush(Course.builder()
                .title(title)
                .level(level)
                .status(status)
                .price(price)
                .discountPrice(discountPrice)
                .featured(featured)
                .shortDescription(description)
                .build());
    }

    private User saveLearner() {
        return userRepository.saveAndFlush(User.builder()
                .email(LEARNER_EMAIL)
                .username("public_course_integration")
                .fullName("Public course test learner")
                .password("Password123@")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build());
    }

    private User saveLearner(String suffix) {
        String identity = suffix + "-" + UUID.randomUUID().toString().replace("-", "");
        return userRepository.saveAndFlush(User.builder()
                .email("public_course_" + identity + "@jeps.test")
                .username("public_course_" + identity)
                .fullName("Public course test learner")
                .password("Password123@")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build());
    }

    private Lesson saveLesson(Course course, String title, int order) {
        return lessonRepository.saveAndFlush(Lesson.builder()
                .course(course)
                .title(title)
                .orderIndex(order)
                .sectionName("Test chapter")
                .lessonType("VIDEO")
                .build());
    }

    private void saveRegistration(User learner, Course course, String status, int progress) {
        registrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner)
                .course(course)
                .registeredAt(java.time.LocalDateTime.now())
                .status(status)
                .progressPercent(progress)
                .paidAmount(0.0)
                .paymentMethod("FREE")
                .build());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder learnerGet(String path) {
        return get(path)
                .with(user(LEARNER_EMAIL).roles("LEARNER"))
                .sessionAttr("role", "LEARNER");
    }
}
