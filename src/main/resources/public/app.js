const $=s=>document.querySelector(s), $$=s=>[...document.querySelectorAll(s)];
const state={user:null,items:[],categories:[],suppliers:[],movements:[],cashiers:[],cashierReport:[],cashierActivity:[],businessOverview:null,businesses:[],businessAdmins:[],logins:[],activity:[],editingItem:null};
let noticeTimer,portalRefreshTimer;
const tableUi=new Map();

async function api(url,options={}){
  const response=await fetch(url,{...options,credentials:'same-origin',headers:{'Content-Type':'application/json',...(options.headers||{})}});
  const type=response.headers.get('content-type')||'';const result=type.includes('application/json')?await response.json():null;
  if(!response.ok){const error=new Error(result?.error||`Request failed (${response.status})`);error.status=response.status;throw error;}return result;
}
function esc(value){return String(value??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
function setText(selector,value){const element=$(selector);if(!element){console.error(`Missing page element: ${selector}`);return false;}element.textContent=value;return true;}
function date(value,time=false){if(!value)return'—';const d=new Date(value);if(Number.isNaN(d.getTime()))return'—';return new Intl.DateTimeFormat(undefined,time?{month:'short',day:'numeric',hour:'numeric',minute:'2-digit'}:{month:'short',day:'numeric',year:'numeric'}).format(d);}
function money(value){return new Intl.NumberFormat(undefined,{style:'currency',currency:'USD'}).format(Number(value||0));}
function tell(text,error=false){const box=$('#notice');if(box){box.textContent=text;box.classList.toggle('error',error);}else console.error('Missing page element: #notice');if(text)showToast(text,error);clearTimeout(noticeTimer);if(text&&box)noticeTimer=setTimeout(()=>{box.textContent='';box.classList.remove('error');},5000);}
function showToast(text,error=false){const toast=document.createElement('div');toast.className=`toast ${error?'toast-error':'toast-success'}`;toast.setAttribute('role',error?'alert':'status');toast.textContent=text;const dialog=document.querySelector('dialog[open]');if(dialog){const form=dialog.querySelector('form'),message=form?.querySelector('.message');if(message)message.before(toast);else form?.append(toast);toast.scrollIntoView({block:'nearest'});}else{let region=$('#toast-region');if(!region){region=document.createElement('div');region.id='toast-region';region.className='toast-region';region.setAttribute('aria-live','polite');region.setAttribute('aria-atomic','false');document.body.append(region);}region.append(toast);}setTimeout(()=>toast.remove(),5000);}
function statusBadge(active){return `<span class="status ${active?'on':'off'}">${active?'Active':'Inactive'}</span>`;}
function emptyRow(colspan,text='Nothing to show yet.'){return `<tr><td class="empty" colspan="${colspan}">${esc(text)}</td></tr>`;}
function setupTable(bodyId,search=true){
  const body=$(`#${bodyId}`),wrap=body?.closest('.table-wrap'),panel=body?.closest('.panel');if(!body||!wrap||!panel)return;
  let ui=tableUi.get(bodyId);if(!ui){ui={page:1,size:15,query:''};tableUi.set(bodyId,ui);}
  let tools=panel.querySelector(`.table-tools[data-for="${bodyId}"]`);
  if(search&&!tools){tools=document.createElement('div');tools.className='table-tools';tools.dataset.for=bodyId;tools.innerHTML=`<label class="table-search"><span>⌕</span><input type="search" aria-label="Search table" placeholder="Search rows"></label>`;wrap.before(tools);const input=tools.querySelector('input');input.value=ui.query;input.addEventListener('input',()=>{ui.query=input.value.toLowerCase().trim();ui.page=1;draw();});}
  let pager=panel.querySelector(`.table-pagination[data-for="${bodyId}"]`);
  if(!pager){pager=document.createElement('div');pager.className='table-pagination';pager.dataset.for=bodyId;wrap.after(pager);}
  const draw=()=>{
    const rows=[...body.querySelectorAll('tr')],matching=rows.filter(row=>!ui.query||row.textContent.toLowerCase().includes(ui.query));
    const pages=Math.max(1,Math.ceil(matching.length/ui.size));ui.page=Math.min(ui.page,pages);const start=(ui.page-1)*ui.size;
    rows.forEach(row=>row.hidden=true);matching.slice(start,start+ui.size).forEach(row=>row.hidden=false);
    const from=matching.length?start+1:0,to=Math.min(start+ui.size,matching.length);
    pager.innerHTML=`<span class="page-count">${from}–${to} of ${matching.length}</span><label class="page-size-label">Rows <select aria-label="Rows per page"><option value="10">10</option><option value="15">15</option><option value="25">25</option></select></label><div class="page-buttons"><button type="button" data-page-prev aria-label="Previous page" ${ui.page<=1?'disabled':''}>‹</button><span>Page ${ui.page} / ${pages}</span><button type="button" data-page-next aria-label="Next page" ${ui.page>=pages?'disabled':''}>›</button></div>`;
    const size=pager.querySelector('select');size.value=String(ui.size);size.addEventListener('change',()=>{ui.size=Number(size.value);ui.page=1;draw();});
    pager.querySelector('[data-page-prev]').addEventListener('click',()=>{ui.page--;draw();});pager.querySelector('[data-page-next]').addEventListener('click',()=>{ui.page++;draw();});
  };
  draw();
}
document.addEventListener('click',event=>{
  const header=event.target.closest('th');if(!header)return;const table=header.closest('table'),body=table?.tBodies[0];if(!body||!header.textContent.trim())return;
  const index=[...header.parentElement.children].indexOf(header),direction=header.dataset.sortDirection==='asc'?'desc':'asc';
  [...header.parentElement.children].forEach(cell=>{if(cell!==header){delete cell.dataset.sortDirection;cell.removeAttribute('aria-sort');}});header.dataset.sortDirection=direction;header.setAttribute('aria-sort',direction==='asc'?'ascending':'descending');
  const rows=[...body.rows];rows.sort((a,b)=>{const left=a.cells[index]?.textContent.trim()||'',right=b.cells[index]?.textContent.trim()||'';const ln=Number(left.replace(/[^\d.-]/g,'')),rn=Number(right.replace(/[^\d.-]/g,''));let result=Number.isFinite(ln)&&Number.isFinite(rn)&&left!==''&&right!==''?ln-rn:left.localeCompare(right,undefined,{numeric:true,sensitivity:'base'});return direction==='asc'?result:-result;});rows.forEach(row=>body.append(row));if(body.id)setupTable(body.id,body.id!=='items-body');
});
function confirmAction(title,message,confirmLabel='Continue'){
  return new Promise(resolve=>{const dialog=$('#confirm-dialog'),form=$('#confirm-form');if(!dialog||!form){console.error('Confirmation dialog markup is missing.');resolve(false);return;}setText('#confirm-title',title);setText('#confirm-copy',message);setText('#confirm-submit',confirmLabel);const done=value=>{dialog.close();resolve(value);};form.onsubmit=e=>{e.preventDefault();done(true);};$('#confirm-cancel').onclick=()=>done(false);dialog.oncancel=e=>{e.preventDefault();done(false);};dialog.showModal();});
}
async function requestPassword(title){
  const dialog=$('#password-dialog'),form=$('#password-form');if(!dialog||!form){tell('Password reset dialog is unavailable.',true);return null;}setText('#password-title',title);form.reset();setText('#password-message','');dialog.showModal();return new Promise(resolve=>{const done=value=>{dialog.close();resolve(value);};form.onsubmit=e=>{e.preventDefault();const value=form.elements.password.value;if(value.length<12){setText('#password-message','Use at least 12 characters.');return;}done(value);};$('#password-cancel').onclick=()=>done(null);dialog.oncancel=e=>{e.preventDefault();done(null);};});
}

function organizePortalPages(){
  const createPage=(view,id,title,elements)=>{const page=document.createElement('section');page.id=id;page.className=`portal-page portal-page-${id}`;page.dataset.title=title;page.hidden=true;elements.filter(Boolean).forEach(el=>page.append(el));return page;};
  const addTabs=(page,group,tabs,panels)=>{const bar=document.createElement('div');bar.className='page-tabs';bar.setAttribute('role','tablist');bar.dataset.group=group;tabs.forEach((tab,index)=>{const button=document.createElement('button');button.type='button';button.className=`page-tab ${index===0?'active':''}`;button.setAttribute('role','tab');button.setAttribute('aria-selected',String(index===0));button.textContent=tab.label;button.dataset.value=tab.value;bar.append(button);const panel=panels[index];panel.dataset.tabPanel=group;panel.dataset.tabValue=tab.value;panel.hidden=index!==0;});bar.addEventListener('click',event=>{const button=event.target.closest('[data-value]');if(!button)return;panels.forEach(panel=>panel.hidden=panel.dataset.tabValue!==button.dataset.value);bar.querySelectorAll('.page-tab').forEach(tab=>{const selected=tab===button;tab.classList.toggle('active',selected);tab.setAttribute('aria-selected',String(selected));});});page.prepend(bar);};
  const site=$('#site-view'),business=$('#business-view');
  if(!site.dataset.organized){
    const welcome=site.querySelector(':scope > .welcome'),summary=site.querySelector(':scope > .summary-grid'),overview=site.querySelector(':scope > .overview-grid');
    const businesses=$('#businesses-body').closest('.panel'),admins=$('#business-admins-body').closest('.panel'),logins=$('#site-logins-body').closest('.panel'),activity=$('#site-activity-body').closest('.panel');
    site.replaceChildren(createPage(site,'site-overview','Overview',[welcome,summary,overview]),createPage(site,'site-businesses','Businesses',[businesses,admins]),createPage(site,'site-logins','Login history',[logins]),createPage(site,'site-activities','Business activities',[activity]));addTabs($('#site-businesses'),'site-businesses',[{label:'Businesses',value:'businesses'},{label:'Business administrators',value:'admins'}],[businesses,admins]);site.dataset.organized='true';
  }
  if(!business.dataset.organized){
    const welcome=business.querySelector(':scope > .welcome'),cashierSummary=business.querySelector(':scope > #cashier-overview'),summary=business.querySelector(':scope > .summary-grid'),overview=business.querySelector(':scope > .overview-grid');
    const inventory=$('#items-body').closest('.panel'),movement=$('#movement-form').closest('.work-grid'),catalog=$('#directory'),team=$('#team-panel'),report=$('#cashier-report-panel'),audit=$('#audit-panel'),personal=$('#cashier-activity-panel');
    business.replaceChildren(createPage(business,'business-overview','Overview',[welcome,cashierSummary,summary,overview,personal]),createPage(business,'business-inventory','Items',[inventory]),createPage(business,'business-movements','Stock operations',[movement]),createPage(business,'business-catalog','Catalog',[catalog]),createPage(business,'business-team','Team & reports',[team,report]),createPage(business,'business-audit','Audit & login history',[audit]));
    addTabs($('#business-team'),'business-team',[{label:'Cashiers',value:'cashiers'},{label:'Cashier report',value:'report'}],[team,report]);
    const auditPanels=[...audit.querySelectorAll(':scope > .panel')];addTabs($('#business-audit'),'business-audit',[{label:'Login history',value:'logins'},{label:'Activity audit',value:'activity'}],auditPanels);
    business.dataset.organized='true';
  }
}
function activatePortalPage(pageId){
  const view=state.user.role==='SITE_ADMIN'?$('#site-view'):$('#business-view');
  const page=[...view.querySelectorAll(':scope > .portal-page')].find(el=>el.id===pageId)||view.querySelector(':scope > .portal-page');
  view.querySelectorAll(':scope > .portal-page').forEach(el=>el.hidden=el!==page);
  $$('#navigation [data-target]').forEach(button=>button.classList.toggle('active',button.dataset.target===page.id));
  setText('#crumb-title',page.dataset.title);history.replaceState(null,'',`${location.pathname}#${page.id}`);
}
document.addEventListener('click',event=>{const button=event.target.closest('[data-go-page]');if(button)activatePortalPage(button.dataset.goPage);});

function showDashboard(user){
  organizePortalPages();
  state.user=user;$('#landing').hidden=true;$('#dashboard').hidden=false;
  const roleLabel={SITE_ADMIN:'Site administrator',BUSINESS_ADMIN:'Business administrator',CASHIER:'Cashier / stock manager'}[user.role];
  setText('#profile-name',user.fullName);setText('#profile-role',roleLabel);
  setText('#workspace-name',user.role==='SITE_ADMIN'?'Platform admin':user.businessName);
  setText('#workspace-role',roleLabel);setText('#business-title',user.businessName||'Inventory workspace');
  setText('#business-subtitle',user.role==='CASHIER'?'View stock and record incoming or outgoing inventory.':'Manage your products, team, and stock operations.');
  if(user.role==='CASHIER'){setText('#workspace-overview-heading','Your stock operations');setText('#workspace-overview-copy','Check current stock, watch low-stock alerts, and record incoming or outgoing inventory with clear notes.');}
  setText('#cashier-prefix',`${user.businessSlug}@cashiername`);
  renderNavigation();
  $('#site-view').hidden=user.role!=='SITE_ADMIN';$('#business-view').hidden=user.role==='SITE_ADMIN';
  $$('.admin-only').forEach(el=>el.hidden=user.role!=='BUSINESS_ADMIN');
  $$('.cashier-only').forEach(el=>el.hidden=user.role!=='CASHIER');
  $('#audit-panel').hidden=user.role!=='BUSINESS_ADMIN';
  if(portalRefreshTimer)clearInterval(portalRefreshTimer);
  if(user.role==='SITE_ADMIN')loadSite();else loadBusiness();
  portalRefreshTimer=setInterval(()=>{if(!document.hidden)refreshPortal(true);},12000);
  const defaultPage=user.role==='SITE_ADMIN'?'site-overview':'business-overview';
  activatePortalPage(location.hash.slice(1)||defaultPage);
}
function renderNavigation(){
  const links=state.user.role==='SITE_ADMIN'?[['site-overview','▦','Overview'],['site-businesses','◫','Businesses'],['site-logins','◷','Login history'],['site-activities','≡','Activities']]:state.user.role==='BUSINESS_ADMIN'?[['business-overview','▦','Overview'],['business-inventory','▤','Items'],['business-movements','↕','Stock operations'],['business-catalog','◫','Catalog'],['business-team','♙','Team & reports'],['business-audit','◷','Audit & logins']]:[['business-overview','▦','Overview'],['business-inventory','▤','Items'],['business-movements','↕','Stock operations']];
  $('#navigation').innerHTML=links.map((l,i)=>`<button class="nav-link ${i===0?'active':''}" data-target="${l[0]}"><span>${l[1]}</span>${l[2]}</button>`).join('');
  $$('#navigation [data-target]').forEach(button=>button.addEventListener('click',()=>activatePortalPage(button.dataset.target)));
}
async function refreshPortal(silent=false){try{if(state.user?.role==='SITE_ADMIN')await loadSite(silent);else if(state.user)await loadBusiness(silent);}catch(error){if(!silent)tell(error.message,true);}}
document.addEventListener('visibilitychange',()=>{if(!document.hidden&&state.user)refreshPortal(true);});

async function trySession(){try{const user=await api('/api/auth/me');const portal=user.role==='SITE_ADMIN'?'/inventory/admin':user.role==='BUSINESS_ADMIN'?'/inventory/business':'/inventory/cashier';if(location.pathname!==portal){location.replace(portal);return;}showDashboard(user);}catch(error){$('#dashboard').hidden=true;$('#landing').hidden=false;if(error.status!==401&&error.status!==403)showToast('Could not connect to the inventory service. Please try again.',true);if(/^\/inventory\/(admin|business|cashier)\/?$/.test(location.pathname))location.replace('/inventory/');}}
$('#logout').addEventListener('click',async()=>{try{await api('/api/auth/logout',{method:'POST'});showToast('You have signed out.');}catch(error){showToast(error.message,true);}finally{state.user=null;if(portalRefreshTimer)clearInterval(portalRefreshTimer);$('#dashboard').hidden=true;$('#landing').hidden=false;window.scrollTo({top:0,behavior:'smooth'});}});

async function loadSite(silent=false){try{
  const [overview,businesses,logins,activity]=await Promise.all([api('/api/admin/overview'),api('/api/admin/businesses'),api('/api/admin/login-history?limit=100'),api('/api/admin/activity?limit=100')]);
  state.businesses=businesses;state.logins=logins;state.activity=activity;
  setText('#business-count',overview.businesses);setText('#active-business-count',overview.activeBusinesses);setText('#suspended-business-count',overview.suspendedBusinesses);setText('#active-user-count',overview.activeUsers);setText('#platform-cashier-count',overview.cashiers);setText('#platform-item-count',overview.items);setText('#overview-active-businesses',overview.activeBusinesses);setText('#overview-suspended-businesses',overview.suspendedBusinesses);setText('#overview-active-users',overview.activeUsers);fillSiteFilters();
  renderBusinesses();renderSiteLogins();renderSiteActivity();renderBusinessAdminOptions();await loadBusinessAdmins(silent);
}catch(error){if(!silent)tell(error.message,true);}}
function renderBusinesses(){
  $('#businesses-body').innerHTML=state.businesses.length?state.businesses.map(b=>`<tr><td><b>${esc(b.name)}</b></td><td>${esc(b.slug)}@cashier</td><td>${statusBadge(b.is_active)}</td><td>${date(b.created_at)}</td><td><button class="button secondary" data-business-status="${b.id}" data-active="${!b.is_active}">${b.is_active?'Suspend':'Activate'}</button></td></tr>`).join(''):emptyRow(5);
  $$('[data-business-status]').forEach(button=>button.addEventListener('click',async()=>{const activate=button.dataset.active==='true';if(!await confirmAction(`${activate?'Activate':'Suspend'} business`,`${activate?'Restore access for':'Suspend access to'} this business workspace?`,activate?'Activate':'Suspend'))return;try{await api(`/api/admin/businesses/${button.dataset.businessStatus}/status`,{method:'PATCH',body:JSON.stringify({active:activate})});tell(`Business ${activate?'activated':'suspended'}.`);await loadSite();}catch(e){tell(e.message,true);}}));
  setupTable('businesses-body');
}
function renderBusinessAdminOptions(){const select=$('#admin-business-select');const prior=select.value;select.innerHTML=state.businesses.map(b=>`<option value="${b.id}">${esc(b.name)}${b.is_active?'':' (inactive)'}</option>`).join('');if(prior)select.value=prior;}
async function loadBusinessAdmins(silent=false){const id=$('#admin-business-select').value;if(!id){$('#business-admins-body').innerHTML=emptyRow(4,'Create a business first.');return;}try{state.businessAdmins=await api(`/api/admin/businesses/${id}/admins`);renderBusinessAdmins();}catch(e){if(!silent)tell(e.message,true);}}
function renderBusinessAdmins(){
  $('#business-admins-body').innerHTML=state.businessAdmins.length?state.businessAdmins.map(a=>`<tr><td>${esc(a.full_name)}</td><td>${esc(a.login_identifier)}</td><td>${statusBadge(a.is_active)}</td><td><div class="row-actions"><button data-admin-status="${a.id}" data-active="${!a.is_active}">${a.is_active?'Disable':'Enable'}</button><button data-admin-reset="${a.id}">Reset password</button></div></td></tr>`).join(''):emptyRow(4,'No business administrators for this business yet.');
  $$('[data-admin-status]').forEach(b=>b.addEventListener('click',async()=>{const active=b.dataset.active==='true';if(!await confirmAction(`${active?'Enable':'Disable'} administrator`,`${active?'Allow':'Remove'} this administrator's access?`,active?'Enable':'Disable'))return;try{await api(`/api/admin/businesses/${$('#admin-business-select').value}/admins/${b.dataset.adminStatus}/status`,{method:'PATCH',body:JSON.stringify({active})});tell(`Administrator ${active?'enabled':'disabled'}.`);await loadBusinessAdmins();}catch(e){tell(e.message,true);}}));
  $$('[data-admin-reset]').forEach(b=>b.addEventListener('click',async()=>{const password=await requestPassword('Reset administrator password');if(!password)return;try{await api(`/api/admin/businesses/${$('#admin-business-select').value}/admins/${b.dataset.adminReset}/reset-password`,{method:'POST',body:JSON.stringify({password})});tell('Administrator password reset.');}catch(e){tell(e.message,true);}}));
  setupTable('business-admins-body');
}
function fillSiteFilters(){
  const optionsFor=(el,values,label)=>{const prior=el.value;el.innerHTML=`<option value="all">${label}</option>`+[...new Set(values.filter(Boolean))].sort().map(v=>`<option value="${esc(v)}">${esc(v)}</option>`).join('');if([...el.options].some(o=>o.value===prior))el.value=prior;};
  optionsFor($('#site-login-role-filter'),state.logins.map(v=>v.role),'All roles');optionsFor($('#site-login-business-filter'),state.logins.map(v=>v.business_name),'All businesses');
  optionsFor($('#site-activity-business-filter'),state.activity.map(v=>v.business_name),'All businesses');optionsFor($('#site-activity-user-filter'),state.activity.map(v=>v.full_name),'All users');optionsFor($('#site-activity-action-filter'),state.activity.map(v=>v.action),'All actions');
}
function renderSiteLogins(){const result=$('#site-login-filter').value,role=$('#site-login-role-filter').value,business=$('#site-login-business-filter').value;const rows=state.logins.filter(l=>(result==='all'||String(l.success)===result)&&(role==='all'||l.role===role)&&(business==='all'||(l.business_name||'Platform')===business));$('#site-logins-body').innerHTML=rows.length?rows.map(l=>`<tr><td>${esc(l.login_identifier)}</td><td>${esc(l.role||'Unknown')}</td><td>${esc(l.business_name||'Platform')}</td><td>${statusBadge(l.success)}</td><td>${esc(l.ip_address||'—')}</td><td>${date(l.logged_in_at,true)}</td></tr>`).join(''):emptyRow(6);setupTable('site-logins-body');}
function renderSiteActivity(){const business=$('#site-activity-business-filter').value,person=$('#site-activity-user-filter').value,action=$('#site-activity-action-filter').value;const rows=state.activity.filter(a=>(business==='all'||(a.business_name||'Platform')===business)&&(person==='all'||(a.full_name||'Former user')===person)&&(action==='all'||a.action===action));$('#site-activity-body').innerHTML=rows.length?rows.map(a=>`<tr><td>${esc(a.action)}</td><td>${esc(a.business_name||'Platform')}</td><td>${esc(a.full_name||'—')}</td><td>${esc(a.details||'')}</td><td>${date(a.created_at,true)}</td></tr>`).join(''):emptyRow(5);setupTable('site-activity-body');}

async function loadBusiness(silent=false){try{
  const calls=[api('/api/items'),api('/api/categories'),api('/api/suppliers'),api('/api/movements?limit=50')];
  if(state.user.role==='BUSINESS_ADMIN')calls.push(api('/api/business/cashiers'),api('/api/business/logins?limit=100'),api('/api/business/audit?limit=100'),api('/api/business/reports/cashiers'),api('/api/business/overview'));
  if(state.user.role==='CASHIER')calls.push(api('/api/cashier/overview'),api('/api/cashier/summary'),api('/api/cashier/activity?limit=30'));
  const data=await Promise.all(calls);[state.items,state.categories,state.suppliers,state.movements]=data;
  if(state.user.role==='BUSINESS_ADMIN'){[state.cashiers,state.logins,state.activity,state.cashierReport,state.businessOverview]=data.slice(4);setText('#active-cashier-count',state.businessOverview.active_cashiers);renderCashierReport();}
  if(state.user.role==='CASHIER'){const [overview,summary,activity]=data.slice(4);state.cashierActivity=activity;setText('#cashier-today-count',overview.today_movements);setText('#cashier-low-count',overview.low_stock);setText('#cashier-in-units',summary.units_in);setText('#cashier-out-units',summary.units_out);renderCashierActivity();}
  renderItems();renderDirectory();renderMovementOptions();renderMovements();
  if(state.user.role==='BUSINESS_ADMIN'){renderCashiers();renderBusinessLogins();renderActivity();}
}catch(error){if(!silent)tell(error.message,true);}}
function renderItems(){
  const query=$('#search').value.trim().toLowerCase(),items=state.items.filter(i=>`${i.name} ${i.sku} ${i.categoryName||''} ${i.supplierName||''}`.toLowerCase().includes(query));
  setText('#product-count',state.items.length);setText('#unit-count',state.items.reduce((s,i)=>s+i.quantity,0).toLocaleString());setText('#stock-value',money(state.items.reduce((s,i)=>s+i.quantity*Number(i.price),0)));setText('#low-count',state.items.filter(i=>i.quantity<=i.reorderLevel).length);const low=state.items.filter(i=>i.quantity<=i.reorderLevel).sort((a,b)=>a.quantity-b.quantity).slice(0,5);const lowBox=$('#overview-low-stock');if(lowBox)lowBox.innerHTML=low.length?low.map(i=>`<div class="overview-list-row"><span>${esc(i.name)} <small>${esc(i.sku)}</small></span><b>${Number(i.quantity)} left</b></div>`).join(''):'<span class="overview-clear">All items are above their reorder levels.</span>';
  $('#items-body').innerHTML=items.length?items.map(i=>`<tr><td><b>${esc(i.name)}</b>${i.quantity<=i.reorderLevel?'<span class="low-tag">Low stock</span>':''}</td><td>${esc(i.sku)}</td><td>${esc(i.categoryName||'—')}</td><td>${esc(i.supplierName||'—')}</td><td>${Number(i.quantity).toLocaleString()} <small>/ ${i.reorderLevel}</small></td><td>${money(i.price)}</td><td>${date(i.updatedAt)}</td><td>${state.user.role==='BUSINESS_ADMIN'?`<div class="row-actions"><button data-edit-item="${i.id}">Edit</button><button class="danger" data-delete-item="${i.id}">Delete</button></div>`:''}</td></tr>`).join(''):emptyRow(8,query?'No matching items.':'No items in this business yet.');
  $$('[data-edit-item]').forEach(b=>b.addEventListener('click',()=>openItem(state.items.find(i=>i.id===Number(b.dataset.editItem)))));
  $$('[data-delete-item]').forEach(b=>b.addEventListener('click',async()=>{const item=state.items.find(i=>i.id===Number(b.dataset.deleteItem));if(!item||!await confirmAction('Delete inventory item',`Delete ${item.name} and its recorded stock history? This action cannot be undone.`,'Delete item'))return;try{await api(`/api/items/${item.id}`,{method:'DELETE'});tell('Item and its stock history removed.');await loadBusiness();}catch(e){tell(e.message,true);}}));setupTable('items-body',false);
}
function options(select,values,empty){const prior=select.value;select.innerHTML=`<option value="">${empty}</option>`+values.map(v=>`<option value="${v.id}">${esc(v.name)}</option>`).join('');select.value=prior;}
function renderDirectory(){
  options($('#item-category'),state.categories,'No category');options($('#item-supplier'),state.suppliers,'No supplier');
  $('#category-list').innerHTML=state.categories.map(c=>`<span class="chip">${esc(c.name)}${c.description?`<small>${esc(c.description)}</small>`:''}${state.user.role==='BUSINESS_ADMIN'?`<button title="Edit category" data-edit-category="${c.id}">Edit</button><button title="Delete category" data-delete-category="${c.id}">×</button>`:''}</span>`).join('')||'<span class="chip">No categories</span>';
  $('#supplier-list').innerHTML=state.suppliers.map(s=>`<span class="chip">${esc(s.name)}${s.contactEmail?`<small>${esc(s.contactEmail)}</small>`:''}${s.phone?`<small>${esc(s.phone)}</small>`:''}${state.user.role==='BUSINESS_ADMIN'?`<button title="Edit supplier" data-edit-supplier="${s.id}">Edit</button><button title="Delete supplier" data-delete-supplier="${s.id}">×</button>`:''}</span>`).join('')||'<span class="chip">No suppliers</span>';
  $$('[data-edit-category]').forEach(b=>b.addEventListener('click',()=>editCategory(Number(b.dataset.editCategory))));
  $$('[data-edit-supplier]').forEach(b=>b.addEventListener('click',()=>editSupplier(Number(b.dataset.editSupplier))));
  $$('[data-delete-category]').forEach(b=>b.addEventListener('click',()=>deleteDirectory('categories',b.dataset.deleteCategory)));
  $$('[data-delete-supplier]').forEach(b=>b.addEventListener('click',()=>deleteDirectory('suppliers',b.dataset.deleteSupplier)));
}
async function deleteDirectory(kind,id){if(!await confirmAction(`Delete ${kind.slice(0,-1)}`,`Delete this ${kind.slice(0,-1)}? Products linked to it will remain in the catalog.`,'Delete'))return;try{await api(`/api/${kind}/${id}`,{method:'DELETE'});tell(`${kind.slice(0,-1)} deleted.`);await loadBusiness();}catch(e){tell(e.message,true);}}
async function editCategory(id){const c=state.categories.find(v=>v.id===id);if(!c)return;const name=prompt('Category name:',c.name);if(name===null)return;const description=prompt('Description:',c.description||'');if(description===null)return;try{await api(`/api/categories/${id}`,{method:'PUT',body:JSON.stringify({name:name.trim(),description:description.trim()||null})});tell('Category updated.');await loadBusiness();}catch(e){tell(e.message,true);}}
async function editSupplier(id){const s=state.suppliers.find(v=>v.id===id);if(!s)return;const name=prompt('Supplier name:',s.name);if(name===null)return;const contactEmail=prompt('Contact email:',s.contactEmail||'');if(contactEmail===null)return;const phone=prompt('Phone:',s.phone||'');if(phone===null)return;try{await api(`/api/suppliers/${id}`,{method:'PUT',body:JSON.stringify({name:name.trim(),contactEmail:contactEmail.trim()||null,phone:phone.trim()||null})});tell('Supplier updated.');await loadBusiness();}catch(e){tell(e.message,true);}}
function renderMovementOptions(){options($('#movement-item'),state.items,'Select an item');}
function renderMovements(){
  $('#movement-history').innerHTML=state.movements.length?state.movements.map(m=>`<div class="log-row"><span class="log-symbol">${m.movementType==='IN'?'↓':'↑'}</span><div class="log-main"><b>${esc(m.itemName)} · ${esc(m.itemSku)}</b><small>${m.movementType==='IN'?'Stock received':'Stock issued'}${m.personName?' · For '+esc(m.personName):''}${m.paymentMethod?' · '+esc(m.paymentMethod.replaceAll('_',' ')):''}${m.paymentReference?' · Ref '+esc(m.paymentReference):''}${m.note?' · '+esc(m.note):''} · ${date(m.createdAt,true)}</small></div><span class="log-amount">${m.movementType==='IN'?'+':'−'}${m.quantityChange}</span></div>`).join(''):'<div class="log-row"><div class="log-main"><small>No stock movements recorded.</small></div></div>';
}
function renderCashiers(){
  $('#cashiers-body').innerHTML=state.cashiers.length?state.cashiers.map(c=>`<tr><td>${esc(c.full_name)}</td><td>${esc(c.login_identifier)}</td><td>${statusBadge(c.is_active)}</td><td><div class="row-actions"><button data-cashier-status="${c.id}" data-active="${!c.is_active}">${c.is_active?'Disable':'Enable'}</button><button data-cashier-reset="${c.id}">Reset password</button></div></td></tr>`).join(''):emptyRow(4,'No cashiers yet.');
  $$('[data-cashier-status]').forEach(b=>b.addEventListener('click',async()=>{const active=b.dataset.active==='true';if(!await confirmAction(`${active?'Enable':'Disable'} cashier`,`${active?'Allow':'Remove'} this cashier's access?`,active?'Enable':'Disable'))return;try{await api(`/api/business/cashiers/${b.dataset.cashierStatus}`,{method:'PATCH',body:JSON.stringify({active})});tell(`Cashier ${active?'enabled':'disabled'}.`);await loadBusiness();}catch(e){tell(e.message,true);}}));
  $$('[data-cashier-reset]').forEach(b=>b.addEventListener('click',async()=>{const password=await requestPassword('Reset cashier password');if(!password)return;try{await api(`/api/business/cashiers/${b.dataset.cashierReset}/reset-password`,{method:'POST',body:JSON.stringify({password})});tell('Cashier password reset.');}catch(e){tell(e.message,true);}}));setupTable('cashiers-body');
}
function renderCashierReport(){
  const rows=state.cashierReport;
  $('#cashier-report-body').innerHTML=rows.length?rows.map(r=>`<tr><td>${esc(r.full_name)}</td><td>${esc(r.login_identifier)}</td><td>${r.movements_in}</td><td>${r.movements_out}</td><td>${r.units_in}</td><td>${r.units_out}</td><td>${r.actions_performed}</td><td>${esc(r.recent_action||'—')}</td><td>${date(r.last_activity,true)}</td></tr>`).join(''):emptyRow(9,'No cashier accounts yet.');setupTable('cashier-report-body');
}
function renderCashierActivity(){const rows=state.cashierActivity;$('#cashier-activity-history').innerHTML=rows.length?rows.map(a=>`<div class="log-row"><span class="log-symbol">•</span><div class="log-main"><b>${esc(a.action)}</b><small>${esc(a.details||a.entity_type||'Activity')} · ${date(a.created_at,true)}</small></div></div>`).join(''):'<div class="log-row"><div class="log-main"><small>No personal activity recorded yet.</small></div></div>';}
function renderBusinessLogins(){const filter=$('#business-login-filter').value,rows=state.logins.filter(l=>filter==='all'||String(l.success)===filter);$('#business-logins-body').innerHTML=rows.length?rows.map(l=>`<tr><td>${esc(l.login_identifier)}</td><td>${esc(l.full_name||'—')}</td><td>${statusBadge(l.success)}</td><td>${date(l.logged_in_at,true)}</td></tr>`).join(''):emptyRow(4);setupTable('business-logins-body');}
function renderActivity(){const filter=$('#activity-filter').value,rows=state.activity.filter(a=>filter==='all'||a.action===filter);$('#activity-history').innerHTML=rows.length?rows.map(a=>`<div class="log-row"><span class="log-symbol">•</span><div class="log-main"><b>${esc(a.action)} · ${esc(a.full_name||'Former user')}</b><small>${esc(a.details||'')} · ${date(a.created_at,true)}</small></div></div>`).join(''):'<div class="log-row"><div class="log-main"><small>No matching activity.</small></div></div>';}

$('#business-form').addEventListener('submit',async e=>{e.preventDefault();const form=e.currentTarget,d=new FormData(form);try{await api('/api/admin/businesses',{method:'POST',body:JSON.stringify({name:d.get('name').trim(),slug:d.get('slug').trim().toLowerCase()})});form.reset();tell('Business created.');await loadSite();}catch(error){tell(error.message,true);}});
$('#admin-business-select').addEventListener('change',()=>loadBusinessAdmins());
$('#business-admin-form').addEventListener('submit',async e=>{e.preventDefault();const form=e.currentTarget,id=$('#admin-business-select').value;if(!id){tell('Create or select a business first.',true);return;}const d=new FormData(form);try{const result=await api(`/api/admin/businesses/${id}/admins`,{method:'POST',body:JSON.stringify({fullName:d.get('fullName').trim(),username:d.get('username').trim(),loginIdentifier:d.get('username').trim(),password:d.get('password')})});form.reset();tell(`Business administrator created: ${result.login_identifier}`);await loadBusinessAdmins();}catch(error){tell(error.message,true);}});
$('#site-login-filter').addEventListener('change',renderSiteLogins);$('#site-login-role-filter').addEventListener('change',renderSiteLogins);$('#site-login-business-filter').addEventListener('change',renderSiteLogins);$('#site-activity-business-filter').addEventListener('change',renderSiteActivity);$('#site-activity-user-filter').addEventListener('change',renderSiteActivity);$('#site-activity-action-filter').addEventListener('change',renderSiteActivity);$('#business-login-filter').addEventListener('change',renderBusinessLogins);$('#activity-filter').addEventListener('change',renderActivity);
$('#cashier-report-csv').addEventListener('click',()=>{const cols=['Cashier','Login','Stock in movements','Stock out movements','Units in','Units out','Actions performed','Recent action','Last stock movement'];const rows=state.cashierReport.map(r=>[r.full_name,r.login_identifier,r.movements_in,r.movements_out,r.units_in,r.units_out,r.actions_performed,r.recent_action||'',r.last_activity||'']);const csv=[cols,...rows].map(row=>row.map(v=>`"${String(v??'').replaceAll('"','""')}"`).join(',')).join('\r\n');const link=document.createElement('a');link.href=URL.createObjectURL(new Blob([csv],{type:'text/csv;charset=utf-8'}));link.download='cashier-stock-report.csv';link.click();URL.revokeObjectURL(link.href);tell('Cashier report downloaded.');});
$('#cashier-report-print').addEventListener('click',()=>{document.body.classList.add('print-cashier-report');tell('Opening the printable cashier report.');window.print();setTimeout(()=>document.body.classList.remove('print-cashier-report'),500);});

$('#new-item').addEventListener('click',()=>openItem(null));$('#close-item').addEventListener('click',()=>$('#item-dialog').close());$('#cancel-item').addEventListener('click',()=>$('#item-dialog').close());
function openItem(item){state.editingItem=item||null;const form=$('#item-form');if(!form){tell('Item form is unavailable.',true);return;}form.reset();options($('#item-category'),state.categories,'No category');options($('#item-supplier'),state.suppliers,'No supplier');setText('#item-title',item?'Edit item':'Add item');$('#opening-stock-field').hidden=!!item;form.elements.quantity.disabled=!!item;if(item){form.elements.sku.value=item.sku;form.elements.name.value=item.name;form.elements.categoryId.value=item.categoryId||'';form.elements.supplierId.value=item.supplierId||'';form.elements.reorderLevel.value=item.reorderLevel;form.elements.price.value=item.price;}else{form.elements.quantity.value=0;form.elements.reorderLevel.value=5;form.elements.price.value='0.00';}$('#item-dialog').showModal();}
$('#item-dialog').addEventListener('click',e=>{if(e.target===$('#item-dialog'))$('#item-dialog').close();});
$('#item-form').addEventListener('submit',async e=>{e.preventDefault();const f=e.currentTarget,d=new FormData(f),item=state.editingItem;const payload={sku:d.get('sku').trim(),name:d.get('name').trim(),categoryId:d.get('categoryId')?Number(d.get('categoryId')):null,supplierId:d.get('supplierId')?Number(d.get('supplierId')):null,reorderLevel:Number(d.get('reorderLevel')),price:Number(d.get('price'))};if(!item)payload.quantity=Number(d.get('quantity'));const button=f.querySelector('button.primary');button.disabled=true;try{await api(item?`/api/items/${item.id}`:'/api/items',{method:item?'PUT':'POST',body:JSON.stringify(payload)});$('#item-dialog').close();tell(item?'Item updated.':'Item created.');await loadBusiness();}catch(error){tell(error.message,true);}finally{button.disabled=false;}});
$('#search').addEventListener('input',renderItems);$('#reload').addEventListener('click',loadBusiness);
$('#movement-payment').addEventListener('change',e=>{$('#payment-reference-field').hidden=!['CARD','MOBILE_MONEY'].includes(e.currentTarget.value);});
$('#movement-form').addEventListener('submit',async e=>{e.preventDefault();const form=e.currentTarget,d=new FormData(form),button=form.querySelector('button');button.disabled=true;try{await api('/api/movements',{method:'POST',body:JSON.stringify({itemId:Number(d.get('itemId')),movementType:d.get('movementType'),quantityChange:Number(d.get('quantityChange')),note:d.get('note').trim()||null,paymentMethod:d.get('paymentMethod')||null,paymentReference:d.get('paymentReference').trim()||null,personName:d.get('personName').trim()||null})});form.reset();$('#payment-reference-field').hidden=true;tell('Stock movement recorded.');await loadBusiness();}catch(error){tell(error.message,true);}finally{button.disabled=false;}});
$('#category-form').addEventListener('submit',async e=>{e.preventDefault();const form=e.currentTarget,d=new FormData(form);try{await api('/api/categories',{method:'POST',body:JSON.stringify({name:d.get('name').trim(),description:d.get('description').trim()||null})});form.reset();tell('Category added.');await loadBusiness();}catch(error){tell(error.message,true);}});
$('#supplier-form').addEventListener('submit',async e=>{e.preventDefault();const form=e.currentTarget,d=new FormData(form);try{await api('/api/suppliers',{method:'POST',body:JSON.stringify({name:d.get('name').trim(),contactEmail:d.get('contactEmail').trim()||null,phone:d.get('phone').trim()||null})});form.reset();tell('Supplier added.');await loadBusiness();}catch(error){tell(error.message,true);}});
$('#cashier-form').addEventListener('submit',async e=>{e.preventDefault();const form=e.currentTarget,d=new FormData(form);try{const cashier=await api('/api/business/cashiers',{method:'POST',body:JSON.stringify({fullName:d.get('fullName').trim(),cashierUsername:d.get('cashierUsername').trim(),password:d.get('password')})});form.reset();tell(`Cashier created. Login as ${cashier.login_identifier}`);await loadBusiness();}catch(error){tell(error.message,true);}});

trySession();
