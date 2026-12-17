package com.jeps.unittest.support;

import com.jeps.common.constants.RoleEnum;
import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.user.entity.User;

import com.jeps.modules.auth.model.CustomUserDetails;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.security.Principal;
import java.util.List;

/** Small test-data helpers shared by the Report 5.1 unit tests. */
public final class Fx {

    private Fx() {
    }

    public static User user(long id, String email) {
        User u = User.builder().email(email).username(email).fullName("User " + id).build();
        u.setId(id);
        return u;
    }

    public static User user(long id, String email, RoleEnum role) {
        User u = user(id, email);
        u.setRole(role);
        return u;
    }

    /** Authentication whose principal is CustomUserDetails of the given user (as after a form login). */
    public static Authentication auth(User user) {
        CustomUserDetails details = new CustomUserDetails(user);
        return new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities());
    }

    public static Authentication auth(long id, String email, RoleEnum role) {
        return auth(user(id, email, role));
    }

    public static Principal principal(String name) {
        return () -> name;
    }

    public static Course course(long id, String title, String level, String status) {
        Course c = Course.builder().title(title).level(level).status(status).build();
        c.setId(id);
        return c;
    }

    public static CourseRegistration registration(User user, Course course, String status) {
        CourseRegistration r = CourseRegistration.builder().user(user).course(course).status(status).progressPercent(0).build();
        return r;
    }

    public static Lesson lesson(long id, String title) {
        Lesson l = Lesson.builder().title(title).build();
        l.setId(id);
        return l;
    }

    /** ACTIVE MULTI_CHOICE question with options A-D, answer A. */
    public static Question mcq(long id, String level, String skill) {
        Question q = Question.builder()
                .content("Question " + id)
                .questionType("MULTI_CHOICE")
                .jlptLevel(level)
                .skillType(skill)
                .status("ACTIVE")
                .options(QuestionOptionsCodec.toOptionsJson(List.of(
                        new QuestionOptionsCodec.OptionInput("A", "a" + id),
                        new QuestionOptionsCodec.OptionInput("B", "b" + id),
                        new QuestionOptionsCodec.OptionInput("C", "c" + id),
                        new QuestionOptionsCodec.OptionInput("D", "d" + id))))
                .answerKey(QuestionOptionsCodec.toAnswerKeyJson(List.of("A")))
                .build();
        q.setId(id);
        return q;
    }
}
