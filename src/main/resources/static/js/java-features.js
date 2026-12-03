/* Additive Java features: reuse the website's accounts, pages and design system. */
(() => {
  const escape = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  let filters = {}, lastSearch = '';
  let previousFocus = null;
  const request = (endpoint, options) => api.request('/java/' + endpoint, options);
  const button = (text, action, cls = 'btn btn-secondary btn-sm') => {
    const el = document.createElement('button'); el.type = 'button'; el.className = cls; el.textContent = text;
    el.addEventListener('click', async () => { el.disabled = true; try { await action(); } catch (e) { App.showToast(e.message, 'error'); } finally { el.disabled = false; } });
    return el;
  };
  const node = (tag, text, cls) => { const n = document.createElement(tag); if (text !== undefined) n.textContent = text; if (cls) n.className = cls; return n; };
  function authenticated() { if (App.currentUser) return true; App.openAuthModal('login'); return false; }
  function modal(title, content) {
    previousFocus = document.activeElement;
    const overlay = document.getElementById('java-feature-modal');
    const body = document.getElementById('java-feature-content'); body.replaceChildren(node('h2', title, 'java-modal-title'));
    if (typeof content === 'string') { const area = node('div'); area.innerHTML = content; body.append(area); } else body.append(content);
    overlay.classList.add('active'); overlay.scrollTop = 0; overlay.querySelector('.java-feature-dialog').scrollTop = 0; document.getElementById('java-feature-close').focus({preventScroll: true});
  }
  function closeModal() { document.getElementById('java-feature-modal').classList.remove('active'); previousFocus?.focus(); }
  async function activity() {
    if (!authenticated()) return;
    const result = await request('activity'); const body = node('div');
    body.append(node('p', 'Your saved Java events. Drafts, report actions, matching comparisons and handovers are recorded here.', 'java-muted'));
    if (!result.events.length) body.append(node('p', 'No events yet. Save a draft or compare a match to get started.'));
    for (const event of result.events) {
      const row = node('article', undefined, 'java-activity-row');
      row.append(node('strong', event.event.toLowerCase().replaceAll('_', ' ')), node('p', event.detail, 'java-muted'), node('small', new Date(event.created_at).toLocaleString())); body.append(row);
    }
    modal('Activity history', body);
  }
  async function downloadCsv() {
    if (!authenticated()) return;
    const response = await fetch('/api/java/export', {headers: {Authorization: `Bearer ${api.getToken()}`}});
    if (!response.ok) { const error = await response.json(); throw new Error(error.detail || 'Could not export reports.'); }
    const url = URL.createObjectURL(await response.blob()); const anchor = document.createElement('a'); anchor.href = url; anchor.download = 'campus-reports.csv'; document.body.append(anchor); anchor.click(); anchor.remove(); setTimeout(() => URL.revokeObjectURL(url), 30000);
    App.showToast('Your reports were exported.', 'success');
  }
  async function compare() {
    if (!authenticated()) return;
    if (!App.activeChatRoomId) { App.showToast('Select a conversation first.', 'info'); return; }
    const response = await request('compare/' + encodeURIComponent(App.activeChatRoomId));
    const body = node('div'); body.append(node('p', 'Compare shared-word matching with the trained model for this report pair. Automatic matching continues to use the existing ML model.', 'java-muted'));
    for (const result of response.results) {
      const card = node('article', undefined, 'java-comparison');
      card.append(node('h3', result.method), node('strong', `${result.score}/100 · cutoff ${result.threshold}`), node('p', result.evidence.explanation), node('p', `Shared terms: ${(result.evidence.shared_terms || []).join(', ') || 'none'}`, 'java-muted'));
      body.append(card);
    }
    body.append(node('p', 'A model score suggests a connection; it is not proof of ownership.', 'java-muted')); modal('Compare matching methods', body);
  }
  function addDraftControls(kind) {
    const form = document.getElementById(`report-${kind}-form`); if (!form) return;
    const tools = node('div', undefined, 'java-draft-tools');
    tools.append(button('Save draft', async () => {
      if (!authenticated()) return; const fields = {type: kind.toUpperCase()};
      for (const key of ['title','category','description','location','item_date']) fields[key] = form.elements.namedItem(key)?.value || '';
      await request('draft', {method: 'POST', body: JSON.stringify(fields)}); App.showToast('Draft saved. Text fields can be restored later; reattach your photo when submitting.', 'success');
    }), button('Restore draft', async () => {
      if (!authenticated()) return; const draft = await request('draft');
      if (!draft.title && !draft.description) { App.showToast('No saved draft yet.', 'info'); return; }
      const targetKind = draft.type === 'FOUND' ? 'found' : 'lost'; App.navigateTo(`report-${targetKind}`);
      const target = document.getElementById(`report-${targetKind}-form`);
      for (const [key, value] of Object.entries(draft)) if (target.elements.namedItem(key)) target.elements.namedItem(key).value = value;
      App.showToast('Your draft has been restored. Reattach a photo if needed.', 'success');
    }));
    const text = node('small', 'Save your progress and return later. Drafts store text fields only.', 'java-muted'); tools.append(text); form.append(tools);
  }
  api.items.getMyPosts = async function () {
    const result = await request('reports?' + new URLSearchParams(filters)); lastSearch = `${result.count} report(s) match your filters.`; return result;
  };
  const originalLoad = App.loadMyPosts;
  App.loadMyPosts = async function (...args) {
    await originalLoad.apply(this, args);
    const hint = document.getElementById('java-search-hint'); if (hint) hint.textContent = lastSearch ? lastSearch : '';
  };
  const originalQuickLogin = App.quickLogin;
  App.quickLogin = async function (...args) { filters = {}; document.getElementById('java-search-form')?.reset(); closeModal(); return originalQuickLogin.apply(this, args); };
  const originalSelectRoom = App.selectChatRoom;
  App.selectChatRoom = async function (...args) { await originalSelectRoom.apply(this, args); const compare = document.getElementById('java-compare-button'); if (compare) compare.disabled = !this.activeChatRoomId; };
  document.addEventListener('DOMContentLoaded', () => {
    const overlay = node('div', undefined, 'modal-overlay'); overlay.id = 'java-feature-modal'; overlay.setAttribute('role','dialog'); overlay.setAttribute('aria-modal','true'); overlay.setAttribute('aria-label','Java feature details');
    const dialog = node('div', undefined, 'modal-dialog java-feature-dialog'); const close = button('×', closeModal, 'modal-close'); close.id = 'java-feature-close'; close.setAttribute('aria-label','Close Java details');
    const content = node('div'); content.id = 'java-feature-content'; dialog.append(close, content); overlay.append(dialog); document.body.append(overlay);
    overlay.addEventListener('click', event => { if (event.target === overlay) closeModal(); });
    overlay.addEventListener('keydown', event => {
      if (event.key === 'Escape') closeModal();
      if (event.key === 'Tab') {const focusable=[...overlay.querySelectorAll('button:not([disabled]),a[href]')];const first=focusable[0],last=focusable.at(-1);if(event.shiftKey&&document.activeElement===first){event.preventDefault();last.focus();}else if(!event.shiftKey&&document.activeElement===last){event.preventDefault();first.focus();}}
    });
    addDraftControls('lost'); addDraftControls('found');
    const myReports = document.getElementById('view-my-posts'); const bar = node('div', undefined, 'java-report-tools');
    bar.append(button('Export CSV', downloadCsv), button('Activity history', activity));
    const form = node('form', undefined, 'java-search-form'); form.id = 'java-search-form';
    const search = node('input'); search.type='search'; search.name='search'; search.placeholder='Search your reports'; search.className='form-input';search.setAttribute('aria-label','Search your reports');
    const category = node('select'); category.name='category'; category.className='form-select'; category.setAttribute('aria-label','Filter your reports by category');
    category.innerHTML='<option value="">All categories</option>'+document.getElementById('lost-category').innerHTML;
    const location = node('input'); location.name='location';location.placeholder='Location (optional)';location.className='form-input';location.setAttribute('aria-label','Filter your reports by location');
    const submit = node('button','Search','btn btn-primary btn-sm');submit.type='submit';
    form.append(search,category,location,submit,button('Reset',async()=>{filters={};form.reset();await App.loadMyPosts();}));
    form.addEventListener('submit',async event=>{event.preventDefault();filters=Object.fromEntries(new FormData(form));await App.loadMyPosts();});
    const hint = node('p','', 'java-search-hint');hint.id='java-search-hint';
    const list=document.getElementById('my-posts-list'); myReports.insertBefore(bar,list);myReports.insertBefore(form,list);myReports.insertBefore(hint,list);
    const compareButton = button('Compare matching',compare);compareButton.id='java-compare-button';compareButton.disabled=true;document.querySelector('.chat-header-actions').prepend(compareButton);
    window.addEventListener('auth:expired',closeModal);
  });
})();
