let activeCancel:(()=>void)|null=null;
export function dismissTvKeyboard():boolean{if(!activeCancel)return false;activeCancel();return true;}
export type TextField=HTMLInputElement|HTMLTextAreaElement;
export function isTextField(e:unknown):e is TextField{return e instanceof HTMLTextAreaElement||e instanceof HTMLInputElement&&['text','search','password','email','url','tel','number'].includes(e.type);}
export function openTvKeyboard(field:TextField,originalMode:string|null){
 if(document.querySelector('[data-tv-keyboard]')||!field.isConnected||field.disabled||field.readOnly)return;
 let draft=field.value,upper=false,english=false,symbols=false;
 const numeric=field.type==='number'||field.type==='tel'||originalMode==='numeric'||originalMode==='decimal';
 const secret=field.type==='password';
 const address=field.type==='url'||originalMode==='url'||/url|m3u|http|sunucu|bağlantı|adres/i.test([field.placeholder,field.name,field.getAttribute('aria-label')].join(' '));
 const overlay=document.createElement('div');overlay.dataset.tvKeyboard='true';overlay.setAttribute('role','dialog');overlay.setAttribute('aria-modal','true');overlay.setAttribute('aria-label','TV klavyesi');
 const panel=document.createElement('div');panel.className='tv-keyboard-panel';overlay.append(panel);
 const title=document.createElement('h2');title.textContent=field.getAttribute('aria-label')||field.placeholder||'Metin girişi';panel.append(title);
 const preview=document.createElement('div');preview.className='tv-keyboard-preview';panel.append(preview);
 const rows=document.createElement('div');rows.className='tv-keyboard-rows';panel.append(rows);
 const update=()=>{preview.textContent=secret?'•'.repeat(draft.length):draft||'Metin yazın';};
 const close=(commit:boolean)=>{
   window.removeEventListener('keydown',key,true);window.removeEventListener('xiptv-tv-back',back,true);
   if(commit&&field.isConnected){const proto=field instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(proto,'value')?.set?.call(field,draft);field.dispatchEvent(new Event('input',{bubbles:true}));field.dispatchEvent(new Event('change',{bubbles:true}));}
   activeCancel=null;overlay.remove();draft='';requestAnimationFrame(()=>{if(field.isConnected)field.focus({preventScroll:true});});
 };
 const append=(v:string)=>{const max=field.maxLength;draft+=max>=0?v.slice(0,Math.max(0,max-draft.length)):v;update();};
 const render=()=>{
   rows.replaceChildren();
   const row=(keys:string[],action:(v:string)=>void)=>{const line=document.createElement('div');line.className='tv-keyboard-row';for(const label of keys){const b=document.createElement('button');b.type='button';b.textContent=label;b.addEventListener('click',()=>action(label));line.append(b);}rows.append(line);};
   const letters=(v:string)=>Array.from(v).map(c=>upper?c.toLocaleUpperCase(english?'en':'tr'):c);
   row(Array.from('1234567890'),append);
   if(numeric){row(originalMode==='decimal'||field.type==='number'?['-','.']:['+','-'],append);}
   else if(symbols){row(Array.from('@._-/:?&=+'),append);row(Array.from('!#$%*()[]'),append);row(['{','}','<','>',';',',','"',"'",'\\','|','~'],append);}
   else{row(letters(english?'qwertyuiop':'qwertyuıopğü'),append);row(letters(english?'asdfghjkl':'asdfghjklşi'),append);row(letters(english?'zxcvbnm':'zxcvbnmöç'),append);}
   if(!numeric){row(['⇧','TR/EN','!?#','Boşluk','⌫'],v=>{if(v==='Boşluk')append(' ');else if(v==='⌫'){draft=Array.from(draft).slice(0,-1).join('');update();}else{if(v==='⇧')upper=!upper;if(v==='TR/EN')english=!english;if(v==='!?#')symbols=!symbols;render();Array.from(rows.querySelectorAll('button')).find(b=>b.textContent===v)?.focus();}});if(!secret&&address)row(['https://','http://','.com','.net'],append);}
   else row(['⌫'],()=>{draft=draft.slice(0,-1);update();});
   row(['Temizle','Vazgeç','Tamam'],v=>{if(v==='Temizle'){draft='';update();}else close(v==='Tamam');});
 };
 const back=(e:Event)=>{e.preventDefault();e.stopImmediatePropagation();close(false);};
 const key=(e:KeyboardEvent)=>{if(e.key==='Escape'||e.key==='BrowserBack'||e.key==='GoBack'){back(e);return;}if(e.key==='Backspace'){e.preventDefault();e.stopImmediatePropagation();draft=Array.from(draft).slice(0,-1).join('');update();return;}if(['Enter','Accept',' '].includes(e.key)||e.keyCode===23){if(e.target instanceof HTMLButtonElement&&overlay.contains(e.target)){e.preventDefault();e.stopImmediatePropagation();if(!e.repeat||e.target.textContent==='⌫')e.target.click();}return;}};
 activeCancel=()=>close(false);update();render();document.body.append(overlay);window.addEventListener('keydown',key,true);window.addEventListener('xiptv-tv-back',back,true);rows.querySelector('button')?.focus();
}
