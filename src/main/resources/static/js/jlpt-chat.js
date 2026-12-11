document.addEventListener('DOMContentLoaded', () => {
  const root = document.getElementById('jlptChat');
  if (!root) return;
  const toggle = root.querySelector('.jlpt-chat-toggle');
  const panel = root.querySelector('.jlpt-chat-panel');
  const close = root.querySelector('.jlpt-chat-close');
  const form = root.querySelector('form');
  const input = root.querySelector('textarea');
  const messages = root.querySelector('.jlpt-chat-messages');
  const history = root.querySelector('.jlpt-chat-history');
  const moreChats = root.querySelector('.jlpt-chat-more-chats');
  const moreMessages = root.querySelector('.jlpt-chat-more-messages');
  const quota = root.querySelector('.jlpt-chat-quota');
  let chatId = null;
  let nextChats = null;
  let nextMessages = null;
  let remaining = 0;
  let sending = false;
  const resizeInput = () => {
    input.style.height = 'auto';
    input.style.height = `${Math.min(input.scrollHeight, 84)}px`;
  };
  input.addEventListener('input', resizeInput);
  input.addEventListener('keydown', event => {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      form.requestSubmit();
    }
  });
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && !panel.hidden) setOpen(false);
  });
  const headers = () => {
    const result = {'Content-Type': 'application/json'};
    if (root.dataset.csrfToken) result[root.dataset.csrfHeader] = root.dataset.csrfToken;
    return result;
  };
  const showQuota = data => {
    remaining = data.remainingMessages;
    quota.textContent = `Còn ${remaining}/10 lượt và ${data.remainingTokens}/8000 token ước tính hôm nay.`;
    quota.classList.toggle('low', remaining <= 2 || data.remainingTokens <= 1000);
    input.disabled = remaining === 0 || data.remainingTokens === 0;
    form.querySelector('button').disabled = input.disabled;
  };
  const add = (text, who, messageId, destination = messages) => {
    const p = document.createElement('p');
    p.className = 'jlpt-chat-message ' + who;
    if (who === 'ai') {
      const appendInline = (parent, value) => {
        value.split(/(\*\*[^*]+\*\*|\/(?:learning\/lessons|courses)\/\d+|\/courses\b)/g).forEach(part => {
          if (/^\*\*[^*]+\*\*$/.test(part)) {
            const strong = document.createElement('strong');
            appendInline(strong, part.slice(2, -2));
            parent.append(strong);
          } else if (/^\/(?:learning\/lessons|courses)\/\d+$|^\/courses$/.test(part)) {
            const link = document.createElement('a');
            link.href = part;
            link.textContent = part.startsWith('/courses') ? 'Xem khóa học' : 'Xem bài học';
            parent.append(link);
          } else parent.append(document.createTextNode(part));
        });
      };
      text.split('\n').forEach((line, index) => {
        if (index) p.append(document.createElement('br'));
        const bullet = line.match(/^\s*[-*] (.*)$/);
        if (bullet) {
          const item = document.createElement('span');
          item.className = 'jlpt-chat-bullet';
          appendInline(item, bullet[1]);
          p.append(item);
        } else appendInline(p, line);
      });
    } else p.textContent = text;
    if (messageId) {
      const report = document.createElement('button');
      report.className = 'jlpt-chat-report';
      report.type = 'button';
      report.textContent = 'Báo thông tin sai';
      report.addEventListener('click', async () => {
        const reason = prompt('Nội dung nào không chính xác?');
        if (!reason) return;
        const response = await fetch(`/api/learner/ai-chat/${messageId}/report`, {method:'POST', headers:headers(), credentials:'same-origin', body:JSON.stringify({reason})});
        if (response.ok) report.textContent = 'Đã gửi báo cáo';
        else alert('Không gửi được báo cáo. Vui lòng thử lại.');
      });
      p.appendChild(report);
    }
    destination.appendChild(p);
    if (destination === messages) messages.scrollTo({top: messages.scrollHeight, behavior: 'smooth'});
    return p;
  };
  const setOpen = open => { panel.hidden = !open; toggle.setAttribute('aria-expanded', String(open)); if (open) input.focus(); };
  toggle.addEventListener('click', () => setOpen(panel.hidden));
  close.addEventListener('click', () => setOpen(false));
  const loadList = async (beforeId = null) => {
    const url = '/api/learner/ai-chat' + (beforeId ? `?beforeId=${beforeId}` : '');
    const response = await fetch(url, {credentials:'same-origin'});
    if (!response.ok) return;
    const data = await response.json();
    if (!beforeId) history.replaceChildren(new Option('Chọn hội thoại', ''));
    data.chats.forEach(chat => history.add(new Option(chat.title, chat.id)));
    history.value = chatId || '';
    nextChats = data.nextBeforeId;
    moreChats.hidden = !nextChats;
    showQuota(data.quota);
  };
  moreChats.addEventListener('click', () => { if (nextChats) loadList(nextChats).catch(() => {}); });
  const loadMessages = async (beforeId = null) => {
    const selectedChat = chatId;
    const url = `/api/learner/ai-chat/${selectedChat}` + (beforeId ? `?beforeId=${beforeId}` : '');
    const response = await fetch(url, {credentials:'same-origin'});
    if (!response.ok) { add('Không tải được hội thoại.', 'ai'); return; }
    if (selectedChat !== chatId) return;
    const data = await response.json();
    const destination = beforeId ? document.createDocumentFragment() : messages;
    data.messages.forEach(message => { add(message.question, 'user', null, destination); add(message.answer, 'ai', message.id, destination); });
    if (beforeId) {
      const oldHeight = messages.scrollHeight;
      messages.prepend(destination);
      messages.scrollTop += messages.scrollHeight - oldHeight;
    }
    nextMessages = data.nextBeforeId;
    moreMessages.hidden = !nextMessages;
    showQuota(data.quota);
  };
  moreMessages.addEventListener('click', () => { if (chatId && nextMessages) loadMessages(nextMessages).catch(() => {}); });
  history.addEventListener('change', async () => {
    chatId = history.value ? Number(history.value) : null;
    messages.replaceChildren();
    nextMessages = null;
    moreMessages.hidden = true;
    if (!chatId) return;
    await loadMessages();
  });
  root.querySelector('.jlpt-chat-new').addEventListener('click', () => {
    chatId = null;
    history.value = '';
    messages.replaceChildren();
    nextMessages = null;
    moreMessages.hidden = true;
    add('Hội thoại mới. Bạn có thể hỏi về bài học thuộc khóa đã đăng ký.', 'ai');
    input.focus();
  });
  root.querySelector('.jlpt-chat-delete').addEventListener('click', async () => {
    if (!chatId || !confirm('Xóa hội thoại này? Lượt hỏi đã dùng sẽ không được hoàn lại.')) return;
    const response = await fetch(`/api/learner/ai-chat/${chatId}`, {method:'DELETE', headers:headers(), credentials:'same-origin'});
    if (!response.ok) { alert('Không xóa được hội thoại.'); return; }
    chatId = null;
    messages.replaceChildren();
    await loadList();
  });
  loadList().catch(() => { quota.textContent = 'Không tải được hạn mức hôm nay.'; });
  form.addEventListener('submit', async event => {
    event.preventDefault();
    const question = input.value.trim();
    if (!question || remaining === 0 || sending) return;
    sending = true;
    const asked = add(question, 'user');
    input.value = '';
    resizeInput();
    const pending = add('', 'ai');
    pending.classList.add('jlpt-chat-typing');
    pending.setAttribute('aria-label', 'Đang trả lời');
    pending.innerHTML = '<span></span><span></span><span></span>';
    const button = form.querySelector('button');
    button.disabled = true;
    try {
      const response = await fetch('/api/learner/ai-chat', {method:'POST', headers:headers(), credentials:'same-origin', body:JSON.stringify({question, chatId})});
      const data = await response.json();
      if (!response.ok) {
        asked.remove();
        input.value = question;
        resizeInput();
        pending.classList.remove('jlpt-chat-typing');
        pending.textContent = data.error || 'Không thể trả lời lúc này.';
        if (response.status === 429) await loadList();
        return;
      }
      chatId = data.chatId;
      pending.remove();
      add(data.answer, 'ai', data.messageId);
      showQuota(data.quota);
      await loadList().catch(() => {});
    } catch (_) {
      asked.remove();
      input.value = question;
      resizeInput();
      pending.classList.remove('jlpt-chat-typing');
      pending.textContent = 'Không thể kết nối trợ lý AI. Vui lòng thử lại.';
      const retry = document.createElement('button');
      retry.type = 'button';
      retry.className = 'jlpt-chat-retry';
      retry.textContent = 'Thử lại';
      retry.addEventListener('click', () => { pending.remove(); form.requestSubmit(); });
      pending.append(retry);
    }
    finally { sending = false; button.disabled = remaining === 0; if (!input.disabled) input.focus(); }
  });
});
