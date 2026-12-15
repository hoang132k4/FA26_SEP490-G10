/*
 * JS của trang học bài learner (pages/learning/lesson-study.html), tải 1 lần với defer và được trình duyệt cache.
 * Gồm 3 phần:
 *   1. Tiện ích chung: điều khiển audio, chọn đáp án câu hỏi tương tác, hiển thị nội dung markdown.
 *      KaTeX (công thức) và marked.js (markdown) chỉ được tải khi bài có thẻ nội dung markdown (#rawMarkdown).
 *      Phát âm tiếng Nhật dùng window.speakJapanese trong main.js (các nút onclick="speakJapanese(...)").
 *   2. Panel "Nội dung khóa học".
 *   3. Bài luyện tập (section.lq-quiz).
 * Bộ thẻ flashcard của bài nằm riêng ở lesson-flashcards.js vì chỉ tải khi bài có flashcard.
 */

/* ========================================================================= */
/* 1. TIỆN ÍCH CHUNG (audio, câu hỏi tương tác, markdown)                    */
/* ========================================================================= */
function setAudioSpeed(btn, speed) {
    const card = btn.closest('.audio-player-wrapper, .bg-white.bg-opacity-10, .card');
    if (!card) return;
    const audio = card.querySelector('audio');
    if (audio) {
        audio.playbackRate = speed;
        card.querySelectorAll('.audio-speed-btn').forEach(b => {
            b.classList.remove('active', 'btn-warning', 'text-dark');
            b.classList.add('btn-outline-light', 'text-white');
        });
        btn.classList.add('active', 'btn-warning', 'text-dark');
        btn.classList.remove('btn-outline-light', 'text-white');
    }
}

function skipAudio(btn, seconds) {
    const card = btn.closest('.audio-player-wrapper, .bg-white.bg-opacity-10, .card');
    if (!card) return;
    const audio = card.querySelector('audio');
    if (audio) {
        audio.currentTime = Math.max(0, Math.min(audio.duration || 0, audio.currentTime + seconds));
    }
}

function selectQuizOption(el) {
    if (!el) return;
    const parent = el.closest('.interactive-options');
    if (!parent) return;

    // Reset siblings
    const siblings = parent.querySelectorAll('.manager-listening-option, .manager-practice-options > div');
    siblings.forEach(s => {
        s.classList.remove('is-correct', 'is-wrong', 'is-selected');
        const icon = s.querySelector('.bi-check-circle-fill');
        if (icon) icon.classList.add('d-none');
    });

    // Check correctness
    const isCorrect = el.getAttribute('data-correct') === 'true';
    if (isCorrect) {
        el.classList.add('is-correct');
        const icon = el.querySelector('.bi-check-circle-fill');
        if (icon) icon.classList.remove('d-none');
    } else {
        el.classList.add('is-wrong');
        // Find and highlight correct answer
        siblings.forEach(s => {
            if (s.getAttribute('data-correct') === 'true') {
                s.classList.add('is-correct');
                const icon = s.querySelector('.bi-check-circle-fill');
                if (icon) icon.classList.remove('d-none');
            }
        });
    }
}

function replaceLatexSymbols(text) {
    if (!text) return '';
    return text
        // LaTeX arrows and transformations
        .replace(/\$?\\(?:rightarrow|to)\b\$?/g, '→')
        .replace(/\$?\\leftarrow\b\$?/g, '←')
        .replace(/\$?\\Rightarrow\b\$?/g, '⇒')
        .replace(/\$?\\Leftarrow\b\$?/g, '⇐')
        .replace(/\$?\\leftrightarrow\b\$?/g, '↔')
        .replace(/\$?\\Leftrightarrow\b\$?/g, '⇔')
        .replace(/\$?\\uparrow\b\$?/g, '↑')
        .replace(/\$?\\downarrow\b\$?/g, '↓')
        // Comparison & math operators
        .replace(/\$?\\(?:leq|le)\b\$?/g, '≤')
        .replace(/\$?\\(?:geq|ge)\b\$?/g, '≥')
        .replace(/\$?\\neq\b\$?/g, '≠')
        .replace(/\$?\\approx\b\$?/g, '≈')
        .replace(/\$?\\times\b\$?/g, '×')
        .replace(/\$?\\div\b\$?/g, '÷')
        .replace(/\$?\\pm\b\$?/g, '±')
        .replace(/\$?\\(?:cdots|ldots|dots)\b\$?/g, '…');
}

function loadScriptOnce(src) {
    return new Promise(function (resolve, reject) {
        const existing = document.querySelector('script[data-lazy-src="' + src + '"]');
        if (existing) {
            if (existing.dataset.loaded === 'true') resolve();
            else {
                existing.addEventListener('load', () => resolve());
                existing.addEventListener('error', reject);
            }
            return;
        }
        const script = document.createElement('script');
        script.src = src;
        script.async = true;
        script.dataset.lazySrc = src;
        script.addEventListener('load', () => { script.dataset.loaded = 'true'; resolve(); });
        script.addEventListener('error', reject);
        document.head.appendChild(script);
    });
}

function loadStylesheetOnce(href) {
    if (document.querySelector('link[href="' + href + '"]')) return;
    const link = document.createElement('link');
    link.rel = 'stylesheet';
    link.href = href;
    document.head.appendChild(link);
}

document.addEventListener('DOMContentLoaded', function () {
    const rawMarkdownEl = document.getElementById('rawMarkdown');
    const renderedEl = document.getElementById('renderedContent');
    if (!rawMarkdownEl || !renderedEl) return;
    const rawText = rawMarkdownEl.textContent;
    if (!rawText || rawText.trim().length === 0) return;

    const KATEX_BASE = 'https://cdn.jsdelivr.net/npm/katex@0.16.9/dist/';
    const needsMath = rawText.indexOf('$') !== -1;
    // FIX-NFR-019: sanitize rendered Markdown against Stored XSS
    const sanitizeHtml = window.sanitizeSafeHtml || function (h) {
        return String(h || '').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    };

    loadScriptOnce('https://cdn.jsdelivr.net/npm/marked/marked.min.js').then(function () {
        // Pre-process common LaTeX arrows/symbols before markdown parsing
        const preprocessed = replaceLatexSymbols(rawText);
        renderedEl.innerHTML = sanitizeHtml(marked.parse(preprocessed));

        // Post-process to ensure no escaped symbols remain
        renderedEl.innerHTML = sanitizeHtml(replaceLatexSymbols(renderedEl.innerHTML));

        // Chỉ tải KaTeX khi nội dung có ký hiệu công thức ($...$ / $$...$$)
        if (!needsMath) return;
        loadStylesheetOnce(KATEX_BASE + 'katex.min.css');
        loadScriptOnce(KATEX_BASE + 'katex.min.js')
            .then(() => loadScriptOnce(KATEX_BASE + 'contrib/auto-render.min.js'))
            .then(function () {
                if (!window.renderMathInElement) return;
                renderMathInElement(renderedEl, {
                    delimiters: [
                        { left: '$$', right: '$$', display: true },
                        { left: '$', right: '$', display: false }
                    ],
                    throwOnError: false
                });
            })
            .catch(e => console.warn('KaTeX rendering error:', e));
    }).catch(function (e) {
        // Không tải được marked.js: vẫn hiển thị nội dung dạng chữ thường
        console.warn('Markdown renderer unavailable:', e);
        renderedEl.style.whiteSpace = 'pre-wrap';
        renderedEl.textContent = replaceLatexSymbols(rawText);
    });
});

/* ========================================================================= */
/* 2. PANEL "NỘI DUNG KHÓA HỌC"                                              */
/* ========================================================================= */
/*
 * Panel "Nội dung khóa học" ở trang học bài của learner (lesson-study.html).
 * - Panel bám mép phải màn hình; nút "Ẩn" thu panel lại, nút "<" ở mép phải mở lại. Trạng thái được nhớ trong localStorage.
 * - Ô tìm kiếm lọc bài học theo từ khoá (không phân biệt hoa thường / dấu tiếng Việt).
 */
(function () {
    'use strict';

    var STORAGE_KEY = 'jeps.lessonCurriculum.hidden';
    var DESKTOP_QUERY = window.matchMedia('(min-width: 992px)');

    var page = document.querySelector('.lesson-study-page');
    var panel = document.getElementById('lessonCurriculumPanel');
    var hideBtn = document.getElementById('lessonCurriculumHide');
    var showBtn = document.getElementById('lessonCurriculumShow');
    var searchInput = document.getElementById('lessonCurriculumSearch');
    var emptyMsg = document.getElementById('lessonCurriculumEmpty');
    if (!page || !panel || !hideBtn || !showBtn) return;

    // Đặt panel ngay dưới thanh điều hướng (navbar sticky) để không bị che.
    function updateTopOffset() {
        var navbar = document.querySelector('nav.navbar.sticky-top');
        var top = navbar ? Math.round(navbar.getBoundingClientRect().height) : 0;
        document.documentElement.style.setProperty('--lesson-curriculum-top', top + 'px');
    }

    function readHidden() {
        try {
            var saved = window.localStorage.getItem(STORAGE_KEY);
            if (saved !== null) return saved === 'true';
        } catch (e) { /* localStorage bị chặn: dùng mặc định */ }
        return !DESKTOP_QUERY.matches; // màn hình nhỏ: mặc định ẩn để không che nội dung bài học
    }

    function setHidden(hidden, persist) {
        page.classList.toggle('lesson-curriculum-hidden', hidden);
        page.classList.add('lesson-curriculum-ready');
        panel.setAttribute('aria-hidden', hidden ? 'true' : 'false');
        hideBtn.setAttribute('aria-expanded', hidden ? 'false' : 'true');
        showBtn.setAttribute('aria-expanded', hidden ? 'false' : 'true');
        if (persist) {
            try { window.localStorage.setItem(STORAGE_KEY, hidden ? 'true' : 'false'); } catch (e) { /* bỏ qua */ }
        }
    }

    hideBtn.addEventListener('click', function () { setHidden(true, true); showBtn.focus(); });
    showBtn.addEventListener('click', function () {
        setHidden(false, true);
        if (searchInput) searchInput.focus({ preventScroll: true });
    });
    document.addEventListener('keydown', function (event) {
        if (event.key === 'Escape' && !DESKTOP_QUERY.matches && !page.classList.contains('lesson-curriculum-hidden')) {
            setHidden(true, true);
        }
    });

    // ----- Tìm kiếm bài học -----
    function normalize(text) {
        return (text || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/đ/g, 'd').trim();
    }

    var chapters = Array.prototype.slice.call(panel.querySelectorAll('.lesson-curriculum-chapter'));
    var initialOpen = chapters.map(function (chapter) {
        var body = chapter.querySelector('.accordion-collapse');
        return body ? body.classList.contains('show') : false;
    });
    panel.querySelectorAll('.lesson-curriculum-subgroup, .lesson-curriculum-skill').forEach(function (group) {
        var groupBody = group.querySelector(group.classList.contains('lesson-curriculum-subgroup')
            ? '.lesson-curriculum-subgroup-collapse' : '.lesson-curriculum-skill-collapse');
        group.setAttribute('data-initial-open', groupBody && groupBody.classList.contains('show') ? 'true' : 'false');
    });

    function applySearch() {
        var keyword = normalize(searchInput.value);
        var anyMatch = false;
        chapters.forEach(function (chapter, index) {
            var body = chapter.querySelector('.accordion-collapse');
            var toggle = chapter.querySelector('.accordion-button');
            var chapterTitle = normalize(toggle ? toggle.textContent : '');
            var chapterMatches = keyword !== '' && chapterTitle.indexOf(keyword) !== -1;
            var visibleItems = 0;
            chapter.querySelectorAll('.lesson-curriculum-item').forEach(function (item) {
                var match = keyword === '' || chapterMatches || normalize(item.textContent).indexOf(keyword) !== -1;
                item.classList.toggle('d-none', !match);
                if (match) visibleItems++;
            });
            // Dropdown con (Flashcard / Luyện tập) rồi tới nhóm kỹ năng trong chương:
            // ẩn dropdown không còn bài khớp, mở sẵn dropdown có bài khớp.
            chapter.querySelectorAll('.lesson-curriculum-subgroup, .lesson-curriculum-skill').forEach(function (group) {
                var isSub = group.classList.contains('lesson-curriculum-subgroup');
                var groupBody = group.querySelector(isSub ? '.lesson-curriculum-subgroup-collapse' : '.lesson-curriculum-skill-collapse');
                var groupToggle = group.querySelector(isSub ? '.lesson-curriculum-subgroup-toggle' : '.lesson-curriculum-skill-toggle');
                var groupHasMatch = group.querySelector('.lesson-curriculum-item:not(.d-none)') !== null;
                group.classList.toggle('d-none', keyword !== '' && !groupHasMatch);
                var groupOpen = keyword === '' ? group.getAttribute('data-initial-open') === 'true' : groupHasMatch;
                if (groupBody) groupBody.classList.toggle('show', groupOpen);
                if (groupToggle) {
                    groupToggle.classList.toggle('collapsed', !groupOpen);
                    groupToggle.setAttribute('aria-expanded', groupOpen ? 'true' : 'false');
                }
            });

            var showChapter = keyword === '' || visibleItems > 0;
            chapter.classList.toggle('d-none', !showChapter);
            if (showChapter) anyMatch = true;

            // Khi đang tìm: mở các chương có kết quả; xoá từ khoá: trả về trạng thái ban đầu.
            var open = keyword === '' ? initialOpen[index] : showChapter;
            if (body) body.classList.toggle('show', open);
            if (toggle) {
                toggle.classList.toggle('collapsed', !open);
                toggle.setAttribute('aria-expanded', open ? 'true' : 'false');
            }
        });
        if (emptyMsg) emptyMsg.hidden = anyMatch;
    }

    if (searchInput) searchInput.addEventListener('input', applySearch);

    updateTopOffset();
    window.addEventListener('resize', updateTopOffset);
    setHidden(readHidden(), false);
})();

/* ========================================================================= */
/* 3. BÀI LUYỆN TẬP (section.lq-quiz)                                        */
/* ========================================================================= */
/*
 * Bài luyện tập trong trang học bài của learner (lesson-study.html, khối section.lq-quiz).
 * Luồng: màn giới thiệu → làm bài (một câu mỗi lần) → pop up xác nhận nộp → màn kết quả → pop up chi tiết bài làm.
 * Kết quả được lưu qua POST /quiz/api/submit; kết quả lần trước lấy từ window.LQ_LAST_RESULTS (key = exerciseId).
 */
(function () {
    'use strict';

    var LAST_RESULTS = window.LQ_LAST_RESULTS || {};

    function toArray(list) {
        return Array.prototype.slice.call(list);
    }

    function el(tag, className, text) {
        var node = document.createElement(tag);
        if (className) node.className = className;
        if (text !== undefined && text !== null) node.textContent = text;
        return node;
    }

    function initQuiz(quiz) {
        if (quiz.dataset.lqReady === 'true') return;
        quiz.dataset.lqReady = 'true';

        var exerciseId = quiz.getAttribute('data-exercise-id');
        var passingScore = parseInt(quiz.getAttribute('data-passing-score'), 10);
        if (isNaN(passingScore)) passingScore = 60;

        var intro = quiz.querySelector('.lq-intro');
        var test = quiz.querySelector('.lq-test');
        var resultScreen = quiz.querySelector('.lq-result');
        if (!test || !resultScreen) return; // bài chưa có câu hỏi: chỉ có màn giới thiệu

        // Đưa pop up ra body để lớp phủ không bị giới hạn bởi khung bài học.
        var confirmModal = quiz.querySelector('.lq-confirm-modal');
        var reviewModal = quiz.querySelector('.lq-review-modal');
        document.body.appendChild(confirmModal);
        document.body.appendChild(reviewModal);

        var questions = toArray(test.querySelectorAll('.lq-question'));
        var navButtons = toArray(test.querySelectorAll('.lq-nav-btn'));
        var total = questions.length;
        var current = 0;
        var lastResult = normalizeResult(LAST_RESULTS[exerciseId]);

        // ----- Màn hình -----
        function showScreen(screen) {
            [intro, test, resultScreen].forEach(function (s) { s.hidden = s !== screen; });
            quiz.scrollIntoView({ behavior: 'smooth', block: 'start' });
        }

        function refreshIntro() {
            var startBtn = intro.querySelector('.lq-start');
            var restartBtn = intro.querySelector('.lq-restart');
            if (lastResult) {
                startBtn.textContent = 'Xem kết quả';
                restartBtn.hidden = false;
            } else {
                startBtn.textContent = 'Bắt đầu';
                restartBtn.hidden = true;
            }
        }

        // ----- Làm bài -----
        function selectedOption(question) {
            return question.querySelector('.lq-option.is-selected');
        }

        function answeredCount() {
            return questions.filter(function (q) { return selectedOption(q) !== null; }).length;
        }

        function showQuestion(index) {
            if (index < 0 || index >= total) return;
            current = index;
            questions.forEach(function (q, i) { q.hidden = i !== index; });
            navButtons.forEach(function (btn, i) { btn.classList.toggle('is-current', i === index); });
            toArray(test.querySelectorAll('.lq-current-num')).forEach(function (n) { n.textContent = String(index + 1); });
            test.querySelector('.lq-prev').disabled = index === 0;
            test.querySelector('.lq-next').disabled = index === total - 1;
        }

        function refreshProgress() {
            var answered = answeredCount();
            test.querySelector('.lq-answered-count').textContent = String(answered);
            var bar = test.querySelector('.lq-progressbar');
            bar.setAttribute('aria-valuenow', String(answered));
            test.querySelector('.lq-progressbar-fill').style.width = (total ? (answered * 100 / total) : 0) + '%';
            navButtons.forEach(function (btn, i) {
                btn.classList.toggle('is-answered', selectedOption(questions[i]) !== null);
            });
        }

        function startTest() {
            questions.forEach(function (q) {
                toArray(q.querySelectorAll('.lq-option')).forEach(function (opt) { opt.classList.remove('is-selected'); });
            });
            refreshProgress();
            showQuestion(0);
            showScreen(test);
        }

        function collectAnswers() {
            var answers = {};
            questions.forEach(function (q) {
                var chosen = selectedOption(q);
                if (chosen) answers[q.getAttribute('data-question-id')] = chosen.getAttribute('data-label');
            });
            return answers;
        }

        function gradeLocally(answers) {
            var correct = 0;
            questions.forEach(function (q) {
                var label = answers[q.getAttribute('data-question-id')];
                if (!label) return;
                var right = toArray(q.querySelectorAll('.lq-option')).some(function (opt) {
                    return opt.getAttribute('data-correct') === 'true' && opt.getAttribute('data-label') === label;
                });
                if (right) correct++;
            });
            var percentage = total ? (correct * 100 / total) : 0;
            return { correctCount: correct, totalQuestions: total, percentage: percentage, passed: percentage >= passingScore, answers: answers };
        }

        function submitTest() {
            var answers = collectAnswers();
            var local = gradeLocally(answers);
            var submitBtn = confirmModal.querySelector('.lq-confirm-submit');
            submitBtn.disabled = true;

            var headers = { 'Content-Type': 'application/json', 'Accept': 'application/json' };
            var csrfToken = quiz.getAttribute('data-csrf-token');
            var csrfHeader = quiz.getAttribute('data-csrf-header');
            if (csrfToken && csrfHeader) headers[csrfHeader] = csrfToken;

            fetch(quiz.getAttribute('data-submit-url'), {
                method: 'POST',
                headers: headers,
                credentials: 'same-origin',
                body: JSON.stringify({ exerciseId: Number(exerciseId), answers: answers })
            }).then(function (response) {
                if (!response.ok) throw new Error('HTTP ' + response.status);
                return response.json();
            }).then(function (data) {
                lastResult = normalizeResult({
                    correctCount: data.correctCount,
                    totalQuestions: data.totalQuestions,
                    percentage: data.percentage,
                    passed: data.passed,
                    answers: answers
                });
                finishSubmit(false);
            }).catch(function (error) {
                console.warn('Không lưu được kết quả bài luyện tập:', error);
                lastResult = normalizeResult(local);
                finishSubmit(true);
            });
        }

        function finishSubmit(saveFailed) {
            confirmModal.querySelector('.lq-confirm-submit').disabled = false;
            closeModal(confirmModal);
            resultScreen.querySelector('.lq-save-warning').hidden = !saveFailed;
            refreshIntro();
            showResult();
        }

        // ----- Kết quả -----
        function normalizeResult(raw) {
            if (!raw) return null;
            var totalQuestions = Number(raw.totalQuestions) || total;
            var correctCount = Number(raw.correctCount) || 0;
            var percentage = raw.percentage !== undefined && raw.percentage !== null
                ? Number(raw.percentage)
                : (totalQuestions ? correctCount * 100 / totalQuestions : 0);
            return {
                correctCount: correctCount,
                totalQuestions: totalQuestions,
                percent: Math.round(percentage),
                passed: raw.passed === true || raw.passed === 'true',
                answers: raw.answers || {}
            };
        }

        function setStatusBadge(badge, passed) {
            badge.textContent = passed ? 'Đạt' : 'Chưa đạt';
            badge.classList.toggle('is-passed', passed);
            badge.classList.toggle('is-failed', !passed);
        }

        function showResult() {
            if (!lastResult) return;
            resultScreen.querySelector('.lq-result-title').textContent = lastResult.passed
                ? 'Làm tốt lắm! Bạn đã đạt bài luyện tập.'
                : 'Cố gắng lên nhé!';
            var donut = resultScreen.querySelector('.lq-donut');
            donut.style.setProperty('--lq-percent', String(lastResult.percent));
            donut.classList.toggle('is-passed', lastResult.passed);
            donut.classList.toggle('is-failed', !lastResult.passed);
            resultScreen.querySelector('.lq-donut-value').textContent = lastResult.percent + '%';
            resultScreen.querySelector('.lq-result-correct').textContent = String(lastResult.correctCount);
            resultScreen.querySelector('.lq-result-total').textContent = String(lastResult.totalQuestions);
            setStatusBadge(resultScreen.querySelector('.lq-result-badge'), lastResult.passed);
            showScreen(resultScreen);
        }

        // ----- Pop up -----
        function openModal(modal) {
            modal.hidden = false;
            document.body.classList.add('lq-modal-open');
            var focusTarget = modal.querySelector('[data-lq-close]');
            if (focusTarget) focusTarget.focus();
        }

        function closeModal(modal) {
            modal.hidden = true;
            if (!document.querySelector('.lq-modal:not([hidden])')) document.body.classList.remove('lq-modal-open');
        }

        function openConfirm() {
            confirmModal.querySelector('.lq-confirm-count').textContent = answeredCount() + '/' + total;
            openModal(confirmModal);
        }

        function buildReview() {
            var answers = lastResult ? lastResult.answers : {};
            var main = reviewModal.querySelector('.lq-review-main');
            var nav = reviewModal.querySelector('.lq-review-nav');
            main.innerHTML = '';
            nav.innerHTML = '';
            var correctTotal = 0;
            var pendingAiTasks = [];

            questions.forEach(function (q, i) {
                var questionId = q.getAttribute('data-question-id');
                var chosenLabel = answers[questionId];
                var options = toArray(q.querySelectorAll('.lq-option'));
                var questionContent = q.querySelector('.lq-question-text').textContent;
                var optTexts = options.map(function (opt) { return opt.querySelector('.lq-option-text').textContent; });
                var correctIndex = -1;
                var chosenIndex = -1;
                var isRight = false;

                var item = el('article', 'lq-review-item');
                item.id = 'lq-review-' + exerciseId + '-' + i;

                var box = el('div', 'lq-question-box');
                box.appendChild(el('span', 'lq-question-num', (i + 1) + '.'));
                box.appendChild(el('span', 'lq-question-text', questionContent));
                item.appendChild(box);

                var grid = el('div', 'lq-review-options');
                options.forEach(function (opt, oi) {
                    var correct = opt.getAttribute('data-correct') === 'true';
                    var chosen = chosenLabel !== undefined && opt.getAttribute('data-label') === chosenLabel;
                    if (correct && correctIndex < 0) correctIndex = oi;
                    if (chosen && chosenIndex < 0) chosenIndex = oi;
                    if (correct && chosen) isRight = true;
                    var row = el('div', 'lq-review-option');
                    if (correct) row.classList.add('is-correct');
                    else if (chosen) row.classList.add('is-wrong');
                    if (chosen) row.classList.add('is-chosen');
                    row.appendChild(el('span', 'lq-option-num', String(oi + 1)));
                    row.appendChild(el('span', 'lq-option-text', opt.querySelector('.lq-option-text').textContent));
                    grid.appendChild(row);
                });
                item.appendChild(grid);

                if (chosenLabel === undefined) item.appendChild(el('p', 'lq-review-skipped', 'Bạn chưa chọn đáp án cho câu này.'));

                var explanationSrc = q.querySelector('.lq-explanation-src');
                var existingExplain = explanationSrc ? explanationSrc.textContent.trim() : '';
                var cachedAi = q.getAttribute('data-ai-explanation') || '';
                var rawExplain = existingExplain || cachedAi;
                var isAiExplain = Boolean(cachedAi)
                    || (rawExplain.indexOf('[AI]') === 0)
                    || (rawExplain.indexOf('- Nghĩa câu:') !== -1 && rawExplain.indexOf('- Đáp án đúng') !== -1);
                var cleanExplain = rawExplain.indexOf('[AI]') === 0 ? rawExplain.substring(4).trim() : rawExplain;

                var explain = el('div', 'lq-review-explain');
                var titleRow = el('div', 'lq-review-explain-title d-flex align-items-center gap-2 flex-wrap');
                titleRow.appendChild(document.createTextNode('* Giải thích'));
                var aiBadge = el('span', 'badge bg-primary-subtle text-primary border border-primary-subtle rounded-pill px-2 py-0.5');
                aiBadge.style.fontSize = '0.72rem';
                aiBadge.innerHTML = '<i class="bi bi-stars me-1"></i>Do AI sinh';
                if (!isAiExplain) {
                    aiBadge.classList.add('d-none');
                }
                titleRow.appendChild(aiBadge);
                explain.appendChild(titleRow);
                explain.appendChild(el('div', 'lq-review-explain-answer', 'Đáp án: ' + (correctIndex >= 0 ? correctIndex + 1 : '—')));
                if (cleanExplain) {
                    var textEl = el('div', 'lq-review-explain-text', cleanExplain);
                    textEl.style.whiteSpace = 'pre-line';
                    explain.appendChild(textEl);
                } else {
                    var aiEl = el('div', 'lq-review-explain-text', 'Đang tạo lời giải AI...');
                    aiEl.style.whiteSpace = 'pre-line';
                    explain.appendChild(aiEl);
                    pendingAiTasks.push({
                        qEl: q,
                        targetEl: aiEl,
                        badgeEl: aiBadge,
                        questionId: questionId,
                        content: questionContent,
                        options: optTexts,
                        correctAnswer: correctIndex >= 0 ? optTexts[correctIndex] : '',
                        userAnswer: chosenIndex >= 0 ? optTexts[chosenIndex] : null
                    });
                }
                item.appendChild(explain);
                main.appendChild(item);

                if (isRight) correctTotal++;
                var navBtn = el('button', 'lq-nav-btn ' + (isRight ? 'is-correct' : 'is-wrong'), String(i + 1));
                navBtn.type = 'button';
                navBtn.setAttribute('aria-label', 'Câu ' + (i + 1) + (isRight ? ' – đúng' : ' – sai'));
                navBtn.addEventListener('click', function () {
                    item.scrollIntoView({ behavior: 'smooth', block: 'start' });
                });
                nav.appendChild(navBtn);
            });

            if (pendingAiTasks.length > 0) {
                var csrfMeta = document.querySelector('meta[name="_csrf"]');
                var csrfHdrMeta = document.querySelector('meta[name="_csrf_header"]');
                var headers = { 'Content-Type': 'application/json' };
                if (csrfMeta && csrfHdrMeta && csrfMeta.content && csrfHdrMeta.content) {
                    headers[csrfHdrMeta.content] = csrfMeta.content;
                }
                var cursor = 0;
                var runWorker = function () {
                    if (cursor >= pendingAiTasks.length) return Promise.resolve();
                    var task = pendingAiTasks[cursor++];
                    return fetch('/exams/ai-explain', {
                        method: 'POST',
                        headers: headers,
                        body: JSON.stringify({
                            questionId: task.questionId ? Number(task.questionId) : null,
                            content: task.content,
                            options: task.options,
                            correctAnswer: task.correctAnswer,
                            userAnswer: task.userAnswer,
                            jlptLevel: 'N5',
                            skillType: 'VOCABULARY'
                        })
                    })
                    .then(function (r) { return r.json(); })
                    .then(function (data) {
                        if (data && data.ok && data.explanation) {
                            task.targetEl.textContent = data.explanation;
                            task.qEl.setAttribute('data-ai-explanation', '[AI] ' + data.explanation);
                            if (task.badgeEl) {
                                task.badgeEl.classList.remove('d-none');
                            }
                        } else {
                            task.targetEl.textContent = (data && data.message) ? data.message : 'Không thể tạo lời giải AI.';
                        }
                    })
                    .catch(function () {
                        task.targetEl.textContent = 'Không thể kết nối AI để tạo lời giải.';
                    })
                    .then(runWorker);
                };
                for (var w = 0; w < Math.min(2, pendingAiTasks.length); w++) {
                    runWorker();
                }
            }

            // Điểm lấy từ kết quả đã lưu; số đúng/sai từng câu tính lại theo câu hỏi hiện tại.
            var shownCorrect = lastResult ? lastResult.correctCount : correctTotal;
            var shownTotal = lastResult ? lastResult.totalQuestions : total;
            reviewModal.querySelector('.lq-review-score').textContent = shownCorrect + '/' + shownTotal;
            reviewModal.querySelector('.lq-review-score').classList.toggle('is-failed', !(lastResult && lastResult.passed));
            reviewModal.querySelector('.lq-review-correct').textContent = String(shownCorrect);
            setStatusBadge(reviewModal.querySelector('.lq-review-badge'), !!(lastResult && lastResult.passed));
        }

        // ----- Sự kiện -----
        quiz.addEventListener('click', function (event) {
            var target = event.target;
            if (target.closest('.lq-start')) {
                if (lastResult) showResult(); else startTest();
                return;
            }
            if (target.closest('.lq-restart') || target.closest('.lq-retry')) { startTest(); return; }

            var option = target.closest('.lq-option');
            if (option) {
                var question = option.closest('.lq-question');
                toArray(question.querySelectorAll('.lq-option')).forEach(function (opt) {
                    opt.classList.toggle('is-selected', opt === option);
                });
                refreshProgress();
                return;
            }
            var navBtn = target.closest('.lq-nav-btn');
            if (navBtn && navBtn.hasAttribute('data-goto')) { showQuestion(parseInt(navBtn.getAttribute('data-goto'), 10)); return; }
            if (target.closest('.lq-prev')) { showQuestion(current - 1); return; }
            if (target.closest('.lq-next')) { showQuestion(current + 1); return; }
            if (target.closest('.lq-submit')) { openConfirm(); return; }
            if (target.closest('.lq-open-review')) { buildReview(); openModal(reviewModal); }
        });

        [confirmModal, reviewModal].forEach(function (modal) {
            modal.addEventListener('click', function (event) {
                if (event.target === modal || event.target.closest('[data-lq-close]')) closeModal(modal);
            });
        });
        confirmModal.querySelector('.lq-confirm-submit').addEventListener('click', submitTest);
        document.addEventListener('keydown', function (event) {
            if (event.key !== 'Escape') return;
            if (!reviewModal.hidden) closeModal(reviewModal);
            else if (!confirmModal.hidden) closeModal(confirmModal);
        });

        refreshIntro();
    }

    function initAll() {
        toArray(document.querySelectorAll('section.lq-quiz')).forEach(initQuiz);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initAll);
    } else {
        initAll();
    }
})();
