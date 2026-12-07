/*
 * Thẻ ghi nhớ Flashcard trong trang học bài của learner (lesson-study.html).
 * Dựa trên engine thẻ lật kiểu Quizlet của trang Ôn tập Flashcard (pages/flashcard/practice.html):
 * lật thẻ, thẻ trước/sau, Chưa nhớ / Đã nhớ (lưu qua /flashcards/practice/review), trộn thẻ, tự chạy, phát âm.
 * Trạng thái mỗi thẻ được lưu theo tài khoản: MASTERED = đã nhớ, REVIEWING = chưa nhớ, NEW = chưa ôn lần nào.
 * Khi mở lại bài, trạng thái đã lưu (data-status do server gán) được hiển thị lại trên thẻ và trong thống kê.
 * Mở lại đúng thẻ học viên đã dừng, trên mọi thiết bị:
 *  - Trên cùng trình duyệt: vị trí thẻ đang xem (và thứ tự nếu đã trộn) được ghi vào localStorage theo học viên + bài.
 *  - Trên thiết bị khác: server gửi kèm thời điểm chấm gần nhất của từng thẻ (data-reviewed-at, bảng
 *    user_flashcard_progress); mở thẻ ngay sau thẻ học viên chấm Đã nhớ / Chưa nhớ gần nhất.
 *  Nếu ở thiết bị khác học viên đã chấm thẻ sau lần dùng gần nhất trên trình duyệt này thì lấy vị trí từ server.
 * Phím tắt: Space lật thẻ, 1 / ← chưa nhớ, 2 / → đã nhớ, R phát âm.
 */
(function () {
    'use strict';

    var root = document.getElementById('lessonFlashcardDeck');
    if (!root) return;

    var AUTO_PLAY_MS = 2800;

    var STATUS_VIEW = {
        MASTERED: { label: 'Đã nhớ', cls: 'bg-success text-white' },
        REVIEWING: { label: 'Chưa nhớ', cls: 'bg-danger text-white' },
        NEW: { label: 'Chưa ôn', cls: 'bg-secondary bg-opacity-10 text-secondary' }
    };

    function normalizeStatus(value) {
        var upper = String(value || '').trim().toUpperCase();
        return STATUS_VIEW[upper] ? upper : 'NEW';
    }

    function q(name) { return root.querySelector('[data-fc="' + name + '"]'); }

    var originalCards = Array.prototype.map.call(root.querySelectorAll('.lesson-fc-item'), function (el) {
        var d = el.dataset;
        return {
            flashcardId: d.id ? Number(d.id) : null,
            vocabulary: d.vocab || '',
            reading: d.reading || '',
            meaning: d.meaning || '',
            exampleSentence: d.example || '',
            frontContent: d.front || '',
            backContent: d.back || '',
            jlptLevel: d.level || '',
            reviewStatus: normalizeStatus(d.status),
            reviewedAt: d.reviewedAt ? Number(d.reviewedAt) || 0 : 0
        };
    });
    if (originalCards.length === 0) return;

    var studyEl = root.querySelector('.lesson-fc-study');
    var finishedEl = root.querySelector('.lesson-fc-finished');
    var cardEl = q('card');
    var innerEl = q('inner');

    var cards = originalCards.slice();
    var currentIndex = 0;
    var isSubset = false; // đang ôn riêng các thẻ chưa nhớ (không phải cả bộ)
    var lastReviewedCardId = null; // thẻ được chấm gần nhất trên trình duyệt này
    var isFlipped = false;
    var autoPlayTimer = null;

    function setText(name, value) {
        var el = q(name);
        if (el) el.textContent = value;
    }

    function setOptional(name, value) {
        var el = q(name);
        if (!el) return;
        el.textContent = value || '';
        el.hidden = !value;
    }

    function setFlipped(flipped) {
        isFlipped = flipped;
        innerEl.classList.toggle('is-flipped', flipped);
    }

    function flip() { setFlipped(!isFlipped); }

    // Thống kê tính trên toàn bộ thẻ của bài theo trạng thái đã lưu (không reset khi vào lại bài).
    function countStatus(status) {
        return originalCards.filter(function (c) { return c.reviewStatus === status; }).length;
    }

    function unlearnedCards() {
        return originalCards.filter(function (c) { return c.reviewStatus === 'REVIEWING'; });
    }

    function updateStats() {
        setText('statNew', countStatus('REVIEWING'));
        setText('statMastered', countStatus('MASTERED'));
        setText('statUnseen', countStatus('NEW'));
    }

    function renderStatusBadge(name, status, baseCls) {
        var el = q(name);
        if (!el) return;
        var view = STATUS_VIEW[status] || STATUS_VIEW.NEW;
        el.textContent = view.label;
        el.className = baseCls + ' ' + view.cls;
    }

    function renderCard() {
        if (currentIndex >= cards.length) {
            showFinished();
            return;
        }
        var card = cards[currentIndex];
        setFlipped(false);
        savePosition();

        setText('index', currentIndex + 1);
        setText('total', cards.length);
        var progress = q('progress');
        if (progress) progress.style.width = Math.round(((currentIndex + 1) / cards.length) * 100) + '%';

        setText('vocab', card.vocabulary);
        setText('reading', card.reading);
        setOptional('frontHint', card.frontContent);
        var level = q('level');
        if (level) {
            level.textContent = card.jlptLevel;
            level.hidden = !card.jlptLevel;
        }

        setText('meaning', card.meaning);
        setText('example', card.exampleSentence);
        var exampleBox = q('exampleBox');
        if (exampleBox) exampleBox.hidden = !card.exampleSentence;
        setOptional('backHint', card.backContent);
        renderStatusBadge('status', card.reviewStatus, 'badge rounded-pill px-3 py-2 small fw-semibold');
        renderStatusBadge('statusFront', card.reviewStatus, 'badge rounded-pill px-3 py-2');
    }

    function goPrev() {
        hideResumeNote();
        if (currentIndex > 0) {
            currentIndex--;
            renderCard();
        }
    }

    function goNext() {
        hideResumeNote();
        if (currentIndex < cards.length - 1) {
            currentIndex++;
            renderCard();
        } else {
            showFinished();
        }
    }

    function showSaveError(show) {
        var el = q('saveError');
        if (el) el.hidden = !show;
    }

    function sendReview(card, status, previousStatus) {
        if (card.flashcardId == null) return;
        var headers = { 'Content-Type': 'application/json' };
        var csrfHeader = root.dataset.csrfHeader;
        var csrfToken = root.dataset.csrfToken;
        if (csrfHeader && csrfToken) headers[csrfHeader] = csrfToken;
        fetch(root.dataset.reviewUrl || '/flashcards/practice/review', {
            method: 'POST',
            headers: headers,
            credentials: 'same-origin',
            body: JSON.stringify({ flashcardId: card.flashcardId, status: status })
        }).then(function (res) {
            if (!res.ok) throw new Error('HTTP ' + res.status);
            showSaveError(false);
        }).catch(function (err) {
            console.warn('Không lưu được trạng thái thẻ:', err);
            // Lưu thất bại: trả lại trạng thái cũ để màn hình khớp với dữ liệu thật.
            if (card.reviewStatus === status) {
                card.reviewStatus = previousStatus;
                updateStats();
                if (cards[currentIndex] === card) renderCard();
            }
            showSaveError(true);
        });
    }

    function submitReview(status) {
        if (currentIndex >= cards.length) return;
        hideResumeNote();
        var card = cards[currentIndex];
        var previousStatus = card.reviewStatus;
        card.reviewStatus = status;
        card.reviewedAt = Date.now();
        lastReviewedCardId = card.flashcardId;
        updateStats();
        sendReview(card, status, previousStatus);

        currentIndex++;
        renderCard();
    }

    // ---- Ghi nhớ vị trí thẻ đang học ----
    var STORAGE_KEY = 'jeps.lessonFlashcards.' + (root.dataset.userId || 'guest') + '.'
        + (root.dataset.lessonId || window.location.pathname);
    var STORAGE_MAX_AGE_MS = 180 * 24 * 60 * 60 * 1000;

    function savePosition() {
        try {
            var current = cards[currentIndex];
            window.localStorage.setItem(STORAGE_KEY, JSON.stringify({
                order: cards.map(function (c) { return c.flashcardId; }),
                cardId: current ? current.flashcardId : null,
                finished: currentIndex >= cards.length,
                subset: isSubset,
                lastReviewedCardId: lastReviewedCardId,
                savedAt: Date.now()
            }));
        } catch (e) { /* localStorage bị chặn: bỏ qua */ }
    }

    function readSavedPosition() {
        try {
            var saved = JSON.parse(window.localStorage.getItem(STORAGE_KEY) || 'null');
            if (!saved || !Array.isArray(saved.order) || saved.order.length === 0) return null;
            if (!saved.savedAt || Date.now() - saved.savedAt > STORAGE_MAX_AGE_MS) return null;
            return saved;
        } catch (e) {
            return null;
        }
    }

    function hideResumeNote() {
        var note = q('resumeNote');
        if (note) note.hidden = true;
    }

    // Trả về true nếu mở lại đúng chỗ cũ (không phải thẻ đầu tiên).
    function restorePosition() {
        var byId = {};
        originalCards.forEach(function (c) { if (c.flashcardId != null) byId[c.flashcardId] = c; });
        var saved = readSavedPosition();

        // Thẻ học viên chấm gần nhất theo dữ liệu server (mọi thiết bị).
        var serverLast = null;
        originalCards.forEach(function (c) {
            if (c.reviewedAt > 0 && (!serverLast || c.reviewedAt > serverLast.reviewedAt)) serverLast = c;
        });
        // Lấy vị trí từ server khi trình duyệt này chưa có dữ liệu, hoặc khi học viên đã chấm một thẻ khác ở thiết bị
        // khác sau lần dùng gần nhất trên trình duyệt này.
        var useServer = serverLast !== null && (!saved
            || (serverLast.flashcardId !== saved.lastReviewedCardId && serverLast.reviewedAt > saved.savedAt));

        if (useServer) {
            cards = originalCards.slice();
            isSubset = false;
            lastReviewedCardId = serverLast.flashcardId;
            // Thẻ ngay sau thẻ chấm gần nhất; chấm tới thẻ cuối thì hiện màn hình đã xem hết.
            currentIndex = Math.min(cards.indexOf(serverLast) + 1, cards.length);
            return currentIndex > 0;
        }

        if (saved) {
            lastReviewedCardId = saved.lastReviewedCardId != null ? saved.lastReviewedCardId : null;
            var restored = saved.order.map(function (id) { return byId[id]; }).filter(Boolean);
            var unchanged = restored.length === saved.order.length && restored.length > 0;
            // Dùng lại thứ tự cũ (đã trộn / ôn riêng thẻ chưa nhớ) nếu bộ thẻ của bài không đổi.
            if (unchanged && (saved.subset || restored.length === originalCards.length)) {
                cards = restored;
                isSubset = !!saved.subset;
                if (saved.finished) {
                    currentIndex = cards.length;
                    return true;
                }
            }
            var idx = -1;
            for (var i = 0; i < cards.length; i++) {
                if (cards[i].flashcardId === saved.cardId) { idx = i; break; }
            }
            currentIndex = idx >= 0 ? idx : 0;
            return currentIndex > 0;
        }

        // Chưa chấm thẻ nào và chưa mở bộ thẻ trên trình duyệt này: bắt đầu từ thẻ đầu.
        currentIndex = 0;
        return false;
    }

    function shuffle() {
        hideResumeNote();
        for (var i = cards.length - 1; i > 0; i--) {
            var j = Math.floor(Math.random() * (i + 1));
            var tmp = cards[i];
            cards[i] = cards[j];
            cards[j] = tmp;
        }
        currentIndex = 0;
        showStudy();
        renderCard();
    }

    function startAutoPlay() {
        var icon = q('autoIcon');
        if (icon) icon.className = 'bi bi-pause-circle me-1 text-danger';
        setText('autoText', 'Dừng');
        autoPlayTimer = window.setInterval(function () {
            if (!isFlipped) flip();
            else goNext();
        }, AUTO_PLAY_MS);
    }

    function stopAutoPlay() {
        if (autoPlayTimer) {
            window.clearInterval(autoPlayTimer);
            autoPlayTimer = null;
        }
        var icon = q('autoIcon');
        if (icon) icon.className = 'bi bi-play-circle me-1';
        setText('autoText', 'Tự chạy');
    }

    function toggleAutoPlay() {
        if (autoPlayTimer) stopAutoPlay();
        else startAutoPlay();
    }

    function speak() {
        var card = cards[currentIndex];
        if (card && window.speakJapanese) window.speakJapanese(card.vocabulary);
    }

    function showStudy() {
        finishedEl.hidden = true;
        studyEl.hidden = false;
    }

    function showFinished() {
        currentIndex = cards.length;
        savePosition();
        hideResumeNote();
        stopAutoPlay();
        studyEl.hidden = true;
        var unlearned = unlearnedCards().length;
        setText('finishedMastered', countStatus('MASTERED'));
        setText('finishedNew', unlearned + countStatus('NEW'));
        setText('unlearnedCount', unlearned);
        var unlearnedBtn = root.querySelector('[data-fc-action="practiceUnlearned"]');
        if (unlearnedBtn) unlearnedBtn.hidden = unlearned === 0;
        finishedEl.hidden = false;
    }

    function restartWith(list) {
        isSubset = list !== originalCards;
        cards = list.slice();
        currentIndex = 0;
        hideResumeNote();
        updateStats();
        showStudy();
        renderCard();
    }

    var actions = {
        speak: speak,
        shuffle: shuffle,
        autoplay: toggleAutoPlay,
        prev: goPrev,
        next: goNext,
        unlearned: function () { submitReview('REVIEWING'); },
        mastered: function () { submitReview('MASTERED'); },
        practiceUnlearned: function () {
            var list = unlearnedCards();
            if (list.length) restartWith(list);
        },
        restart: function () { restartWith(originalCards); }
    };

    root.addEventListener('click', function (event) {
        var button = event.target.closest('[data-fc-action]');
        if (button && root.contains(button)) {
            event.preventDefault();
            var action = actions[button.getAttribute('data-fc-action')];
            if (action) action();
            return;
        }
        if (event.target.closest('[data-fc="card"]')) flip();
    });

    // Phím tắt: chỉ khi thẻ đang hiển thị và người dùng không gõ trong ô nhập / không mở popup.
    function deckVisible() {
        if (studyEl.hidden || document.querySelector('.modal.show')) return false;
        var rect = cardEl.getBoundingClientRect();
        return rect.bottom > 0 && rect.top < (window.innerHeight || document.documentElement.clientHeight);
    }

    document.addEventListener('keydown', function (event) {
        if (event.ctrlKey || event.metaKey || event.altKey) return;
        var active = document.activeElement;
        if (active && (/^(INPUT|SELECT|TEXTAREA)$/).test(active.tagName)) return;
        if (active && active.isContentEditable) return;
        if (!deckVisible()) return;
        // Space/Enter trên một nút khác ngoài thẻ: để nút đó tự xử lý.
        var onOtherControl = active && active !== cardEl && active.closest('button, a') !== null;

        if (event.code === 'Space') {
            if (onOtherControl) return;
            event.preventDefault();
            flip();
        } else if (event.key === 'Enter' && active === cardEl) {
            event.preventDefault();
            flip();
        } else if (event.key === '1' || event.key === 'ArrowLeft') {
            event.preventDefault();
            submitReview('REVIEWING');
        } else if (event.key === '2' || event.key === 'ArrowRight') {
            event.preventDefault();
            submitReview('MASTERED');
        } else if (event.key === 'r' || event.key === 'R') {
            speak();
        }
    });

    var resumed = restorePosition();
    updateStats();
    if (resumed && currentIndex < cards.length) {
        var note = q('resumeNote');
        if (note) {
            setText('resumeIndex', currentIndex + 1);
            note.hidden = false;
        }
    }
    renderCard();
})();
