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
  let view = 0;
  const loginMessage = 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  const expired = response => response.redirected || [401, 403].includes(response.status)
    || response.headers.get('content-type')?.includes('text/html');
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
        value.split(/(\*\*[^*]+\*\*|\*[^*]+\*)/g).forEach(part => {
          if (/^\*[^*].*\*$|^\*\*[^*]+\*\*$/.test(part)) {
            const bold = part.startsWith('**');
            const emphasis = document.createElement(bold ? 'strong' : 'em');
            emphasis.textContent = bold ? part.slice(2, -2) : part.slice(1, -1);
            parent.append(emphasis);
          } else parent.append(document.createTextNode(part));
        });
      };
      text.split('\n').forEach((line, index) => {
        if (/^\s*\|(?:\s*:?-{2,}:?\s*\|)+\s*$/.test(line)) return;
        if (index) p.append(document.createElement('br'));
        const heading = line.match(/^\s*#{1,6}\s+(.+)$/);
        const item = line.match(/^(\s*)([-*]|\d+[.)])\s+(.+)$/);
        if (heading || item) {
          const row = document.createElement(heading ? 'strong' : 'span');
          if (item) {
            row.style.marginLeft = Math.min(4, item[1].length / 2) + 'em';
            if (/^\d/.test(item[2])) row.append(document.createTextNode(item[2] + ' '));
            else row.className = 'jlpt-chat-bullet';
          }
          appendInline(row, heading ? heading[1] : item[3]);
          p.append(row);
        } else if (/^\s*\|.*\|\s*$/.test(line)) {
          appendInline(p, line.trim().slice(1, -1).split('|').map(cell => cell.trim()).join(' · '));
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
        if (expired(response)) { alert(loginMessage); return; }
        if (response.ok) report.textContent = 'Đã gửi báo cáo';
        else alert('Không gửi được báo cáo. Vui lòng thử lại.');
      });
      p.appendChild(report);
    }
    destination.appendChild(p);
    if (destination === messages) messages.scrollTo({top: messages.scrollHeight, behavior: 'smooth'});
    return p;
  };
  const setOpen = open => {
    panel.hidden = !open;
    toggle.setAttribute('aria-expanded', String(open));
    if (!open) return;
    if (input.disabled || remaining === 0) {
      loadList().then(() => input.focus()).catch(() => { quota.textContent = 'Không tải được hạn mức hôm nay.'; });
    } else input.focus();
  };
  toggle.addEventListener('click', () => setOpen(panel.hidden));
  close.addEventListener('click', () => setOpen(false));
  const loadList = async (beforeId = null) => {
    const url = '/api/learner/ai-chat' + (beforeId ? `?beforeId=${beforeId}` : '');
    const response = await fetch(url, {credentials:'same-origin'});
    if (expired(response)) { quota.textContent = loginMessage; return; }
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
    const selectedView = view;
    const selectedChat = chatId;
    const url = `/api/learner/ai-chat/${selectedChat}` + (beforeId ? `?beforeId=${beforeId}` : '');
    const response = await fetch(url, {credentials:'same-origin'});
    if (view !== selectedView) return;
    if (expired(response)) { add(loginMessage, 'ai'); return; }
    if (!response.ok) { add('Không tải được hội thoại.', 'ai'); return; }
    const data = await response.json();
    if (view !== selectedView) return;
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
    view++;
    chatId = history.value ? Number(history.value) : null;
    messages.replaceChildren();
    nextMessages = null;
    moreMessages.hidden = true;
    if (!chatId) return;
    await loadMessages();
  });
  root.querySelector('.jlpt-chat-new').addEventListener('click', () => {
    view++;
    chatId = null;
    history.value = '';
    messages.replaceChildren();
    nextMessages = null;
    moreMessages.hidden = true;
    add('Bạn có thể hỏi về từ vựng, kanji, ngữ pháp, dịch câu hoặc luyện thi JLPT.', 'ai');
    input.focus();
  });
  root.querySelector('.jlpt-chat-delete').addEventListener('click', async () => {
    if (!chatId || !confirm('Xóa hội thoại này? Lượt hỏi đã dùng sẽ không được hoàn lại.')) return;
    const selectedView = view;
    const response = await fetch(`/api/learner/ai-chat/${chatId}`, {method:'DELETE', headers:headers(), credentials:'same-origin'});
    if (view !== selectedView) return;
    if (expired(response)) { alert(loginMessage); return; }
    if (!response.ok) { alert('Không xóa được hội thoại.'); return; }
    view++;
    chatId = null;
    messages.replaceChildren();
    await loadList();
  });
  loadList().catch(() => { quota.textContent = 'Không tải được hạn mức hôm nay.'; });
  form.addEventListener('submit', async event => {
    event.preventDefault();
    const question = input.value.trim();
    if (!question || input.disabled || remaining === 0 || sending) return;
    const selectedView = view;
    sending = true;
    const asked = add(question, 'user');
    input.value = '';
    resizeInput();
    const pending = add('', 'ai');
    pending.classList.add('jlpt-chat-typing');
    pending.setAttribute('aria-label', 'Đang trả lời');
    for (let i = 0; i < 3; i++) pending.append(document.createElement('span'));
    const button = form.querySelector('button');
    button.disabled = true;
    try {
      const response = await fetch('/api/learner/ai-chat', {method:'POST', headers:headers(), credentials:'same-origin', body:JSON.stringify({question, chatId})});
      const sessionExpired = expired(response);
      const data = sessionExpired ? {error: loginMessage} : await response.json();
      if (view !== selectedView) {
        await loadList().catch(() => {});
        return;
      }
      if (sessionExpired || !response.ok) {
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
      if (view !== selectedView) return;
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
    finally { sending = false; button.disabled = input.disabled || remaining === 0; if (!input.disabled) input.focus(); }
  });
});
