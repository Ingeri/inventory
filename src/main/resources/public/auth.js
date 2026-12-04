async function authRequest(path,payload){
  const response=await fetch(path,{method:'POST',credentials:'same-origin',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});
  const type=response.headers.get('content-type')||'';
  const result=type.includes('application/json')?await response.json():null;
  if(!response.ok)throw new Error(result?.error||`Request failed (${response.status})`);
  return result;
}
function authMessage(form,text,isError=false){
  const box=form.querySelector('.message');box.textContent=text;box.classList.toggle('error',isError);
}
function openAuth(id){const dialog=document.getElementById(id);if(dialog&&!dialog.open)dialog.showModal();}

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
    form.reset();authMessage(form,'Sign-in successful. Opening your workspace…');
    setTimeout(()=>window.location.assign(user.role==='SITE_ADMIN'?'/inventory/admin':user.role==='BUSINESS_ADMIN'?'/inventory/business':'/inventory/cashier'),700);
  }catch(error){authMessage(form,error.message,true);}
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
    form.reset();authMessage(form,'Your workspace is ready. You are signed in as its business admin. Opening it now…');
    setTimeout(()=>window.location.assign(user.role==='SITE_ADMIN'?'/inventory/admin':user.role==='BUSINESS_ADMIN'?'/inventory/business':'/inventory/cashier'),900);
  }catch(error){authMessage(form,error.message,true);}
  finally{button.disabled=false;}
});
