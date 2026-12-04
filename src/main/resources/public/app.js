const body = document.querySelector('#items-body');
const feedback = document.querySelector('#feedback');
const dialog = document.querySelector('#item-dialog');
let items = [];
let feedbackTimer;

function showFeedback(message, isError = false) {
  feedback.textContent = message;
  feedback.classList.toggle('error', isError);
  clearTimeout(feedbackTimer);
  feedbackTimer = setTimeout(() => { feedback.textContent = ''; feedback.classList.remove('error'); }, 4500);
}

async function api(path, options = {}) {
  const response = await fetch(path, { ...options, headers: { 'Content-Type': 'application/json', ...(options.headers || {}) } });
  const contentType = response.headers.get('content-type') || '';
  const result = contentType.includes('application/json') ? await response.json() : null;
  if (!response.ok) throw new Error(result?.error || `Request failed (${response.status})`);
  return result;
}

function formatMoney(value) {
  return new Intl.NumberFormat(undefined, { style: 'currency', currency: 'USD' }).format(Number(value || 0));
}
function formatDate(value) {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '—' : new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', year: 'numeric' }).format(date);
}
function escapeHtml(value) {
  return String(value).replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char]);
}

function render() {
  const term = document.querySelector('#search').value.trim().toLowerCase();
  const shown = items.filter(item => item.name.toLowerCase().includes(term) || String(item.id).includes(term));
  document.querySelector('#total-items').textContent = items.length.toLocaleString();
  document.querySelector('#nav-count').textContent = items.length;
  document.querySelector('#total-units').textContent = items.reduce((sum, item) => sum + item.quantity, 0).toLocaleString();
  document.querySelector('#inventory-value').textContent = formatMoney(items.reduce((sum, item) => sum + item.quantity * Number(item.price), 0));
  document.querySelector('#low-stock').textContent = items.filter(item => item.quantity <= 5).length.toLocaleString();
  document.querySelector('#table-summary').textContent = `Showing ${shown.length} of ${items.length} item${items.length === 1 ? '' : 's'}`;
  document.querySelector('#select-all').checked = false;
  if (!shown.length) {
    body.innerHTML = `<tr><td colspan="7" class="empty-cell">${term ? 'No items match your search.' : 'Your inventory is empty. Add an item to get started.'}</td></tr>`;
    return;
  }
  body.innerHTML = shown.map((item, index) => {
    const stockClass = item.quantity === 0 ? 'out' : item.quantity <= 5 ? 'low' : '';
    const icon = ['▣', '◇', '▤', '◈'][index % 4];
    return `<tr data-id="${item.id}">
      <td><input class="row-check" type="checkbox" aria-label="Select ${escapeHtml(item.name)}"></td>
      <td><div class="item-info"><span class="item-thumb color-${index % 4}">${icon}</span><div><div class="item-name">${escapeHtml(item.name)}</div><div class="item-sub">Inventory item</div></div></div></td>
      <td class="id-cell">#${String(item.id).padStart(4, '0')}</td>
      <td><span class="quantity-badge"><i class="stock-dot ${stockClass}"></i><input class="quantity-input" type="number" min="0" step="1" value="${item.quantity}" aria-label="Quantity for ${escapeHtml(item.name)}"></span></td>
      <td class="price-cell">${formatMoney(item.price)}</td><td class="date-cell">${formatDate(item.updatedAt)}</td>
      <td><div class="row-actions"><button class="save-qty" type="button" title="Save quantity">Save</button><button class="delete-item" type="button" title="Delete item" aria-label="Delete ${escapeHtml(item.name)}">⌫</button></div></td>
    </tr>`;
  }).join('');
}

async function loadItems() {
  body.innerHTML = '<tr><td colspan="7" class="loading-cell"><span class="spinner"></span>Loading inventory...</td></tr>';
  try { items = await api('/api/items'); render(); }
  catch (error) { body.innerHTML = '<tr><td colspan="7" class="empty-cell">Could not load inventory.</td></tr>'; showFeedback(error.message, true); }
}

document.querySelector('#open-add').addEventListener('click', () => dialog.showModal());
document.querySelector('#close-dialog').addEventListener('click', () => dialog.close());
document.querySelector('#cancel-dialog').addEventListener('click', () => dialog.close());
dialog.addEventListener('click', event => { if (event.target === dialog) dialog.close(); });
document.querySelector('#item-form').addEventListener('submit', async event => {
  event.preventDefault();
  const form = new FormData(event.currentTarget);
  const button = event.currentTarget.querySelector('[type="submit"]');
  button.disabled = true;
  try {
    await api('/api/items', { method: 'POST', body: JSON.stringify({ name: form.get('name').trim(), quantity: Number(form.get('quantity')), price: Number(form.get('price')) }) });
    event.currentTarget.reset(); event.currentTarget.elements.quantity.value = '0'; event.currentTarget.elements.price.value = '0.00';
    dialog.close(); showFeedback('Item added successfully.'); await loadItems();
  } catch (error) { showFeedback(error.message, true); }
  finally { button.disabled = false; }
});
body.addEventListener('click', async event => {
  const row = event.target.closest('tr[data-id]');
  if (!row) return;
  const id = row.dataset.id;
  if (event.target.closest('.save-qty')) {
    const quantity = Number(row.querySelector('.quantity-input').value);
    if (!Number.isInteger(quantity) || quantity < 0) { showFeedback('Quantity must be a whole number of 0 or more.', true); return; }
    try { await api(`/api/items/${id}/quantity`, { method: 'PATCH', body: JSON.stringify({ quantity }) }); showFeedback('Quantity updated.'); await loadItems(); }
    catch (error) { showFeedback(error.message, true); }
  }
  if (event.target.closest('.delete-item')) {
    const item = items.find(entry => String(entry.id) === id);
    if (!window.confirm(`Delete “${item?.name || 'this item'}” from inventory?`)) return;
    try { await api(`/api/items/${id}`, { method: 'DELETE' }); showFeedback('Item deleted.'); await loadItems(); }
    catch (error) { showFeedback(error.message, true); }
  }
});
document.querySelector('#search').addEventListener('input', render);
document.querySelector('#refresh').addEventListener('click', loadItems);
document.querySelector('#select-all').addEventListener('change', event => document.querySelectorAll('.row-check').forEach(box => { box.checked = event.target.checked; }));
document.querySelector('#filter-button').addEventListener('click', () => showFeedback('Use search to find items by name or ID.'));
document.addEventListener('keydown', event => { if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') { event.preventDefault(); document.querySelector('#search').focus(); } });
loadItems();
