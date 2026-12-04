async function authRequest(path,payload){
  const response=await fetch(path,{method:'POST',credentials:'same-origin',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});
  const type=response.headers.get('content-type')||'';
  const result=type.includes('application/json')?await response.json():null;
  if(!response.ok)throw new Error(result?.error||`Request failed (${response.status})`);
  return result;
}
function authMessage(form,text,isError=false){
  const box=form?.querySelector('.message');if(!box){console.error('Authentication message element is missing from the form.');return;}box.textContent=text;box.classList.toggle('error',isError);
}
function openAuth(id){const dialog=document.getElementById(id);if(dialog&&!dialog.open)dialog.showModal();}
function authToast(text,error=false){const dialog=document.querySelector('dialog[open]');const toast=document.createElement('div');toast.className=`${dialog?'auth-toast':'toast'} ${error?'toast-error':'toast-success'}`;toast.setAttribute('role',error?'alert':'status');toast.setAttribute('aria-live',error?'assertive':'polite');toast.textContent=text;if(dialog){const form=dialog.querySelector('form'),message=form?.querySelector('.message');if(message)message.before(toast);else form?.append(toast);toast.scrollIntoView({block:'nearest'});}else{let region=document.getElementById('toast-region');if(!region){region=document.createElement('div');region.id='toast-region';region.className='toast-region';region.setAttribute('aria-live','polite');document.body.append(region);}region.append(toast);}setTimeout(()=>toast.remove(),5000);}

document.querySelectorAll('input[type="password"]').forEach(input=>{
  const wrapper=document.createElement('span');wrapper.className='password-control';
  const toggle=document.createElement('button');toggle.type='button';toggle.className='password-toggle';toggle.textContent='◉ Show';toggle.setAttribute('aria-label','Show password');toggle.setAttribute('aria-pressed','false');
  input.replaceWith(wrapper);wrapper.append(input,toggle);
  toggle.addEventListener('click',()=>{const visible=input.type==='text';input.type=visible?'password':'text';toggle.textContent=visible?'◉ Show':'◎ Hide';toggle.setAttribute('aria-label',visible?'Show password':'Hide password');toggle.setAttribute('aria-pressed',String(!visible));});
});
document.querySelectorAll('form').forEach(form=>{
  form.addEventListener('invalid',event=>authToast(event.target.validationMessage||'Please check the highlighted field.',true),true);
  form.addEventListener('reset',()=>form.querySelectorAll('.password-control').forEach(control=>{const input=control.querySelector('input'),toggle=control.querySelector('button');if(input&&toggle){input.type='password';toggle.textContent='◉ Show';toggle.setAttribute('aria-label','Show password');toggle.setAttribute('aria-pressed','false');}}));
  form.addEventListener('submit',()=>form.querySelectorAll('.password-control').forEach(control=>{const input=control.querySelector('input'),toggle=control.querySelector('button');if(input&&toggle){input.type='password';toggle.textContent='◉ Show';toggle.setAttribute('aria-label','Show password');toggle.setAttribute('aria-pressed','false');}}));
});

document.querySelectorAll('[data-open-login],#open-login').forEach(button=>button.addEventListener('click',()=>openAuth('login-dialog')));
document.querySelectorAll('[data-open-signup],#open-signup').forEach(button=>button.addEventListener('click',()=>openAuth('signup-dialog')));
document.querySelectorAll('[data-close-dialog]').forEach(button=>button.addEventListener('click',()=>document.getElementById(button.dataset.closeDialog)?.close()));
document.querySelectorAll('[data-switch-signup]').forEach(button=>button.addEventListener('click',()=>{document.getElementById('login-dialog')?.close();openAuth('signup-dialog');}));
document.querySelectorAll('[data-switch-login]').forEach(button=>button.addEventListener('click',()=>{document.getElementById('signup-dialog')?.close();openAuth('login-dialog');}));
document.querySelectorAll('.auth-dialog').forEach(dialog=>dialog.addEventListener('click',event=>{if(event.target===dialog)dialog.close();}));

const loginForm=document.getElementById('login-form');
if(loginForm)loginForm.addEventListener('submit',async event=>{
  event.preventDefault();
  const form=event.currentTarget;
  const data=new FormData(form);
  const button=form.querySelector('[type="submit"]');
  button.disabled=true;authMessage(form,'');
  try{
    const user=await authRequest('/api/auth/login',{identifier:data.get('identifier').trim(),password:data.get('password')});
    form.reset();authMessage(form,'Sign-in successful. Opening your workspace…');document.getElementById('login-dialog')?.close();authToast('Signed in successfully. Opening your workspace.');
    setTimeout(()=>window.location.assign(user.role==='SITE_ADMIN'?'/inventory/admin':user.role==='BUSINESS_ADMIN'?'/inventory/business':'/inventory/cashier'),700);
  }catch(error){authMessage(form,error.message,true);authToast(error.message,true);}
  finally{button.disabled=false;}
});

const signupForm=document.getElementById('signup-form');
if(signupForm)signupForm.addEventListener('submit',async event=>{
  event.preventDefault();
  const form=event.currentTarget;
  const data=new FormData(form);
  const button=form.querySelector('[type="submit"]');
  button.disabled=true;authMessage(form,'');
  try{
    const user=await authRequest('/api/auth/signup',{
      businessName:data.get('businessName').trim(),businessSlug:data.get('businessSlug').trim().toLowerCase(),
      fullName:data.get('fullName').trim(),identifier:data.get('identifier').trim(),password:data.get('password')
    });
    form.reset();authMessage(form,'Your workspace is ready. You are signed in as its business admin. Opening it now…');document.getElementById('signup-dialog')?.close();authToast('Workspace created successfully. Opening it now.');
    setTimeout(()=>window.location.assign(user.role==='SITE_ADMIN'?'/inventory/admin':user.role==='BUSINESS_ADMIN'?'/inventory/business':'/inventory/cashier'),900);
  }catch(error){authMessage(form,error.message,true);authToast(error.message,true);}
  finally{button.disabled=false;}
});
