
        (function () {
            const realFetch = window.fetch.bind(window);
            let told = false;
            window.fetch = async function (...args) {
                const r = await realFetch(...args);
                if (r.status === 403 && !told) { told = true; alert('This browser session is read-only. Disconnect, pair again and choose "Allow changes" on your phone to edit data.'); setTimeout(function () { told = false; }, 5000); }
                return r;
            };
        })();
        const API = window.location.origin;
        let token = sessionStorage.getItem('fintrack_jwt'), currentType = 'expense', pairingId = null, poller = null;
        let accounts = [], categories = [], tags = [], parties = [], majorHeads = [], minorHeads = [], subStatuses = [], notes = [], notebooks = [];
        let exportTab = 'txns', currentNote = null, selectedNotebookId = null;
        let allTransactionsData = [];

        const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
        const num = v => { const n = Number(v); return Number.isFinite(n) ? n : 0; };

        function renderMarkdown(src) {
            const inline = t => {
                t = esc(t);
                t = t.replace(/`([^`]+)`/g, '<code>$1</code>');
                t = t.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
                t = t.replace(/(^|[^*])\*([^*\s][^*]*)\*/g, '$1<em>$2</em>');
                t = t.replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
                return t;
            };
            const lines = String(src ?? '').replace(/\r\n?/g, '\n').split('\n');
            const out = []; let list = null, para = [], code = null;
            const flushPara = () => { if (para.length) { out.push('<p>' + para.join('<br>') + '</p>'); para = []; } };
            const flushList = () => { if (list) { out.push('</' + list + '>'); list = null; } };
            for (const line of lines) {
                if (code !== null) {
                    if (/^```/.test(line)) { out.push('<pre><code>' + esc(code.join('\n')) + '</code></pre>'); code = null; }
                    else code.push(line);
                    continue;
                }
                if (/^```/.test(line)) { flushPara(); flushList(); code = []; continue; }
                let m;
                if ((m = line.match(/^(#{1,6})\s+(.*)$/))) { flushPara(); flushList(); out.push('<h' + m[1].length + '>' + inline(m[2]) + '</h' + m[1].length + '>'); continue; }
                if ((m = line.match(/^\s*[-*+]\s+(.*)$/))) { flushPara(); if (list !== 'ul') { flushList(); out.push('<ul>'); list = 'ul'; } out.push('<li>' + inline(m[1]) + '</li>'); continue; }
                if ((m = line.match(/^\s*\d+\.\s+(.*)$/))) { flushPara(); if (list !== 'ol') { flushList(); out.push('<ol>'); list = 'ol'; } out.push('<li>' + inline(m[1]) + '</li>'); continue; }
                if ((m = line.match(/^>\s?(.*)$/))) { flushPara(); flushList(); out.push('<blockquote>' + inline(m[1]) + '</blockquote>'); continue; }
                if (/^\s*([-*_])\s*\1\s*\1[\s\1]*$/.test(line)) { flushPara(); flushList(); out.push('<hr>'); continue; }
                if (line.trim() === '') { flushPara(); flushList(); continue; }
                flushList(); para.push(inline(line));
            }
            if (code !== null) out.push('<pre><code>' + esc(code.join('\n')) + '</code></pre>');
            flushPara(); flushList();
            return out.join('');
        }

        function logout() {
            if (token) { try { fetch('/api/logout', { method: 'POST', body: '', headers: { 'Authorization': 'Bearer ' + token } }); } catch(e) {} }
            token = null; sessionStorage.removeItem('fintrack_jwt'); localStorage.removeItem('fintrack_jwt');
            showScreen('auth'); startPairing();
        }

        function msg(m) { const el = document.getElementById('log'); if(el) el.innerText += '\n' + m; el.scrollTop = el.scrollHeight; }
        function toggleTheme() { const t = document.documentElement.getAttribute('data-theme') === 'oled' ? 'light' : 'oled'; document.documentElement.setAttribute('data-theme', t); localStorage.setItem('fintrack_theme', t); }

        async function init() {
            document.documentElement.setAttribute('data-theme', localStorage.getItem('fintrack_theme') || 'light');
            if(token) {
                msg("Authenticating...");
                try {
                    const r = await fetch(`${API}/api/accounts`, { headers: { 'Authorization': `Bearer ${token}` } });
                    if(r.ok) { showScreen('nav'); await loadData(); return; }
                } catch(e) {}
            }
            startPairing();
        }

        async function startPairing() {
            try {
                const r = await fetch(`${API}/pairing/new`);
                if (!r.ok) {
                    const why = r.status === 429 ? 'Please wait a few seconds...' : (r.status === 503 ? 'Server busy...' : 'Server error ' + r.status);
                    document.getElementById('qr-container').innerHTML = '<p>' + esc(why) + '</p>';
                    setTimeout(startPairing, r.status === 429 ? 6000 : 4000);
                    return;
                }
                const d = await r.json(); pairingId = d.id;
                const codeText = String(d.code || '').replace(/^(\d{3})(\d{3})$/, '$1 $2');
                document.getElementById('qr-container').innerHTML = `<div style="display:flex; flex-direction:column; align-items:center; gap:0.75rem;"><div style="background:white; padding: 1.5rem; border-radius: 20px; box-shadow: 0 10px 15px rgba(0,0,0,0.1);"><img src="${API}/pairing/qr/${encodeURIComponent(pairingId)}" width="200" style="display:block"></div><div style="font-size:1.5rem; font-weight:700; letter-spacing:0.2em;">${esc(codeText)}</div><div style="font-size:0.8rem; color:var(--sec); max-width:260px;">Approve only if this code matches the one shown on your phone.</div>${d.fingerprint ? `<div style="font-size:0.7rem; color:var(--sec); max-width:320px; word-break:break-all; font-family:monospace;">Server certificate SHA-256 (must equal the value on your phone AND in your browser's certificate details):<br>${esc(d.fingerprint)}</div>` : ''}</div>`;
                if(poller) clearInterval(poller);
                poller = setInterval(async () => {
                    const rs = await fetch(`${API}/pairing/status/${encodeURIComponent(pairingId)}`);
                    if(rs.status === 404) { clearInterval(poller); startPairing(); return; } 
                    if(rs.ok) {
                        const ds = await rs.json();
                        if(ds.token) { token = ds.token; sessionStorage.setItem('fintrack_jwt', token); clearInterval(poller); showScreen('nav'); await loadData(); }
                    }
                }, 2000);
            } catch(e) {
                document.getElementById('qr-container').innerHTML = '<p>Could not load the pairing code (' + esc(e && e.message) + '). Retrying...</p>';
                setTimeout(startPairing, 3000);
            }
        }

        function showScreen(s) {
            ['auth-section','nav-section','add-section','list-section','export-section','notes-section','note-view-section','note-edit-section'].forEach(id => {
                const el = document.getElementById(id); if (el) el.classList.add('hidden');
            });
            const target = document.getElementById(s + '-section');
            if (target) {
                target.classList.remove('hidden');
                target.style.animation = 'fadeIn 0.4s ease-out';
            }
            if(s === 'add') resetForm();
            if(s === 'list') loadTxns();
            if(s === 'export') populateExportFilters();
            if(s === 'notes') loadNotes();
            if(document.getElementById('note-menu')) document.getElementById('note-menu').classList.add('hidden');
        }

        function resetForm() {
            const n = new Date();
            document.getElementById('date').value = n.toISOString().split('T')[0];
            document.getElementById('time').value = n.toTimeString().slice(0,5);
            document.getElementById('amount').value = ''; document.getElementById('note').value = '';
            document.getElementById('is-sub').checked = false; document.getElementById('sub-details').classList.add('hidden');
            document.querySelectorAll('.search-input').forEach(i => i.value = '');
            setType('expense');
        }

        function setType(t) {
            currentType = t;
            document.querySelectorAll('.type-btn').forEach(b => b.classList.toggle('active', b.id === 'btn-'+t));
            document.getElementById('row-cat').classList.toggle('hidden', t === 'transfer');
            document.getElementById('row-to-acc').classList.toggle('hidden', t !== 'transfer');
            document.getElementById('lbl-acc').innerText = t === 'transfer' ? 'Source Account' : 'Account';

            document.getElementById('lbl-is-sub').innerText = t === 'transfer' ? 'Recurring transfer' : 'This is a subscription';
            document.getElementById('lbl-is-existing-sub').innerText = t === 'transfer' ? 'Existing recurring transfer' : 'Existing subscription';
            document.getElementById('lbl-sub-name').innerText = t === 'transfer' ? 'Recurring Transfer Name' : 'Subscription Name';
            document.getElementById('lbl-sub-select').innerText = t === 'transfer' ? 'Select Recurring Transfer' : 'Select Subscription';

            populateSubDropdown(); renderCats();
            renderAccounts('account'); renderAccounts('to-account'); handleAcc();
        }

        function handleSubCheckboxChange() {
            const checked = document.getElementById('is-sub').checked;
            document.getElementById('sub-details').classList.toggle('hidden', !checked);
            if (checked) populateSubDropdown();
        }

        function handleExistingSubChange() {
            const isExisting = document.getElementById('is-existing-sub').checked;
            document.getElementById('existing-sub-dropdown').classList.toggle('hidden', !isExisting);
            document.getElementById('new-sub-details').classList.toggle('hidden', isExisting);
            if (isExisting) populateSubDropdown();
        }

        function populateSubDropdown() {
            const isExisting = document.getElementById('is-existing-sub').checked;
            if (!isExisting) return;
            const subNames = [...new Set(allTransactionsData.filter(tx => tx.subName && tx.subName.trim()).map(tx => tx.subName))];
            const activeSubs = subNames.filter(name => {
                const st = subStatuses.find(s => s.subName === name);
                const matchingTxns = allTransactionsData.filter(t => t.subName === name);
                const tx = matchingTxns[0];
                if (!tx) return false;

                const isTransfer = tx.toAccountId && (!tx.categoryId || tx.categoryId === 0);
                const matchesType = (currentType === 'transfer') ? isTransfer : !isTransfer;
                return (!st || !st.isStopped) && matchesType;
            });
            const s = document.getElementById('sub-select');
            if (!s) return;
            const currentVal = s.value;
            s.innerHTML = '<option value="">' + (currentType === 'transfer' ? '-- Select Transfer --' : '-- Select Subscription --') + '</option>';
            activeSubs.forEach(n => {
                const opt = new Option(n, n); if (n === currentVal) opt.selected = true; s.add(opt);
            });
        }

        function handleCustomFreqToggle() {
            const checked = document.getElementById('custom-freq-check').checked;
            const unitSelect = document.getElementById('sub-freq-unit');
            unitSelect.classList.toggle('hidden', !checked);
            if (!checked) {
                unitSelect.value = 'MONTHS';
                document.getElementById('sub-freq').disabled = false;
            }
        }

        function handleFreqUnitChange() {
            const unit = document.getElementById('sub-freq-unit').value;
            const freqInput = document.getElementById('sub-freq');
            if (unit === 'WHEN_NEEDED') {
                freqInput.value = '';
                freqInput.disabled = true;
            } else {
                freqInput.disabled = false;
                if (!freqInput.value) freqInput.value = '1';
            }
        }

        function handleSubSelectChange() {
            const name = document.getElementById('sub-select').value;
            const txn = allTransactionsData.find(t => t.subName === name);
            if (txn) {
                document.getElementById('sub-name').value = txn.subName;
                document.getElementById('sub-freq').value = txn.subFrequency || '';
                if (txn.subFrequencyUnit) {
                    const isCustom = txn.subFrequencyUnit !== 'MONTHS';
                    document.getElementById('custom-freq-check').checked = isCustom;
                    document.getElementById('sub-freq-unit').classList.toggle('hidden', !isCustom);
                    document.getElementById('sub-freq-unit').value = txn.subFrequencyUnit;
                    if (txn.subFrequencyUnit === 'WHEN_NEEDED') {
                        document.getElementById('sub-freq').disabled = true;
                    }
                }
            }
        }

        function handleAcc() {
            const v = document.getElementById('account').value;
            const a = accounts.find(i => i.id == v);
            const isO = (v === 'on_account_loan') || (a && a.majorHeadId === 6);
            document.getElementById('row-party').classList.toggle('hidden', !isO);
            if(isO) document.getElementById('lbl-party').innerText = currentType === 'transfer' ? 'From Party' : (currentType === 'income' ? 'Payer Name' : 'Payee Name');

            if(currentType === 'transfer') {
                const tv = document.getElementById('to-account').value;
                const ta = accounts.find(i => i.id == tv);
                const isToO = (tv === 'on_account_loan') || (ta && ta.majorHeadId === 6);
                document.getElementById('row-to-party').classList.toggle('hidden', !isToO);
            } else {
                document.getElementById('row-to-party').classList.add('hidden');
            }
        }

        async function loadData() {
            try {
                const h = { 'Authorization': `Bearer ${token}` };
                const endpoints = [
                    'accounts', 'categories', 'tags', 'parties',
                    'major_heads', 'minor_heads', 'transactions', 'subscription_statuses', 'notes', 'notebooks'
                ];

                const responses = await Promise.all(
                    endpoints.map(ep => fetch(`${API}/api/${ep}`, { headers: h }).then(r => { if (r.status === 401) throw new Error('unauthorized'); return r.ok ? r.json() : []; }))
                );

                accounts = responses[0]; categories = responses[1]; tags = responses[2]; parties = responses[3];
                majorHeads = responses[4]; minorHeads = responses[5]; allTransactionsData = responses[6]; subStatuses = responses[7];
                notes = responses[8]; notebooks = responses[9];
                renderAccounts('account'); renderAccounts('to-account'); renderCats(); renderTags(); renderParties(); populateSubDropdown();
                renderNotebooks(); renderNotes();
            } catch(e) { if (e && e.message === 'unauthorized') { logout(); return; } console.error("Data load error", e); }
        }

        function renderAccounts(targetId, filter = "") {
            const s = document.getElementById(targetId); if (!s) return;
            const currentVal = s.value;
            const filteredAccounts = accounts.filter(a => a.majorHeadId !== 6 && a.name.toLowerCase().includes(filter.toLowerCase()));
            const onAccountLoanAccounts = accounts.filter(a => a.majorHeadId === 6);
            const options = ['<option value="">-- Choose Account --</option>'];
            const isOALSelected = currentVal === 'on_account_loan';
            if (onAccountLoanAccounts.length > 0) {
                if (isOALSelected || "on account (loan)".includes(filter.toLowerCase()) || filter === "") {
                    options.push(`<option value="on_account_loan" ${isOALSelected ? 'selected' : ''}>On Account (Loan)</option>`);
                }
            }
            filteredAccounts.forEach(a => {
                if (a.id == currentVal || a.name.toLowerCase().includes(filter.toLowerCase())) {
                    options.push(`<option value="${esc(a.id)}" ${a.id == currentVal ? 'selected' : ''}>${esc(a.name)}</option>`);
                }
            });
            s.innerHTML = options.join('');
            if (currentVal) s.value = currentVal;
        }

        function renderCats(filter = "") {
            const s = document.getElementById('category'); if (!s) return;
            const currentVal = s.value;
            const filtered = categories.filter(c => c.type === currentType);
            let html = '<option value="">-- Choose Category --</option>';
            filtered.forEach(c => {
                if (c.id == currentVal || c.name.toLowerCase().includes(filter.toLowerCase())) {
                    html += `<option value="${esc(c.id)}" ${c.id == currentVal ? 'selected' : ''}>${esc(c.name)}</option>`;
                }
            });
            s.innerHTML = html;
        }

        function renderTags() {
            const sT = document.getElementById('tag'); if (!sT) return;
            let html = '<option value="">No Tag</option>';
            tags.forEach(t => { html += `<option value="${esc(t.id)}">${esc(t.name)}</option>`; });
            sT.innerHTML = html;
        }

        function renderParties() {
            const sP1 = document.getElementById('party'), sP2 = document.getElementById('to-party');
            if (!sP1 || !sP2) return;
            const onAccountLoanAccounts = accounts.filter(a => a.majorHeadId === 6);
            let html = '<option value="">-- Select Person --</option>';
            onAccountLoanAccounts.forEach(p => { html += `<option value="${esc(p.id)}">${esc(p.name)}</option>`; });
            sP1.innerHTML = html; sP2.innerHTML = html;
        }

        async function loadTxns() {
            const b = document.querySelector('#txn-table tbody'); b.innerHTML = '<tr><td colspan="3" style="text-align:center; padding: 2rem;">Loading history...</td></tr>';
            try {
                const r = await fetch(`${API}/api/transactions`, { headers: { 'Authorization': `Bearer ${token}` } });
                const d = await r.json(); allTransactionsData = d;
                b.innerHTML = d.slice(0, 50).map(t => {
                    let cls = t.categoryType === 'income' ? 'inc' : (t.categoryId ? 'exp' : 'tnf');
                    return `<tr>
                        <td><div style="font-weight:700;">${esc(t.date)}</div><div style="font-size:0.75rem; color:var(--sec)">${esc(t.time)}</div></td>
                        <td><div style="font-weight:700;">${esc(t.categoryName || 'Transfer')}</div><div style="font-size:0.75rem; color:var(--sec)">${esc(t.accountName)}${t.toAccountName ? ' → '+esc(t.toAccountName) : ''}</div></td>
                        <td style="text-align:right" class="${cls}">${t.amount.toLocaleString(undefined, {minimumFractionDigits: 2})}</td>
                    </tr>`;
                }).join('');
            } catch(e) { b.innerHTML = '<tr><td colspan="3">Error loading transactions.</td></tr>'; }
        }

        async function loadNotes() {
            const h = { 'Authorization': `Bearer ${token}` };
            try {
                const r = await fetch(`${API}/api/notes`, { headers: h });
                notes = await r.json(); renderNotes();
            } catch(e) { msg("Notes load fail."); }
        }

        function renderNotes(filter = "") {
            const container = document.getElementById('notes-list');
            let filtered = notes.filter(n => n.title.toLowerCase().includes(filter.toLowerCase()) || n.content.toLowerCase().includes(filter.toLowerCase()));

            if (selectedNotebookId !== null) {
                filtered = filtered.filter(n => n.notebookId === selectedNotebookId);
            }

            container.innerHTML = filtered.map(n => {
                let preview = n.content;
                if (n.type === 'checklist') {
                    try {
                        const items = JSON.parse(n.content);
                        preview = items.map(it => (it.checked ? '☑ ' : '☐ ') + String(it.text ?? '')).join(', ');
                    } catch(e) { preview = "Checklist Data"; }
                }

                const typeLabel = n.type === 'checklist' ? '📋 ' : '📝 ';
                return `<div class="note-card" data-onclick="viewNote(${num(n.id)})"><h4>${typeLabel}${esc(n.title)}</h4><p>${esc(preview)}</p></div>`;
            }).join('');
            if (filtered.length === 0) container.innerHTML = '<p style="text-align:center; color: var(--sec);">No notes found.</p>';
        }

        function viewNote(id) {
            currentNote = notes.find(n => n.id === id); if (!currentNote) return;
            document.getElementById('v-note-title').innerText = currentNote.title;

            const datesEl = document.getElementById('v-note-dates');
            const created = new Date(currentNote.createdAt).toLocaleString();
            let datesHtml = `Created: ${created}`;
            if (currentNote.editedAt) {
                datesHtml += `<br>Edited: ${new Date(currentNote.editedAt).toLocaleString()}`;
            }
            datesEl.innerHTML = datesHtml;

            const contentEl = document.getElementById('v-note-content');
            if (currentNote.type === 'checklist') {
                try {
                    const items = JSON.parse(currentNote.content);
                    contentEl.innerHTML = items.map((it, idx) => `
                        <div class="checklist-item">
                            <input type="checkbox" ${it.checked ? 'checked' : ''} data-onchange="toggleWebChecklist(${num(currentNote.id)}, ${idx}, this.checked)">
                            <span class="text" style="${it.checked ? 'text-decoration: line-through; color: var(--sec);' : ''}">${esc(it.text)}</span>
                            ${it.quantity > 1 ? `<span class="qty">x${num(it.quantity)}</span>` : ''}
                        </div>
                    `).join('');
                } catch(e) { contentEl.innerText = "Error parsing checklist"; }
            } else {
                contentEl.innerHTML = renderMarkdown(currentNote.content);
            }

            document.getElementById('edit-note-btn').onclick = () => showNoteEditor(currentNote);
            showScreen('note-view');
        }

        async function toggleWebChecklist(noteId, itemIdx, checked) {
            const note = notes.find(n => n.id === noteId);
            if (!note) return;
            try {
                const items = JSON.parse(note.content);
                items[itemIdx].checked = checked;
                const newContent = JSON.stringify(items);
                const payload = { ...note, content: newContent };
                const r = await fetch(`${API}/api/notes`, { method: 'POST', headers: { 'Authorization': `Bearer ${token}`, 'Content-Type': 'application/json' }, body: JSON.stringify(payload) });
                if (r.ok) {
                    note.content = newContent;
                    viewNote(noteId); 
                }
            } catch(e) { alert("Update failed"); }
        }

        function renderNotebooks() {
            const container = document.getElementById('notebooks-list');
            let html = `
                <div data-onclick="selectNotebook(null)" style="padding: 0.75rem 1rem; border-radius: 8px; cursor: pointer; margin-bottom: 0.25rem; font-weight: 600; font-size: 0.9rem; background: ${selectedNotebookId === null ? 'var(--pri)' : 'transparent'}; color: ${selectedNotebookId === null ? 'white' : 'var(--text)'}; transition: var(--transition);">
                    All Notes
                </div>
            `;

            notebooks.forEach(nb => {
                const isActive = selectedNotebookId === nb.id;
                html += `
                    <div data-onclick="selectNotebook(${num(nb.id)})" style="padding: 0.75rem 1rem; border-radius: 8px; cursor: pointer; margin-bottom: 0.25rem; font-weight: 600; font-size: 0.9rem; background: ${isActive ? 'var(--pri)' : 'transparent'}; color: ${isActive ? 'white' : 'var(--text)'}; transition: var(--transition);">
                        📚 ${esc(nb.name)}
                    </div>
                `;
            });
            container.innerHTML = html;
        }

        function selectNotebook(id) {
            selectedNotebookId = id;
            renderNotebooks();
            renderNotes(document.getElementById('notes-search').value);
        }

        async function createNotebook() {
            const name = prompt("Enter notebook name:");
            if (!name || !name.trim()) return;
            const payload = { id: 0, name: name.trim(), createdAt: Date.now() };
            try {
                const r = await fetch(`${API}/api/notebooks`, { method: 'POST', headers: { 'Authorization': `Bearer ${token}`, 'Content-Type': 'application/json' }, body: JSON.stringify(payload) });
                if (r.ok) { await loadData(); } else { alert("Save failed"); }
            } catch(e) { alert("Network error"); }
        }

        function handleNoteTypeChange() {
            const type = document.getElementById('e-note-type').value;
            document.getElementById('e-note-text-container').classList.toggle('hidden', type !== 'text');
            document.getElementById('e-note-checklist-container').classList.toggle('hidden', type !== 'checklist');

            if (type === 'checklist' && document.getElementById('e-checklist-items').children.length === 0) {
                addChecklistItem();
            }
        }

        function addChecklistItem(text = '', checked = false, qty = 1) {
            const container = document.getElementById('e-checklist-items');
            const item = document.createElement('div');
            item.className = 'e-checklist-item';
            item.innerHTML = `
                <input type="checkbox" class="e-item-check" ${checked ? 'checked' : ''}>
                <input type="text" class="e-item-text" value="${esc(text)}" placeholder="Item description" style="flex:1">
                <input type="number" class="e-item-qty" value="${num(qty)}" min="1" style="width: 120px">
                <button data-onclick="this.parentElement.remove()" style="color:var(--exp); background:none; border:none; font-size:1.2rem; cursor:pointer;">×</button>
            `;
            container.appendChild(item);
        }

        function showNoteEditor(note = null, forceType = null) {
            currentNote = note;
            document.getElementById('e-note-title').value = note ? note.title : "";
            const type = forceType || (note ? note.type : "text");
            document.getElementById('e-note-type').value = type;

            document.getElementById('e-checklist-items').innerHTML = '';
            if (type === 'checklist' && note) {
                try {
                    const items = JSON.parse(note.content);
                    items.forEach(it => addChecklistItem(it.text, it.checked, it.quantity));
                } catch(e) {}
            } else {
                document.getElementById('e-note-content').value = note ? note.content : "";
            }

            handleNoteTypeChange();
            showScreen('note-edit');
        }

        async function saveNote() {
            const btn = document.getElementById('save-note-btn');
            const title = document.getElementById('e-note-title').value;
            const type = document.getElementById('e-note-type').value;
            let content = "";

            if (type === 'checklist') {
                const items = [];
                document.querySelectorAll('.e-checklist-item').forEach(el => {
                    items.push({
                        text: el.querySelector('.e-item-text').value,
                        checked: el.querySelector('.e-item-check').checked,
                        quantity: parseInt(el.querySelector('.e-item-qty').value) || 1
                    });
                });
                content = JSON.stringify(items);
            } else {
                content = document.getElementById('e-note-content').value;
            }

            if (!title.trim()) { alert("Title is mandatory"); return; }

            btn.disabled = true;
            btn.innerText = "Saving Note...";

            const payload = {
                id: currentNote ? currentNote.id : 0,
                title: title,
                content: content,
                type: type,
                notebookId: currentNote ? currentNote.notebookId : selectedNotebookId,
                createdAt: currentNote ? currentNote.createdAt : Date.now(),
                editedAt: currentNote ? Date.now() : null
            };
            try {
                const r = await fetch(`${API}/api/notes`, { method: 'POST', headers: { 'Authorization': `Bearer ${token}`, 'Content-Type': 'application/json' }, body: JSON.stringify(payload) });
                if (r.ok) { await loadNotes(); showScreen('notes'); } else { alert("Save failed"); }
            } catch(e) { alert("Network error"); }
            finally {
                btn.disabled = false;
                btn.innerText = "Save Note";
            }
        }

        function toggleNoteMenu() { document.getElementById('note-menu').classList.toggle('hidden'); }

        function toggleFabMenu() {
            document.getElementById('notes-fab-container').classList.toggle('active');
        }

        function showNoteEditorWithParams(type) {
            toggleFabMenu();
            showNoteEditor(null, type);
        }

        async function confirmDeleteNote() {
            if (!currentNote) return;
            if (confirm("Are you sure you want to delete this note?")) {
                try {
                    const r = await fetch(`${API}/api/notes/${currentNote.id}`, { method: 'DELETE', headers: { 'Authorization': `Bearer ${token}` } });
                    if (r.ok) { showScreen('notes'); } else { alert("Delete failed"); }
                } catch(e) { alert("Network error"); }
            }
        }

        function setExportTab(t) {
            exportTab = t;
            document.getElementById('tab-txns').classList.toggle('active', t === 'txns');
            document.getElementById('tab-bal').classList.toggle('active', t === 'bal');
            document.getElementById('export-txns').classList.toggle('hidden', t !== 'txns');
            document.getElementById('export-bal').classList.toggle('hidden', t !== 'bal');
        }

        function populateExportFilters() {
            const today = new Date().toISOString().split('T')[0];
            document.getElementById('exp-start').value = today;
            document.getElementById('exp-end').value = today;
            document.getElementById('exp-asof').value = today;
            fillSelect('exp-major', majorHeads); fillSelect('bal-major', majorHeads);
            fillSelect('exp-cat', categories.map(c => ({ id: c.id, name: `[${c.type.toUpperCase()}] ${c.name}` })));
            fillSelect('exp-tag', tags);
            refreshExportDropdowns(); refreshBalDropdowns();
            const subs = [...new Set(allTransactionsData.filter(t => t.subName).map(t => t.subName))];
            fillSelect('exp-sub', subs.map(s => ({ id: s, name: s })));
        }

        function updateCheckmarks(select) {
            Array.from(select.options).forEach(opt => {
                const text = opt.text.replace(/^✓ /, '');
                opt.text = opt.selected ? '✓ ' + text : text;
            });
        }

        function fillSelect(id, list, placeholder = null) {
            const s = document.getElementById(id); if (!s) return;
            const selectedValues = Array.from(s.selectedOptions).map(o => o.value);
            s.innerHTML = ''; if (placeholder) s.innerHTML += `<option value="">${esc(placeholder)}</option>`;
            list.forEach(i => {
                const isSelected = selectedValues.includes(i.id.toString());
                const name = isSelected ? '✓ ' + i.name : i.name;
                const opt = new Option(name, i.id); opt.selected = isSelected; s.add(opt);
            });
        }

        function refreshExportDropdowns() {
            const selectedMajors = Array.from(document.getElementById('exp-major').selectedOptions).map(o => parseInt(o.value));
            const filteredMicros = selectedMajors.length ? accounts.filter(a => selectedMajors.includes(a.majorHeadId)) : accounts;
            fillSelect('exp-micro', filteredMicros);
        }

        function refreshBalDropdowns() {
            const selectedMajors = Array.from(document.getElementById('bal-major').selectedOptions).map(o => parseInt(o.value));
            const filteredMinors = selectedMajors.length ? minorHeads.filter(m => selectedMajors.includes(m.majorHeadId)) : minorHeads;
            fillSelect('bal-minor', filteredMinors);
            refreshMicroBal();
        }

        function refreshMicroBal() {
            const selectedMinors = Array.from(document.getElementById('bal-minor').selectedOptions).map(o => parseInt(o.value));
            const filteredMicros = selectedMinors.length ? accounts.filter(a => selectedMinors.includes(a.minorHeadId)) : accounts;
            fillSelect('bal-micro', filteredMicros);
        }

        async function handleExport() {
            const btn = document.getElementById('dl-btn'); btn.disabled = true; btn.innerText = 'Exporting...';
            try {
                if (exportTab === 'txns') {
                    const start = document.getElementById('exp-start').value;
                    const end = document.getElementById('exp-end').value;
                    if (!start || !end) throw new Error("Dates mandatory");
                    const majors = Array.from(document.getElementById('exp-major').selectedOptions).map(o => parseInt(o.value));
                    const micros = Array.from(document.getElementById('exp-micro').selectedOptions).map(o => parseInt(o.value));
                    const cats = Array.from(document.getElementById('exp-cat').selectedOptions).map(o => parseInt(o.value));
                    const txnTags = Array.from(document.getElementById('exp-tag').selectedOptions).map(o => parseInt(o.value));
                    const subs = Array.from(document.getElementById('exp-sub').selectedOptions).map(o => o.value);
                    const notesFilter = document.getElementById('exp-notes').value.split(',').map(n => n.trim().toLowerCase()).filter(n => n);
                    const filtered = allTransactionsData.filter(t => {
                        if (t.date < start || t.date > end) return false;
                        const acc = accounts.find(a => a.id === t.accountId);
                        const minor = acc ? minorHeads.find(m => m.id === acc.minorHeadId) : null;
                        const major = minor ? majorHeads.find(mj => mj.id === minor.majorHeadId) : null;
                        if (majors.length && (!major || !majors.includes(major.id))) return false;
                        if (micros.length && !micros.includes(t.accountId) && (!t.toAccountId || !micros.includes(t.toAccountId))) return false;
                        if (cats.length && (!t.categoryId || !cats.includes(t.categoryId))) return false;
                        if (txnTags.length) {
                            const tTags = t.tags ? t.tags.split(',').map(it => parseInt(it)) : [];
                            if (!tTags.some(it => txnTags.includes(it))) return false;
                        }
                        if (subs.length && (!t.subName || !subs.includes(t.subName))) return false;
                        if (notesFilter.length) {
                            const tNote = (t.note || "").toLowerCase();
                            if (!notesFilter.some(n => tNote.includes(n))) return false;
                        }
                        return true;
                    });

                    const exportData = filtered.map(t => {
                        const tTagsNames = t.tags ? t.tags.split(',').map(id => {
                            const found = tags.find(tag => tag.id == id);
                            return found ? found.name : id;
                        }).join('; ') : "";

                        const isSub = t.subName ? "Yes" : "No";

                        return {
                            Date: t.date,
                            Time: t.time,
                            TxnNumber: t.transactionNumber || "",
                            Type: (t.categoryType || "Transfer").toUpperCase(),
                            Account: t.accountName,
                            ToAccount: t.toAccountName || "",
                            Category: t.categoryName || "",
                            Amount: t.amount,
                            Note: t.note || "",
                            Tags: tTagsNames,
                            IsSubscription: isSub,
                            SubscriptionName: t.subName || ""
                        };
                    });

                    downloadCsv(exportData, "txns.csv");
                } else {
                    const asof = document.getElementById('exp-asof').value; if (!asof) throw new Error("As Of Date mandatory");
                    const majors = Array.from(document.getElementById('bal-major').selectedOptions).map(o => parseInt(o.value));
                    const minors = Array.from(document.getElementById('bal-minor').selectedOptions).map(o => parseInt(o.value));
                    const micros = Array.from(document.getElementById('bal-micro').selectedOptions).map(o => parseInt(o.value));
                    const computeBal = (accId, date) => {
                        const acc = accounts.find(a => a.id === accId); let b = acc ? (acc.openingBalance || 0) : 0;
                        allTransactionsData.filter(t => t.date <= date && (t.accountId === accId || t.toAccountId === accId)).forEach(t => {
                            if (t.toAccountId === accId) b += t.amount;
                            else if (t.accountId === accId) { if (t.categoryType === 'income') b += t.amount; else b -= t.amount; }
                        });
                        return b;
                    };
                    const balData = accounts.map(a => {
                        const minor = minorHeads.find(m => m.id === a.minorHeadId);
                        const major = minor ? majorHeads.find(mj => mj.id === minor.majorHeadId) : null;
                        if (majors.length && (!major || !majors.includes(major.id))) return null;
                        if (minors.length && (!minor || !minors.includes(minor.id))) return null;
                        if (micros.length && !micros.includes(a.id)) return null;
                        return { Account: a.name, Major: major ? major.name : "Others", Minor: minor ? minor.name : "Default", Balance: computeBal(a.id, asof) };
                    }).filter(a => a !== null);
                    downloadCsv(balData, "balances.csv");
                }
            } catch (err) { alert(err.message); }
            finally { btn.disabled = false; btn.innerText = 'Download CSV'; }
        }

        function downloadCsv(data, filename) {
            if (!data.length) { alert("No data"); return; }
            const keys = Object.keys(data[0]);
            const csv = [keys.join(','), ...data.map(row => keys.map(k => {
                let v = row[k] === null || row[k] === undefined ? "" : row[k];
                if (typeof v === 'string' && (v.includes(',') || v.includes('"') || v.includes('\n'))) v = `"${v.replace(/"/g, '""')}"`;
                return v;
            }).join(','))].join('\n');
            const blob = new Blob([csv], { type: 'text/csv' });
            const url = window.URL.createObjectURL(blob);
            const a = document.createElement('a'); a.setAttribute('hidden', ''); a.setAttribute('href', url); a.setAttribute('download', filename);
            document.body.appendChild(a); a.click(); document.body.removeChild(a);
        }

        document.getElementById('txn-form').onsubmit = async (e) => {
            e.preventDefault();
            const btn = document.getElementById('save-btn'); btn.disabled = true; btn.innerText = 'Saving...';
            const isSub = document.getElementById('is-sub').checked;
            const subNameVal = isSub ? document.getElementById('sub-name').value : null;
            const freqUnitVal = isSub ? (document.getElementById('custom-freq-check').checked ? document.getElementById('sub-freq-unit').value : 'MONTHS') : null;
            const subFreqVal = isSub ? (freqUnitVal === 'WHEN_NEEDED' ? null : (parseInt(document.getElementById('sub-freq').value) || 1)) : null;
            const isExistingSub = document.getElementById('is-existing-sub').checked;
            if (subNameVal && !isExistingSub && allTransactionsData.some(t => t.subName && t.subName.toLowerCase() === subNameVal.toLowerCase())) {
                alert("Subscription exists"); btn.disabled = false; return;
            }
            const d = {
                date: document.getElementById('date').value, time: document.getElementById('time').value,
                amount: parseFloat(document.getElementById('amount').value),
                accountId: document.getElementById('account').value === 'on_account_loan' ? (parseInt(document.getElementById('party').value) || 0) : parseInt(document.getElementById('account').value),
                categoryId: currentType !== 'transfer' ? parseInt(document.getElementById('category').value) : null,
                toAccountId: currentType === 'transfer' ? (document.getElementById('to-account').value === 'on_account_loan' ? parseInt(document.getElementById('to-party').value) : parseInt(document.getElementById('to-account').value)) : null,
                note: document.getElementById('note').value, tags: document.getElementById('tag').value || null,
                subName: subNameVal, subFrequency: subFreqVal, subFrequencyUnit: freqUnitVal
            };
            try {
                const r = await fetch(`${API}/api/transactions`, { method: 'POST', headers: { 'Authorization': `Bearer ${token}`, 'Content-Type': 'application/json' }, body: JSON.stringify(d) });
                if(r.ok) {
                    alert('Saved successfully!');
                    await loadData(); 
                    showScreen('nav');
                }
                else { alert('Save failed'); }
            } catch (err) { alert('Network error'); }
            finally { btn.disabled = false; btn.innerText = 'Save Record'; }
        };

        init();
    
(function () {
    function parseArg(tok, el) {
        tok = tok.trim();
        if (tok === 'this') return el;
        if (tok === 'this.value') return el.value;
        if (tok === 'this.checked') return el.checked;
        if (tok === 'null') return null;
        if (/^-?\d+(\.\d+)?$/.test(tok)) return Number(tok);
        const m = tok.match(/^'([^'\\]*)'$/);
        if (m) return m[1];
        throw new Error('Unsupported handler argument');
    }
    function run(expr, el) {
        expr.split(';').forEach(function (part) {
            part = part.trim();
            if (!part) return;
            if (part === 'this.parentElement.remove()') { el.parentElement.remove(); return; }
            const m = part.match(/^([A-Za-z_$][\w$]*)\((.*)\)$/);
            if (!m) return;
            const fn = window[m[1]];
            if (typeof fn !== 'function') return;
            const raw = m[2].trim();
            fn.apply(null, raw === '' ? [] : raw.split(',').map(function (a) { return parseArg(a, el); }));
        });
    }
    ['click', 'change', 'input'].forEach(function (type) {
        document.addEventListener(type, function (e) {
            const el = e.target && e.target.closest ? e.target.closest('[data-on' + type + ']') : null;
            if (el) { try { run(el.getAttribute('data-on' + type), el); } catch (err) { } }
        });
    });
})();
