import React,{useEffect,useRef,useState} from 'react';
import {createPortal} from 'react-dom';
import {buildApiUrl} from '../../config/api';
import {getTmdbDetails,type TmdbDetails} from '../../services/tmdbClient';
import type {MediaItem} from '../../types';
type TrailerPlayer={playVideo():void;pauseVideo():void;seekTo(seconds:number,allowSeekAhead:boolean):void;getCurrentTime():number;getDuration():number;getPlayerState():number;destroy():void};
type YoutubeApi={Player:new(element:HTMLElement,options:{events:{onReady:()=>void;onStateChange:(e:{data:number})=>void;onError:(e:{data:number})=>void}})=>TrailerPlayer};
function loadYoutubeApi():Promise<YoutubeApi>{
 const win=window as Window & {YT?:YoutubeApi};
 if(win.YT?.Player)return Promise.resolve(win.YT);
 if(!document.querySelector('script[data-xiptv-youtube-api]')){
  const script=document.createElement('script');script.src='https://www.youtube.com/iframe_api';script.dataset.xiptvYoutubeApi='1';document.head.appendChild(script);
 }
 return new Promise((resolve,reject)=>{let attempts=0;const timer=window.setInterval(()=>{if(win.YT?.Player){clearInterval(timer);resolve(win.YT);}else if(++attempts>=100){clearInterval(timer);reject(Error('YouTube kontrol servisi yüklenemedi.'));}},100);});
}
type Video={key:string;name:string;language?:string;official?:boolean};
const valid=(v:unknown):v is string=>typeof v==='string'&&/^[A-Za-z0-9_-]{11}$/.test(v);
export default function TrailerModal({media,details,season,onClose}:{media:MediaItem;details?:TmdbDetails|null;season?:number;onClose:()=>void}){
 const [videos,setVideos]=useState<Video[]>([]),[selected,setSelected]=useState(''),[busy,setBusy]=useState(true),[message,setMessage]=useState(''),[manual,setManual]=useState('');
 const closeRef=useRef<HTMLButtonElement>(null), origin=useRef(document.activeElement as HTMLElement|null);
 const frame=useRef<HTMLDivElement>(null),player=useRef<TrailerPlayer|null>(null),playButton=useRef<HTMLButtonElement>(null);
 const [ready,setReady]=useState(false),[playing,setPlaying]=useState(false),[position,setPosition]=useState(0),[duration,setDuration]=useState(0),[full,setFull]=useState(false);
 const [playerError,setPlayerError]=useState('');
 const [controlsVisible,setControlsVisible]=useState(true);
 const hideTimer=useRef<number|undefined>(undefined);
 const fullSurface=useRef<HTMLDivElement>(null);
 const revealControls=()=>{setControlsVisible(true);window.clearTimeout(hideTimer.current);if(full&&playing&&!playerError)hideTimer.current=window.setTimeout(()=>{fullSurface.current?.focus({preventScroll:true});setControlsVisible(false);},5000);};
 useEffect(()=>{revealControls();return()=>window.clearTimeout(hideTimer.current);},[full,playing,selected,playerError]);
 useEffect(()=>{
   if(!full)return;
   const key=(e:KeyboardEvent)=>{
     if(!['Enter',' ','ArrowUp','ArrowDown','ArrowLeft','ArrowRight','MediaPlayPause'].includes(e.key))return;
     if(!controlsVisible){e.preventDefault();e.stopImmediatePropagation();revealControls();requestAnimationFrame(()=>playButton.current?.focus({preventScroll:true}));return;}
     revealControls();
   };
   window.addEventListener('keydown',key,true);
   return()=>window.removeEventListener('keydown',key,true);
 },[full,playing,controlsVisible,playerError]);

 const failed=useRef(new Set<string>());
 const exit=()=>{if(full){setControlsVisible(true);setFull(false);requestAnimationFrame(()=>playButton.current?.focus());}else onClose();};
 const toggle=()=>{if(!ready||!player.current)return;try{if(player.current.getPlayerState()===1)player.current.pauseVideo();else player.current.playVideo();}catch{}};
 const seek=(delta:number)=>{if(!ready||!player.current)return;try{player.current.seekTo(Math.max(0,Math.min(player.current.getDuration()||Infinity,player.current.getCurrentTime()+delta)),true);}catch{}};
 const clock=(n:number)=>{const s=Math.max(0,Math.floor(n||0));return Math.floor(s/60)+':'+String(s%60).padStart(2,'0');};
 useEffect(()=>{if(!selected)return;let active=true;let instance:TrailerPlayer|null=null;setReady(false);setPlaying(false);setPosition(0);setDuration(0);setPlayerError('');
 const host=frame.current;if(!host)return;
 const iframe=document.createElement('iframe');iframe.title='YouTube fragman';iframe.tabIndex=-1;iframe.className='block w-full h-full bg-black border-0';iframe.allow='autoplay; encrypted-media; picture-in-picture; fullscreen';iframe.allowFullscreen=true;iframe.referrerPolicy='strict-origin-when-cross-origin';iframe.src='https://www.youtube.com/embed/'+selected+'?autoplay=1&playsinline=1&rel=0&enablejsapi=1&origin='+encodeURIComponent(window.location.origin);host.replaceChildren(iframe);
 loadYoutubeApi().then(api=>{if(!active)return;
 instance=new api.Player(iframe,{events:{
 onReady:()=>{if(active){setReady(true);requestAnimationFrame(()=>playButton.current?.focus());}},
 onStateChange:e=>{if(active)setPlaying(e.data===1);},
 onError:e=>{if(!active)return;failed.current.add(selected);const next=videos.find(v=>!failed.current.has(v.key));if(next&&[2,5,100,101,150].includes(e.data)){setSelected(next.key);return;}setPlayerError('Bu fragman oynatılamıyor (YouTube '+e.data+'). Alternatif seç veya yeniden ara.');setReady(false);}
 }});player.current=instance;
 }).catch(e=>{if(active)setPlayerError(e.message);});
 const timer=window.setInterval(()=>{if(!active||!player.current)return;try{setPosition(player.current.getCurrentTime()||0);setDuration(player.current.getDuration()||0);}catch{}},500);
 return()=>{active=false;clearInterval(timer);player.current=null;try{instance?.destroy();}catch{}host.replaceChildren();};
 },[selected]);

 const [retry,setRetry]=useState(0),[advanced,setAdvanced]=useState(false);
 const identity=media.type+'_'+media.id+'_'+(details?.id||'auto')+'_'+(season??'general');
 const storageKey='xiptv_trailer_choice_v1_'+identity;
 useEffect(()=>{closeRef.current?.focus();return()=>{requestAnimationFrame(()=>origin.current?.isConnected&&origin.current.focus({preventScroll:true}));};},[]);
 useEffect(()=>{const back=(e:Event)=>{if(e instanceof KeyboardEvent&&e.key!=='Escape')return;e.preventDefault();e.stopImmediatePropagation();exit();};window.addEventListener('xiptv-tv-back',back,true);window.addEventListener('keydown',back,true);return()=>{window.removeEventListener('xiptv-tv-back',back,true);window.removeEventListener('keydown',back,true);};},[full,onClose]);

 useEffect(()=>{let active=true;const controller=new AbortController();setBusy(true);setMessage('');setVideos([]);setSelected('');failed.current.clear();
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
 const choose=(key:string)=>{failed.current.delete(key);setSelected(key);setMessage('');try{localStorage.setItem(storageKey,key);}catch{}};
 const addManual=()=>{let key=manual.trim();try{const u=new URL(key);if(u.hostname==='youtu.be')key=u.pathname.slice(1);else if(['youtube.com','www.youtube.com','m.youtube.com'].includes(u.hostname))key=u.searchParams.get('v')||u.pathname.split('/').pop()||'';}catch{}if(!valid(key)){setMessage('Geçerli bir YouTube video bağlantısı gir.');return;}setVideos(old=>[{key,name:'Manuel fragman'},...old.filter(v=>v.key!==key)]);choose(key);setManual('');};
 return createPortal(<div data-trailer-overlay="true" onClick={event=>event.stopPropagation()} className="fixed inset-0 z-[250] bg-black flex items-center justify-center p-3"><section role="dialog" aria-modal="true" aria-label="Fragman oynatıcı" className={full?'w-full h-full overflow-visible text-white':'w-full max-w-5xl max-h-[95dvh] overflow-auto rounded-xl bg-[#171719] p-4 text-white space-y-3'}><div className="flex items-center gap-3"><button ref={closeRef} onClick={exit} className="bg-[#28282b] rounded-lg px-4 py-3">← Geri</button><strong>{media.title} · {season===undefined?'Fragman':'Sezon '+season+' fragmanı'}</strong></div>{busy&&<p role="status">Fragmanlar aranıyor…</p>}{selected&&<div className={full?'fixed inset-0 z-[260] bg-black !m-0':'relative'} role="group" aria-label="Video ve oynatma kontrolleri" data-trailer-full={full?'true':undefined} data-trailer-controls-hidden={full&&!controlsVisible?'true':undefined}><div ref={fullSurface} tabIndex={full?0:-1} data-trailer-surface="true" aria-label="Fragman videosu, kontrolleri göstermek için OK" onClick={()=>{if(full){revealControls();requestAnimationFrame(()=>playButton.current?.focus());}}} className={full?'absolute inset-0 w-full h-full outline-none':'relative'}><div ref={frame} className={full?'absolute inset-0 w-full h-full':'w-full aspect-video max-h-[58dvh]'} /></div><div hidden={full&&!controlsVisible} style={full&&!controlsVisible?{display:'none'}:undefined} onPointerDown={revealControls} onFocus={revealControls} className={full?'absolute inset-x-0 bottom-0 z-10 flex flex-col gap-2 bg-gradient-to-t from-black/95 to-black/60 p-3':'flex flex-col gap-2 bg-[#171719] p-2'}><input type="range" aria-label="Fragman ilerleme konumu" min={0} max={duration||1} step={1} value={Math.min(position,duration||1)} disabled={!ready||!duration} onChange={e=>{try{player.current?.seekTo(Number(e.target.value),true);setPosition(Number(e.target.value));}catch{}}} className="w-full accent-cyan-400"/><div className="flex flex-wrap items-center justify-center gap-2"><button type="button" disabled={!ready} onClick={()=>seek(-10)} className="rounded-lg bg-[#28282b] px-3 py-2">↶ 10 sn</button><button ref={playButton} type="button" disabled={!ready} onClick={toggle} className="rounded-lg bg-[#0566d9] px-5 py-2">{playing?'Ⅱ Duraklat':'▶ Oynat'}</button><button type="button" disabled={!ready} onClick={()=>seek(10)} className="rounded-lg bg-[#28282b] px-3 py-2">10 sn ↷</button><span className="text-sm tabular-nums">{clock(position)} / {clock(duration)}</span><button type="button" onClick={()=>{setControlsVisible(true);setFull(v=>!v);requestAnimationFrame(()=>playButton.current?.focus({preventScroll:true}));}} className="rounded-lg bg-[#28282b] px-3 py-2">{full?'Tam ekrandan çık':'⛶ Tam ekran'}</button>{full&&<button type="button" onClick={exit} className="rounded-lg bg-[#28282b] px-3 py-2">← Geri</button>}</div>{playerError&&<p role="alert" className="text-amber-200">{playerError}</p>}</div></div>}<div className="flex flex-wrap gap-2">{videos.map(v=><button key={v.key} aria-pressed={selected===v.key} onClick={()=>choose(v.key)} className={'rounded-lg px-3 py-2 '+(selected===v.key?'bg-[#0566d9]':'bg-[#28282b]')}>{v.name}{v.language?' · '+v.language.toUpperCase():''}</button>)}<button onClick={()=>setRetry(x=>x+1)} className="rounded-lg bg-[#28282b] px-3 py-2">Yeniden ara</button></div>{message&&<p role="status">{message}</p>}<p className="text-xs text-[#b9cacb]">Oynatma yayıncının gömme iznine bağlıdır. Çalışmazsa alternatif seç veya geri dön.</p><button type="button" onClick={()=>setAdvanced(x=>!x)} className="rounded-lg bg-[#28282b] px-3 py-2">Gelişmiş seçenekler</button>{advanced&&<form className="flex gap-2" onSubmit={e=>{e.preventDefault();addManual();}}><input value={manual} onChange={e=>setManual(e.target.value)} placeholder="Resmi YouTube video bağlantısı" className="min-w-0 flex-1 bg-[#28282b] rounded-lg p-2"/><button className="bg-[#0566d9] rounded-lg px-3">Kaydet ve izle</button></form>}</section></div>,document.body);
}
