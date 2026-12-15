package com.jeps.modules.learning.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Queries only bounded, indexed candidates; never loads an entire learner course into Java. */
@Repository
public class LearnerChatSearchRepository {
    private static final int CANDIDATES_PER_SOURCE = 12;
    private final JdbcTemplate jdbc;

    public LearnerChatSearchRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Map<String, Object>> owned(long userId, Set<String> terms, Long lessonHint) {
        List<String> patterns = patterns(terms);
        if (patterns.isEmpty()) return List.of();
        List<Map<String, Object>> found = new ArrayList<>(CANDIDATES_PER_SOURCE * 3);
        for (Source source : Source.values()) found.addAll(search(source, userId, patterns, lessonHint, true));
        return found;
    }

    public List<Map<String, Object>> otherCourses(long userId, Set<String> terms) {
        List<String> patterns = patterns(terms);
        if (patterns.isEmpty()) return List.of();
        List<Map<String, Object>> found = new ArrayList<>(CANDIDATES_PER_SOURCE * 3);
        for (Source source : Source.values()) found.addAll(search(source, userId, patterns, null, false));
        return found;
    }

    private static List<String> patterns(Set<String> terms) {
        return terms.stream().filter(s -> s.codePointCount(0, s.length()) >= 3 ||
                        s.codePoints().anyMatch(cp -> {
                            Character.UnicodeScript script = Character.UnicodeScript.of(cp);
                            return script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA;
                        }))
                .limit(5).map(s -> "%" + s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%")
                .toList();
    }

    private List<Map<String, Object>> search(Source source, long userId, List<String> patterns,
                                              Long lessonHint, boolean owned) {
        StringBuilder sql = new StringBuilder("SELECT ")
                .append(owned ? "l.lesson_id, l.title" : "NULL AS lesson_id, NULL AS title")
                .append(", c.course_id, c.title AS course_title, ");
        List<Object> args = new ArrayList<>();
        if (owned) {
            sql.append("SUBSTRING(").append(source.body).append(" FROM GREATEST(1, COALESCE(");
            for (int i = 0; i < patterns.size(); i++) {
                if (i > 0) sql.append(", ");
                sql.append("NULLIF(POSITION(LOWER(?) IN LOWER(").append(source.body).append(")),0)");
                args.add(patterns.get(i).substring(1, patterns.get(i).length()-1));
            }
            sql.append(", 1) - 250) FOR 2500) AS body, ");
        } else {
            sql.append("NULL AS body, ");
        }
        sql.append('(');
        for (int i = 0; i < patterns.size(); i++) {
            if (i > 0) sql.append(" + ");
            sql.append("CASE WHEN ");
            appendOneTerm(sql, args, source.fields, patterns.get(i));
            sql.append(" THEN 1 ELSE 0 END");
        }
        sql.append(") AS match_score FROM lessons l JOIN courses c ON c.course_id=l.course_id ")
                .append(source.join).append(" WHERE l.status='ACTIVE' ");
        if (owned) {
            sql.append("AND EXISTS (SELECT 1 FROM course_registrations r WHERE r.course_id=l.course_id AND r.user_id=? AND r.status IN ('ACTIVE','COMPLETED')) ");
            args.add(userId);
        } else {
            sql.append("AND c.status='PUBLISHED' AND NOT EXISTS (SELECT 1 FROM course_registrations r WHERE r.course_id=l.course_id AND r.user_id=? AND r.status IN ('ACTIVE','COMPLETED')) ");
            args.add(userId);
        }
        if (lessonHint != null) { sql.append("AND l.lesson_id=? "); args.add(lessonHint); }
        sql.append("AND (");
        appendConditions(sql, args, source.fields, patterns);
        sql.append(") ORDER BY match_score DESC, l.lesson_id LIMIT ").append(CANDIDATES_PER_SOURCE);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    private static void appendConditions(StringBuilder sql, List<Object> args, String[] fields, List<String> patterns) {
        for (int i = 0; i < patterns.size(); i++) {
            if (i > 0) sql.append(" OR ");
            sql.append('(');
            appendOneTerm(sql, args, fields, patterns.get(i));
            sql.append(')');
        }
    }

    private static void appendOneTerm(StringBuilder sql, List<Object> args, String[] fields, String pattern) {
        for (int j = 0; j < fields.length; j++) {
            if (j > 0) sql.append(" OR ");
            sql.append(fields[j]).append(" ILIKE ? ESCAPE '\\'");
            args.add(pattern);
        }
    }

    private enum Source {
        LESSON("CONCAT_WS(' ', l.title, l.description, l.content)", "", new String[]{"l.title", "l.description", "l.content"}),
        DETAIL("CONCAT_WS(' ', ld.body, CAST(ld.payload AS TEXT))", "JOIN lesson_details ld ON ld.lesson_id=l.lesson_id", new String[]{"ld.body", "CAST(ld.payload AS TEXT)"});

        final String body;
        final String join;
        final String[] fields;
        Source(String body, String join, String[] fields) { this.body=body; this.join=join; this.fields=fields; }
    }
}
