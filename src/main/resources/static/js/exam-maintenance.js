(() => {
    const dialog = document.getElementById('exam-maintenance');
    if (!dialog) return;

    function confirmMaintenance(form, titles) {
        dialog.querySelector('ul').replaceChildren(...titles.map(title => {
            const li = document.createElement('li');
            li.textContent = title;
            return li;
        }));
        // Keep focus inside the Bootstrap modal that opened this dialog.
        (form.closest('.modal') || document.body).append(dialog);
        dialog.returnValue = '';
        return new Promise(resolve => {
            dialog.addEventListener('close', () => resolve(dialog.returnValue === 'confirm'), {once: true});
            dialog.showModal();
        });
    }

    dialog.querySelector('[data-cancel]').onclick = () => dialog.close('cancel');
    dialog.querySelector('[data-confirm]').onclick = () => dialog.close('confirm');

    let pending = false;
    document.addEventListener('submit', async event => {
        const form = event.target;
        if (!form.matches('form[data-exam-change]') || event.defaultPrevented) return;
        const action = form.dataset.examChange;
        const data = new FormData(form);
        if (action === 'edit' && !data.get('finalExamId') && !data.get('midtermExamId')) return;
        if (action === 'bulk' && ['ACTIVE', 'PUBLISHED'].includes(data.get('status'))) return;
        event.preventDefault();
        if (pending) return;
        pending = true;
        try {
            let titles = form.dataset.courseTitle ? [form.dataset.courseTitle] : [];
            if (action === 'bulk') {
                const ids = data.getAll('ids');
                if (!ids.length) {
                    alert('Vui lòng chọn ít nhất một đề thi.');
                    return;
                }
                const params = new URLSearchParams({status: data.get('status')});
                ids.forEach(id => params.append('ids', id));
                const response = await fetch(dialog.dataset.preview + '?' + params);
                if (!response.ok) throw new Error();
                titles = await response.json();
                const current = new FormData(form);
                if (current.get('status') !== data.get('status') || current.getAll('ids').join() !== ids.join()) return;
            }
            if (titles.length) {
                if (!await confirmMaintenance(form, titles)) {
                    if (action === 'bulk') form.reset();
                    const toggle = form.querySelector('[role="switch"]');
                    if (toggle) toggle.checked = toggle.defaultChecked;
                    return;
                }
                const approved = document.createElement('input');
                approved.type = 'hidden';
                approved.name = 'confirmMaintenance';
                approved.value = 'true';
                form.append(approved);
            } else if (action === 'remove' && !confirm('Gỡ đề này khỏi khóa học? Lịch sử thi của học viên vẫn được giữ nguyên.')) {
                return;
            }
            HTMLFormElement.prototype.submit.call(form);
        } catch {
            alert('Không kiểm tra được khóa học bị ảnh hưởng. Vui lòng tải lại trang.');
        } finally {
            pending = false;
        }
    });
})();
