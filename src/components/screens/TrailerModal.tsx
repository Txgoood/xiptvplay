import React,{useEffect,useRef,useState} from 'react';
import {createPortal} from 'react-dom';
import {buildApiUrl} from '../../config/api';
import {getTmdbDetails,type TmdbDetails} from '../../services/tmdbClient';
import type {MediaItem} from '../../types';
type Video={key:string;name:string;language?:string;official?:boolean};
const valid=(v:unknown):v is string=>typeof v==='string'&&/^[A-Za-z0-9_-]{11}$/.test(v);
export default function TrailerModal({media,details,season,onClose}:{media:MediaItem;details?:TmdbDetails|null;season?:number;onClose:()=>void}){
 const [videos,setVideos]=useState<Video[]>([]),[selected,setSelected]=useState(''),[busy,setBusy]=useState(true),[message,setMessage]=useState(''),[manual,setManual]=useState('');
 const closeRef=useRef<HTMLButtonElement>(null), origin=useRef(document.activeElement as HTMLElement|null);
 const frame=useRef<HTMLIFrameElement>(null);
 const [retry,setRetry]=useState(0),[advanced,setAdvanced]=useState(false);
 const identity=media.type+'_'+media.id+'_'+(details?.id||'auto')+'_'+(season??'general');
 const storageKey='xiptv_trailer_choice_v1_'+identity;
 useEffect(()=>{closeRef.current?.focus();const back=(e:Event)=>{if(e instanceof KeyboardEvent&&e.key!=='Escape')return;e.preventDefault();e.stopImmediatePropagation();onClose();};window.addEventListener('xiptv-tv-back',back,true);window.addEventListener('keydown',back,true);return()=>{window.removeEventListener('xiptv-tv-back',back,true);window.removeEventListener('keydown',back,true);requestAnimationFrame(()=>origin.current?.isConnected&&origin.current.focus({preventScroll:true}));};},[onClose]);
 useEffect(()=>{let active=true;const controller=new AbortController();setBusy(true);setMessage('');setVideos([]);setSelected('');
 const run=async()=>{let info=details;try{if(!info)info=await getTmdbDetails(media);}catch{}
 if(!active)return;
 const list:Video[]=[];let saved='';try{saved=localStorage.getItem(storageKey)||'';}catch{}
 const add=(v:Video)=>{if(valid(v.key)&&!list.some(x=>x.key===v.key))list.push(v);};
 if(valid(saved))add({key:saved,name:'Kayıtlı fragman'});
 let status='';
 try{
 const q=new URLSearchParams({type:media.type,title:media.title,trailers:'1'});
 if(media.year)q.set('year',String(media.year));if(info?.id)q.set('tmdbId',String(info.id));if(season!==undefined)q.set('season',String(season));
 const res=await fetch(buildApiUrl('/api/tmdb/details?'+q),{signal:controller.signal});
 if(!res.ok)throw Error('HTTP '+res.status);
 const data=await res.json();
 if(!Array.isArray(data.trailers))status='Fragman sunucusu henüz güncellenmemiş.';
 else {data.trailers.forEach((v:Video)=>add(v));if(data.searchStatus==='not_configured')status='YouTube arama servisi henüz yapılandırılmamış.';else if(data.searchStatus==='unavailable')status='Fragman arama servisine ulaşılamadı.';}
 }catch{status='Fragman sunucusuna bağlanılamadı. Yeniden dene.';}
 if(valid(info?.trailerKey))add({key:info.trailerKey,name:'Genel fragman (TMDB)'});
 if(!active)return;setVideos(list);setSelected(list[0]?.key||'');setBusy(false);if(!list.length)setMessage(status||'Uygun fragman bulunamadı.');
 };
 const timer=setTimeout(()=>controller.abort(),28000);void run();return()=>{active=false;clearTimeout(timer);controller.abort();};},[media.id,details?.id,season,retry,storageKey]);
 const choose=(key:string)=>{setSelected(key);setMessage('');try{localStorage.setItem(storageKey,key);}catch{}};
 const addManual=()=>{let key=manual.trim();try{const u=new URL(key);if(u.hostname==='youtu.be')key=u.pathname.slice(1);else if(['youtube.com','www.youtube.com','m.youtube.com'].includes(u.hostname))key=u.searchParams.get('v')||u.pathname.split('/').pop()||'';}catch{}if(!valid(key)){setMessage('Geçerli bir YouTube video bağlantısı gir.');return;}setVideos(old=>[{key,name:'Manuel fragman'},...old.filter(v=>v.key!==key)]);choose(key);setManual('');};
 return createPortal(<div className="fixed inset-0 z-[250] bg-black flex items-center justify-center p-3"><section role="dialog" aria-modal="true" aria-label="Fragman oynatıcı" className="w-full max-w-5xl max-h-[95dvh] overflow-auto rounded-xl bg-[#171719] p-4 text-white space-y-3"><div className="flex items-center gap-3"><button ref={closeRef} onClick={onClose} className="bg-[#28282b] rounded-lg px-4 py-3">← Geri</button><strong>{media.title} · {season===undefined?'Fragman':'Sezon '+season+' fragmanı'}</strong></div>{busy&&<p role="status">Fragmanlar aranıyor…</p>}{selected&&<iframe ref={frame} key={selected} title="YouTube fragman" className="w-full aspect-video max-h-[58dvh] bg-black" src={'https://www.youtube.com/embed/'+selected+'?autoplay=1&playsinline=1&rel=0'} allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowFullScreen referrerPolicy="strict-origin-when-cross-origin"/>}<div className="flex flex-wrap gap-2">{videos.map(v=><button key={v.key} aria-pressed={selected===v.key} onClick={()=>choose(v.key)} className={'rounded-lg px-3 py-2 '+(selected===v.key?'bg-[#0566d9]':'bg-[#28282b]')}>{v.name}{v.language?' · '+v.language.toUpperCase():''}</button>)}<button onClick={()=>setRetry(x=>x+1)} className="rounded-lg bg-[#28282b] px-3 py-2">Yeniden ara</button></div>{message&&<p role="status">{message}</p>}<p className="text-xs text-[#b9cacb]">Oynatma yayıncının gömme iznine bağlıdır. Çalışmazsa alternatif seç veya geri dön.</p><button type="button" onClick={()=>setAdvanced(x=>!x)} className="rounded-lg bg-[#28282b] px-3 py-2">Gelişmiş seçenekler</button>{advanced&&<form className="flex gap-2" onSubmit={e=>{e.preventDefault();addManual();}}><input value={manual} onChange={e=>setManual(e.target.value)} placeholder="Resmi YouTube video bağlantısı" className="min-w-0 flex-1 bg-[#28282b] rounded-lg p-2"/><button className="bg-[#0566d9] rounded-lg px-3">Kaydet ve izle</button></form>}</section></div>,document.body);
}
