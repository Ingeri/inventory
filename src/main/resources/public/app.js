const $ = selector => document.querySelector(selector);
const itemBody = $('#items-body');
const notice = $('#notice');
const dialog = $('#item-dialog');
const itemForm = $('#item-form');
const state = { items: [], categories: [], suppliers: [], movements: [], editingId: null };
let noticeTimer;

function message(text, error = false) {
  notice.textContent = text;
  notice.classList.toggle('error', error);
  clearTimeout(noticeTimer);
  if (text) noticeTimer = setTimeout(() => { notice.textContent = ''; notice.classList.remove('error'); }, 5000);
}
async function api(url, options = {}) {
  const response = await fetch(url, { ...options, headers: { 'Content-Type': 'application/json', ...(options.headers || {}) } });
  const contentType = response.headers.get('content-type') || '';
  const result = contentType.includes('application/json') ? await response.json() : null;
  if (!response.ok) throw new Error(result?.error || `Request failed (${response.status})`);
  return result;
}
function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char]);
}
function money(value) { return new Intl.NumberFormat(undefined, { style: 'currency', currency: 'USD' }).format(Number(value || 0)); }
function date(value, includeTime = false) {
  if (!value) return '—';
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return '—';
  return new Intl.DateTimeFormat(undefined, includeTime ? { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' } : { month: 'short', day: 'numeric', year: 'numeric' }).format(parsed);
}
function nullableId(value) { return value ? Number(value) : null; }

function renderItems() {
  const query = $('#search').value.trim().toLowerCase();
  const list = state.items.filter(item => `${item.name} ${item.sku} ${item.categoryName || ''} ${item.supplierName || ''}`.toLowerCase().includes(query));
  const low = state.items.filter(item => item.quantity <= item.reorderLevel);
  $('#product-count').textContent = state.items.length.toLocaleString();
  $('#unit-count').textContent = state.items.reduce((sum, item) => sum + item.quantity, 0).toLocaleString();
  $('#stock-value').textContent = money(state.items.reduce((sum, item) => sum + item.quantity * Number(item.price), 0));
  $('#low-count').textContent = low.length.toLocaleString();
  $('#items-total').textContent = `${list.length} of ${state.items.length} item${state.items.length === 1 ? '' : 's'}`;
  if (!list.length) {
    itemBody.innerHTML = `<tr><td class="empty" colspan="8">${query ? 'No inventory items match your search.' : 'No items yet. Add a product to begin managing stock.'}</td></tr>`;
  } else {
    itemBody.innerHTML = list.map((item, index) => {
      const stockStatus = item.quantity === 0 ? 'out' : item.quantity <= item.reorderLevel ? 'low' : '';
      const category = item.categoryName ? `<span class="tag">${escapeHtml(item.categoryName)}</span>` : '<span class="sku">—</span>';
      const supplier = item.supplierName ? `<span class="tag">${escapeHtml(item.supplierName)}</span>` : '<span class="sku">—</span>';
      return `<tr>
        <td><div class="product"><span class="product-icon">${['▣', '◇', '▤', '◈'][index % 4]}</span><div><div class="product-name">${escapeHtml(item.name)}</div><div class="product-sub">${item.quantity <= item.reorderLevel ? '<span class="tag low-label">Low stock</span>' : 'Active item'}</div></div></div></td>
        <td class="sku">${escapeHtml(item.sku)}</td><td>${category}</td><td>${supplier}</td>
        <td><span class="stock ${stockStatus}"><i></i><span class="quantity">${Number(item.quantity).toLocaleString()}</span></span><span class="sku"> / ${Number(item.reorderLevel)} min</span></td>
        <td class="price">${money(item.price)}</td><td class="date">${date(item.updatedAt)}</td>
        <td><div class="row-actions"><button type="button" data-edit="${item.id}" aria-label="Edit ${escapeHtml(item.name)}">Edit</button><button type="button" class="delete" data-delete="${item.id}" aria-label="Delete ${escapeHtml(item.name)}">Delete</button></div></td>
      </tr>`;
    }).join('');
  }
  renderMovementItemOptions();
}
function renderDirectory() {
  $('#category-list').innerHTML = state.categories.length ? state.categories.map(category => `<span class="directory-chip">${escapeHtml(category.name)}${category.description ? `<small>· ${escapeHtml(category.description)}</small>` : ''}</span>`).join('') : '<span class="sku">No categories available.</span>';
  $('#supplier-list').innerHTML = state.suppliers.length ? state.suppliers.map(supplier => `<span class="directory-chip">${escapeHtml(supplier.name)}${supplier.contactEmail ? `<small>· ${escapeHtml(supplier.contactEmail)}</small>` : ''}</span>`).join('') : '<span class="sku">No suppliers available.</span>';
  fillOptions($('#item-category'), state.categories, 'No category', $('#item-category').value);
  fillOptions($('#item-supplier'), state.suppliers, 'No supplier', $('#item-supplier').value);
}
function fillOptions(select, records, emptyLabel, selected = '') {
  select.innerHTML = `<option value="">${emptyLabel}</option>` + records.map(record => `<option value="${record.id}">${escapeHtml(record.name)}</option>`).join('');
  select.value = selected;
}
function renderMovementItemOptions() {
  const selected = $('#movement-item').value;
  fillOptions($('#movement-item'), state.items, 'Select an item', selected);
}
function renderHistory() {
  const history = $('#history-list');
  if (!state.movements.length) {
    history.innerHTML = '<div class="empty-history">No movements recorded yet. Adding opening stock or recording a movement will appear here.</div>';
    return;
  }
  history.innerHTML = state.movements.map(movement => {
    const incoming = movement.movementType === 'IN';
    return `<div class="history-row"><span class="movement-icon ${incoming ? 'in' : 'out'}">${incoming ? '↓' : '↑'}</span><div class="history-main"><div class="history-name">${escapeHtml(movement.itemName)} <span class="sku">· ${escapeHtml(movement.itemSku)}</span></div><div class="history-meta">${incoming ? 'Stock received' : 'Stock issued'}${movement.note ? ` · ${escapeHtml(movement.note)}` : ''} · ${date(movement.createdAt, true)}</div></div><span class="history-amount ${incoming ? 'in' : 'out'}">${incoming ? '+' : '−'}${Number(movement.quantityChange).toLocaleString()}</span></div>`;
  }).join('');
}

async function loadAll() {
  itemBody.innerHTML = '<tr><td class="empty" colspan="8">Loading inventory…</td></tr>';
  try {
    const [items, categories, suppliers, movements] = await Promise.all([
      api('/api/items'), api('/api/categories'), api('/api/suppliers'), api('/api/movements?limit=50')
    ]);
    state.items = items; state.categories = categories; state.suppliers = suppliers; state.movements = movements;
    renderDirectory(); renderItems(); renderHistory();
  } catch (error) {
    itemBody.innerHTML = '<tr><td class="empty" colspan="8">Inventory data could not be loaded.</td></tr>';
    message(error.message, true);
  }
}
async function refreshItemsAndMovements() {
  const [items, movements] = await Promise.all([api('/api/items'), api('/api/movements?limit=50')]);
  state.items = items; state.movements = movements; renderItems(); renderHistory();
}
function openCreateItem() {
  state.editingId = null;
  itemForm.reset();
  itemForm.elements.reorderLevel.value = '5'; itemForm.elements.price.value = '0.00'; itemForm.elements.quantity.value = '0';
  $('#item-dialog-title').textContent = 'Add item'; $('#save-item').textContent = 'Add item';
  $('#opening-quantity-label').hidden = false;
  itemForm.elements.quantity.disabled = false;
  renderDirectory();
  dialog.showModal();
}
function openEditItem(item) {
  state.editingId = item.id;
  itemForm.elements.sku.value = item.sku; itemForm.elements.name.value = item.name;
  itemForm.elements.categoryId.value = item.categoryId ?? ''; itemForm.elements.supplierId.value = item.supplierId ?? '';
  itemForm.elements.reorderLevel.value = item.reorderLevel; itemForm.elements.price.value = item.price;
  $('#item-dialog-title').textContent = 'Edit item'; $('#save-item').textContent = 'Save changes';
  $('#opening-quantity-label').hidden = true;
  itemForm.elements.quantity.disabled = true;
  dialog.showModal();
}

$('#today').textContent = new Intl.DateTimeFormat(undefined, { weekday: 'short', month: 'short', day: 'numeric' }).format(new Date());
$('#new-item').addEventListener('click', openCreateItem);
$('#close-item').addEventListener('click', () => dialog.close());
$('#cancel-item').addEventListener('click', () => dialog.close());
dialog.addEventListener('click', event => { if (event.target === dialog) dialog.close(); });
$('#search').addEventListener('input', renderItems);
$('#reload').addEventListener('click', loadAll);
$('#reload-movements').addEventListener('click', async () => { try { state.movements = await api('/api/movements?limit=50'); renderHistory(); } catch (error) { message(error.message, true); } });

itemForm.addEventListener('submit', async event => {
  event.preventDefault();
  const data = new FormData(itemForm);
  const editing = state.editingId !== null;
  const payload = {
    sku: data.get('sku').trim(), name: data.get('name').trim(), categoryId: nullableId(data.get('categoryId')),
    supplierId: nullableId(data.get('supplierId')), reorderLevel: Number(data.get('reorderLevel')), price: Number(data.get('price'))
  };
  if (!editing) payload.quantity = Number(data.get('quantity'));
  const button = $('#save-item'); button.disabled = true;
  try {
    await api(editing ? `/api/items/${state.editingId}` : '/api/items', { method: editing ? 'PUT' : 'POST', body: JSON.stringify(payload) });
    dialog.close(); message(editing ? 'Item details updated.' : 'Item added successfully.'); await loadAll();
  } catch (error) { message(error.message, true); }
  finally { button.disabled = false; }
});

itemBody.addEventListener('click', async event => {
  const editButton = event.target.closest('[data-edit]');
  const deleteButton = event.target.closest('[data-delete]');
  if (editButton) {
    const item = state.items.find(record => record.id === Number(editButton.dataset.edit));
    if (item) openEditItem(item);
  }
  if (deleteButton) {
    const id = Number(deleteButton.dataset.delete);
    const item = state.items.find(record => record.id === id);
    if (!item || !window.confirm(`Delete ${item.name} and its movement history?`)) return;
    try { await api(`/api/items/${id}`, { method: 'DELETE' }); message('Item and its movement history deleted.'); await loadAll(); }
    catch (error) { message(error.message, true); }
  }
});

$('#movement-form').addEventListener('submit', async event => {
  event.preventDefault();
  const data = new FormData(event.currentTarget);
  const button = event.currentTarget.querySelector('[type="submit"]'); button.disabled = true;
  try {
    await api('/api/movements', { method: 'POST', body: JSON.stringify({ itemId: Number(data.get('itemId')), movementType: data.get('movementType'), quantityChange: Number(data.get('quantityChange')), note: data.get('note').trim() || null }) });
    event.currentTarget.elements.quantityChange.value = ''; event.currentTarget.elements.note.value = '';
    message('Stock movement recorded and inventory updated.'); await refreshItemsAndMovements();
  } catch (error) { message(error.message, true); }
  finally { button.disabled = false; }
});

$('#category-form').addEventListener('submit', async event => {
  event.preventDefault();
  const data = new FormData(event.currentTarget);
  try {
    await api('/api/categories', { method: 'POST', body: JSON.stringify({ name: data.get('name').trim(), description: data.get('description').trim() || null }) });
    event.currentTarget.reset(); state.categories = await api('/api/categories'); renderDirectory(); message('Category added.');
  } catch (error) { message(error.message, true); }
});
$('#supplier-form').addEventListener('submit', async event => {
  event.preventDefault();
  const data = new FormData(event.currentTarget);
  try {
    await api('/api/suppliers', { method: 'POST', body: JSON.stringify({ name: data.get('name').trim(), contactEmail: data.get('contactEmail').trim() || null, phone: data.get('phone').trim() || null }) });
    event.currentTarget.reset(); state.suppliers = await api('/api/suppliers'); renderDirectory(); message('Supplier added.');
  } catch (error) { message(error.message, true); }
});

loadAll();
