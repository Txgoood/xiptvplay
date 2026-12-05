import {isTvMode} from '../services/tvNavigation';
import React,{useLayoutEffect,useRef,useState} from 'react';
import type {CatalogView} from '../services/catalogDiscovery';
interface Props<T>{items:T[];view:CatalogView;render:(item:T)=>React.ReactNode;getKey:(item:T)=>string}
// Kaydırma konumu korunurken DOM sayısı katalog uzunluğundan bağımsız kalır.
export function VirtualCatalogGrid<T>({items,view,render,getKey}:Props<T>) {
 const tv=isTvMode();
 const overscan=tv?12:3;
 const container=useRef<HTMLDivElement>(null),probe=useRef<HTMLDivElement>(null);
 const jumpRow=useRef<number|null>(null);
 const [layout,setLayout]=useState({columns:1,rowHeight:420,gap:14,start:0,end:12});
 useLayoutEffect(()=>{
  let frame=0;
  const measure=()=>{
   frame=0;const root=container.current;if(!root||jumpRow.current!==null)return;
   const style=getComputedStyle(root),columns=style.gridTemplateColumns.split(' ').length,gap=parseFloat(style.rowGap)||14;
   const height=probe.current?.getBoundingClientRect().height||420,rowHeight=height+gap;
   const relative=-root.getBoundingClientRect().top;
   const count=Math.ceil(items.length/columns);
   let start=Math.max(0,Math.min(Math.max(0,count-1),Math.floor(relative/rowHeight)-overscan));
   let end=Math.min(count,Math.max(start+1,Math.ceil((relative+window.innerHeight)/rowHeight)+overscan));
   const focused=root.contains(document.activeElement)?document.activeElement?.closest<HTMLElement>('[data-grid-index]'):null;
   const focusIndex=Number(focused?.dataset.gridIndex);
   if(tv&&focused&&Number.isFinite(focusIndex)){const row=Math.floor(focusIndex/columns);if(row>=start-2&&row<=end+2){start=Math.min(start,row);end=Math.max(end,row+1);}}
   setLayout(old=>{
    const same=old.columns===columns&&Math.abs(old.rowHeight-rowHeight)<0.05&&old.gap===gap;
    const firstVisible=Math.max(0,Math.floor(relative/rowHeight)),lastVisible=Math.min(count,Math.ceil((relative+window.innerHeight)/rowHeight));
    if(tv&&same&&old.end<=count&&firstVisible>=old.start+(old.start===0?0:4)&&lastVisible<=old.end-(old.end===count?0:4)&&(!focused||(Math.floor(focusIndex/columns)>=old.start&&Math.floor(focusIndex/columns)<old.end)))return old;
    return same&&old.start===start&&old.end===end?old:{columns,rowHeight,gap,start,end};
   });
  };
  const schedule=()=>{if(!frame)frame=requestAnimationFrame(measure);};
  const observer=new ResizeObserver(schedule);if(container.current)observer.observe(container.current);
  const probeObserver=new MutationObserver(()=>{if(probe.current)observer.observe(probe.current);schedule();});
  if(probe.current)observer.observe(probe.current);
  if(container.current)probeObserver.observe(container.current,{childList:true});
  // Recommandation rafı veya üst başlık boyutu değişirse başlangıç konumu da ölçülür.
  if(container.current?.parentElement)observer.observe(container.current.parentElement);
  window.addEventListener('scroll',schedule,{passive:true});window.addEventListener('resize',schedule);measure();
  return()=>{probeObserver.disconnect();observer.disconnect();window.removeEventListener('scroll',schedule);window.removeEventListener('resize',schedule);cancelAnimationFrame(frame);};
 },[items.length,view,overscan]);
 useLayoutEffect(()=>{
  const root=container.current;if(!root)return;
  const jump=(event:Event)=>{
   const index=(event as CustomEvent<number>).detail;
   if(!Number.isInteger(index)||index<0||index>=items.length)return;
   const row=Math.floor(index/layout.columns);
   jumpRow.current=row;
   setLayout(old=>({...old,start:Math.max(0,row-overscan),end:Math.min(Math.ceil(items.length/old.columns),row+Math.ceil(window.innerHeight/old.rowHeight)+overscan+1)}));
  };
  root.addEventListener('xiptv-grid-jump',jump);
  return()=>root.removeEventListener('xiptv-grid-jump',jump);
 },[items.length,layout.columns,layout.rowHeight,overscan]);
 useLayoutEffect(()=>{
  const row=jumpRow.current,root=container.current;if(row===null||!root)return;
  const cell=root.querySelector<HTMLElement>('[data-grid-index="'+(row*layout.columns)+'"]');
  if(!cell)return;
  jumpRow.current=null;
  const top=window.scrollY+cell.getBoundingClientRect().top-160;
  window.scrollTo({top:Math.max(0,top),behavior:'instant'});
 },[layout]);
 const first=layout.start*layout.columns,last=layout.end*layout.columns;
 const totalRows=Math.ceil(items.length/layout.columns);
 return <div ref={container} className={`catalog-grid catalog-grid--${view}`} style={tv?{overflowAnchor:'none',position:'relative',height:Math.max(0,totalRows*layout.rowHeight-layout.gap)}:undefined} data-testid="catalog-grid" data-total={items.length} data-tv-columns={layout.columns}>
  {tv ? Array.from({length:Math.max(0,layout.end-layout.start)},(_,offset)=>{
   const row=layout.start+offset;
   return <div key={'tv-row-'+row} style={{position:'absolute',top:row*layout.rowHeight,left:0,right:0,display:'grid',gridTemplateColumns:'inherit',columnGap:'inherit',alignItems:'start'}}>
    {items.slice(row*layout.columns,(row+1)*layout.columns).map((item,index)=><div key={getKey(item)} ref={offset===0&&index===0?probe:undefined} className="virtual-catalog-cell" data-grid-index={row*layout.columns+index}>{render(item)}</div>)}
   </div>;
  }) : <>
  {layout.start>0&&<div aria-hidden="true" style={{gridColumn:'1 / -1',height:Math.max(0,layout.start*layout.rowHeight-layout.gap)}}/>}
  {items.slice(first,last).map((item,index)=><div key={getKey(item)} ref={index===0?probe:undefined} className="virtual-catalog-cell" data-grid-index={first+index}>{render(item)}</div>)}
  {layout.end<totalRows&&<div aria-hidden="true" style={{gridColumn:'1 / -1',height:Math.max(0,(totalRows-layout.end)*layout.rowHeight-layout.gap)}}/>}
  </>}
 </div>;
}
