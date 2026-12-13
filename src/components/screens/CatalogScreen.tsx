import {categoryIcon} from '../../services/profileThemes';
import {readCategoryFavorites,toggleCategoryFavorite,readNormalCatalogSession,type CategoryFavorite} from '../../services/categoryFavorites';
import { isTvMode } from '../../services/tvNavigation';
import { createContentFilter } from '../../services/smartTrFilter';
import { CatalogPoster } from '../CatalogPoster';
import React, { useState, useMemo, useEffect, useDeferredValue } from 'react';
import { MediaItem, Playlist } from '../../types';
import { StorageService } from '../../services/storage';
import type { WatchHistoryEntry } from '../../services/watchHistory';
import { MovieCollectionBadge } from '../MovieCollectionBadge';
import { VirtualCatalogGrid } from '../VirtualCatalogGrid';
import { DecisionModal } from './DecisionModal';
import { FollowingShelf } from './FollowingShelf';
import { normalizeSearch } from '../../services/discoveryTools';
import { CatalogMediaCard } from './CatalogMediaCard';
import { categoryYearIndex, buildDiscoveryShelves, readCatalogPreferences, saveCatalogPreferences, sortCatalog, resolveCatalogSort, SORT_OPTIONS, VIEW_OPTIONS, type CatalogSort, type CatalogView, type CatalogPreferences } from '../../services/catalogDiscovery';
import {
  Dices,
  Search,
  X,
  Tv,
  Sparkles,
  ChevronDown,
  ListFilter,
  ArrowDownUp,
  LayoutGrid,
  Check,
  Heart,
} from 'lucide-react';

interface CatalogScreenProps {
  categoryShortcut?: CategoryFavorite|null;
  onExitShortcut?: ()=>void;
  tvTabRequest?: {tab:'all'|'live'|'movie'|'series';seq:number}|null;
  onTvTabChange?: (tab:'all'|'live'|'movie'|'series')=>void;
  catalog: MediaItem[];
  profileId?: string;
  watchHistory?: WatchHistoryEntry[];
  activePlaylist: Playlist | null;
  onBackToPlaylists: () => void;
  onRetryCatalog?: () => void;
  onPlayMedia: (item: MediaItem) => void;
  onDownloadMedia: (item: MediaItem) => void;
  onScheduleMedia: (item: MediaItem) => void;
  onToggleFavorite: (id: string) => void;
  onOpenSeriesDetail: (item: MediaItem) => void;
  onOpenTmdbInfo: (item: MediaItem) => void;
  onOpenEpgGuide: (item: MediaItem) => void;
  onOpenFollowed?: (item: MediaItem, season?: number, episode?: number) => void;
  isCatalogLoading?: boolean;
  isChildMode?: boolean;
  continueWatching?: WatchHistoryEntry[];
  onResumeHistory: (item: WatchHistoryEntry['media']) => void;
}

const PAGE_CHUNK = 60;

export const CatalogScreen: React.FC<CatalogScreenProps> = ({
  categoryShortcut,
  onExitShortcut,
  tvTabRequest,
  onTvTabChange,
  catalog,
  profileId = 'parent',
  watchHistory = [],
  activePlaylist,
  onBackToPlaylists,
  onRetryCatalog,
  onPlayMedia,
  onDownloadMedia,
  onScheduleMedia,
  onToggleFavorite,
  onOpenSeriesDetail,
  onOpenTmdbInfo,
  onOpenEpgGuide,
  isCatalogLoading,
  onOpenFollowed,
  isChildMode = false,
  continueWatching = [],
  onResumeHistory,
}) => {
  const gridStart = React.useRef<HTMLDivElement>(null);
  const [decisionOpen, setDecisionOpen] = useState(false);
  const sessionKey = 'xiptv_catalog_session_' + profileId + '_' + (activePlaylist?.id || 'all');
  const [session] = useState(() => categoryShortcut ? {tab:categoryShortcut.tab,category:categoryShortcut.name,search:''} : readNormalCatalogSession(sessionStorage,sessionKey));
  const [activeTab, setActiveTab] = useState<'all' | 'live' | 'movie' | 'series'>(session.tab || (isTvMode() ? 'live' : 'all'));
  const [selectedCategory, setSelectedCategory] = useState<string>(session.category || 'Tümü');
  const [searchQuery, setSearchQuery] = useState(session.search || '');
  const [tvSearchEditing,setTvSearchEditing]=useState(false);
  const deferredQuery = useDeferredValue(searchQuery);
  useEffect(() => { if(categoryShortcut)return; try { sessionStorage.setItem(sessionKey,JSON.stringify({tab:activeTab,category:selectedCategory,search:searchQuery})); } catch {} },[sessionKey,activeTab,selectedCategory,searchQuery,categoryShortcut]);
  React.useLayoutEffect(() => { if(categoryShortcut){window.scrollTo(0,0);return;} const y=Number(sessionStorage.getItem(sessionKey+'_scroll')||0); const frame=requestAnimationFrame(()=>window.scrollTo(0,y)); const save=()=>{try{sessionStorage.setItem(sessionKey+'_scroll',String(window.scrollY));}catch{}};window.addEventListener('scroll',save,{passive:true});return()=>{cancelAnimationFrame(frame);window.removeEventListener('scroll',save);}; },[sessionKey,categoryShortcut]);
  const [visibleCount, setVisibleCount] = useState<number>(PAGE_CHUNK);
  const [isCategoryMenuOpen, setIsCategoryMenuOpen] = useState(false);
  const [categorySearch, setCategorySearch] = useState('');
  const [categoryFavorites,setCategoryFavorites]=useState(()=>readCategoryFavorites(profileId));
  const favoriteCategory=(name:string)=>categoryFavorites.some(r=>r.playlistId===activePlaylist?.id&&r.tab===activeTab&&r.name===name);
  const [categorySearchOpen,setCategorySearchOpen]=useState(false);
  const [categorySortOpen,setCategorySortOpen]=useState(false);
  const [categorySort, setCategorySort] = useState<'az' | 'za' | 'oldest' | 'newest'>('az');
  const [preferences, setPreferences] = useState(() => readCatalogPreferences(profileId, activeTab));
  const [openTools, setOpenTools] = useState<'sort' | 'view' | null>(null);
  useEffect(() => { setPreferences(readCatalogPreferences(profileId, activeTab)); setOpenTools(null); }, [profileId, activeTab]);
  useEffect(() => { setVisibleCount(PAGE_CHUNK); }, [catalog, preferences.sort, preferences.view]);
  const dialogOrigin = React.useRef<HTMLElement|null>(null);
  const rememberOrigin = (element: HTMLElement) => { dialogOrigin.current = element; };
  const restoreOrigin = () => {
    const origin = dialogOrigin.current;
    requestAnimationFrame(() => { if(origin?.isConnected) origin.focus({preventScroll:true}); });
  };
  useEffect(() => {
    if (!openTools && !isCategoryMenuOpen && !tvSearchEditing && !decisionOpen) return;
    const close = (event: Event) => {
      if (event instanceof KeyboardEvent && event.key !== 'Escape') return;
      event.preventDefault();
      event.stopImmediatePropagation();
      if (tvSearchEditing) setTvSearchEditing(false);
      else if (decisionOpen) setDecisionOpen(false);
      else if (openTools) setOpenTools(null);
      else if (categorySearchOpen || categorySortOpen) {
        setCategorySearchOpen(false); setCategorySortOpen(false); setCategorySearch('');
        requestAnimationFrame(()=>document.querySelector<HTMLElement>('[aria-label="Alt kategoriler"] [aria-label="Alt kategori ara"]')?.focus({preventScroll:true}));
        return;
      } else setIsCategoryMenuOpen(false);
      restoreOrigin();
    };
    window.addEventListener('xiptv-tv-back', close, true);
    window.addEventListener('keydown', close, true);
    return () => {
      window.removeEventListener('xiptv-tv-back', close, true);
      window.removeEventListener('keydown', close, true);
    };
  }, [openTools,isCategoryMenuOpen,tvSearchEditing,decisionOpen,categorySearchOpen,categorySortOpen]);
  const updatePreferences = (patch: Partial<CatalogPreferences>) => {
    const next = { ...preferences, ...patch };
    setPreferences(next); saveCatalogPreferences(profileId, next, activeTab); setOpenTools(null);
    if (patch.sort && patch.sort !== preferences.sort) requestAnimationFrame(() => gridStart.current?.scrollIntoView({block:'start'}));
  };
  const sortable = activeTab === 'movie' || activeTab === 'series';
  const appSettings = StorageService.getSettings();
  const filterKey = JSON.stringify(appSettings);

  // 2- İçerik Sayılarının Örtüşmesi (Rozetlerin Gerçek Sunucu Toplamını Göstermesi)
  const serverLiveTotal =
    !isChildMode && activePlaylist?.liveCount !== undefined
      ? activePlaylist.liveCount
      : catalog.filter((i) => i.type === 'live').length;

  const serverMovieTotal =
    !isChildMode && activePlaylist?.movieCount !== undefined
      ? activePlaylist.movieCount
      : catalog.filter((i) => i.type === 'movie').length;

  const serverSeriesTotal =
    !isChildMode && activePlaylist?.seriesCount !== undefined
      ? activePlaylist.seriesCount
      : catalog.filter((i) => i.type === 'series').length;

  const serverGrandTotal =
    !isChildMode && activePlaylist?.liveCount !== undefined &&
    !isChildMode && activePlaylist?.movieCount !== undefined &&
    !isChildMode && activePlaylist?.seriesCount !== undefined
      ? activePlaylist.liveCount + activePlaylist.movieCount + activePlaylist.seriesCount
      : catalog.length;

  // 1- Dinamik Kategori / Alt Klasör Filtrelemesi:
  // Seçili sekmeye (live, movie, series) ait içerikler
  const visibleCatalog = useMemo(() => catalog.filter(createContentFilter(JSON.parse(filterKey))), [catalog, filterKey]);

  const itemsForActiveTab = useMemo(() => {
    if (activeTab === 'all') return visibleCatalog;
    return visibleCatalog.filter((item) => item.type === activeTab);
  }, [visibleCatalog, activeTab]);

  // Seçili sekmeye ait dinamik kategoriler ve içerik adetleri
  const categoriesForTab = useMemo(() => {
    const countsMap = new Map<string, number>();

    itemsForActiveTab.forEach((item) => {
      const cat = (item.category || 'Genel').trim();
      countsMap.set(cat, (countsMap.get(cat) || 0) + 1);
    });

    // En çok içeriğe sahip kategorileri öne sırala
    const sorted = Array.from(countsMap.entries())
      .sort((a, b) => b[1] - a[1])
      .map(([name, count]) => ({ name, count }));

    return [
      { name: 'Tümü', count: itemsForActiveTab.length },
      ...sorted,
    ];
  }, [itemsForActiveTab]);

  const sortedCategories = useMemo(() => {
    const categories = categoriesForTab;
    const allCategory = categories.find((cat) => cat.name === 'Tümü');
    const children = categories.filter((cat) => cat.name !== 'Tümü');
    const categoryYears = categoryYearIndex(itemsForActiveTab, categorySort);
    const yearForCategory = (name: string) => categoryYears.get(name) ?? null;
    children.sort((a, b) => {
      if (categorySort === 'za') return b.name.localeCompare(a.name, 'tr', { sensitivity: 'base' });
      if (categorySort === 'oldest' || categorySort === 'newest') {
        const ay = yearForCategory(a.name), by = yearForCategory(b.name);
        if (ay === null && by !== null) return 1;
        if (by === null && ay !== null) return -1;
        if (ay !== null && by !== null && ay !== by) return categorySort === 'oldest' ? ay - by : by - ay;
      }
      return a.name.localeCompare(b.name, 'tr', { sensitivity: 'base' });
    });
    return allCategory ? [allCategory, ...children] : children;
  }, [categoriesForTab, categorySort, itemsForActiveTab]);

  const searchedCategories = useMemo(() => {
    const q = categorySearch.trim().toLocaleLowerCase('tr-TR');
    return sortedCategories.filter((cat) => !q || cat.name.toLocaleLowerCase('tr-TR').includes(q));
  }, [sortedCategories, categorySearch]);

  // Sekme değiştirildiğinde kategoriyi otomatik 'Tümü' yap ve sayfa limitini sıfırla
  const handleTabChange = (tab: 'all' | 'live' | 'movie' | 'series') => {
    setActiveTab(tab);
    setSelectedCategory('Tümü');
    setSearchQuery('');
    setVisibleCount(PAGE_CHUNK);
  };

  useEffect(()=>{if(tvTabRequest&&isTvMode()){handleTabChange(tvTabRequest.tab);}},[tvTabRequest]);
  useEffect(()=>{onTvTabChange?.(activeTab);},[activeTab,onTvTabChange]);
  // Kategori tıklandığında sayfa limitini sıfırla
  const handleCategorySelect = (categoryName: string) => {
    setSelectedCategory(categoryName);
    setVisibleCount(PAGE_CHUNK);
  };

  // Arama veya kategori filtresi
  const searching = Boolean(deferredQuery.trim());
  const searchIndex = useMemo(() => {
    const index = new Map<MediaItem,string>();
    if (searching) {
      for (const item of itemsForActiveTab)
        index.set(item, normalizeSearch(item.title + ' ' + item.category));
    }
    return index;
  }, [itemsForActiveTab,searching]);
  const filteredItems = useMemo(() => {
    const q = normalizeSearch(deferredQuery.trim());
    if (!q && selectedCategory === 'Tümü') return itemsForActiveTab;
    return itemsForActiveTab.filter((item) => {
      if (
        selectedCategory !== 'Tümü' &&
        (item.category || 'Genel').trim() !== selectedCategory
      ) {
        return false;
      }
      if (q) {
        return searchIndex.get(item)?.includes(q);
      }
      return true;
    });
  }, [itemsForActiveTab, selectedCategory, deferredQuery, searchIndex]);

  const sortPresentation = useMemo(() => resolveCatalogSort(filteredItems, preferences.sort, activeTab), [filteredItems, preferences.sort, activeTab]);
  const seriesDateFallback = useMemo(() => resolveCatalogSort(filteredItems, 'added-desc', activeTab).usesUpdatedAt, [filteredItems,activeTab]);
  const sortOptions = useMemo(() => SORT_OPTIONS.filter(([key]) => activeTab === 'series' || !key.startsWith('updated-')).map(([key,label]) => {
    if (seriesDateFallback && key.startsWith('added-')) return [key, key==='added-desc'?'Yeni / güncellenen diziler önce':'Eski / güncellenen diziler önce'] as const;
    return [key,label] as const;
  }), [activeTab,seriesDateFallback]);
  const orderedItems = useMemo(() => sortable ? sortCatalog(filteredItems, sortPresentation.sort) : filteredItems,
    [filteredItems, sortable, sortPresentation.sort]);
  const shelves = useMemo(() => buildDiscoveryShelves(itemsForActiveTab, watchHistory), [itemsForActiveTab, watchHistory]);
  const hasAddedDates = useMemo(() => filteredItems.some(item => Boolean(item.addedAt)), [filteredItems]);



  return (
    <div data-catalog-tab={activeTab} className="flex flex-col w-full max-w-none mx-auto px-3 sm:px-4 lg:px-6 pt-2 pb-28 gap-3.5 select-none">
      {categoryShortcut&&<div className="flex items-center gap-3 rounded-xl bg-[#201f21] p-3"><button type="button" onClick={onExitShortcut} className="rounded-lg bg-[#0566d9] px-4 py-2">← Favorilere dön</button><strong>{categoryShortcut.name}</strong></div>}
      {/* Search Input Bar */}
      <div className="xiptv-catalog-search relative flex items-center rounded-2xl bg-[#1c1b1d] border border-white/5 focus-within:border-[#00f0ff]/40 shadow-md">
        <div className="absolute left-3.5 flex items-center pointer-events-none text-[#b9cacb]">
          <Search className="w-4 h-4 text-[#b9cacb]" />
        </div>
        {isTvMode() ? <button type="button" onClick={event => {rememberOrigin(event.currentTarget);setTvSearchEditing(true);}} className="w-full text-left pl-11 pr-10 py-3 text-sm text-[#e5e1e4]">{searchQuery || "Kanal, film veya dizi ara · OK"}</button> : <input
          className="w-full bg-transparent pl-11 pr-10 py-3 text-[14px] text-[#e5e1e4] placeholder:text-[#849495] focus:outline-none"
          placeholder="Gerçek Kanal, Film veya Dizi Ara..."
          type="text"
          value={searchQuery}
          onChange={(e) => {
            setSearchQuery(e.target.value);
            setVisibleCount(PAGE_CHUNK);
          }}
        />}
        {isTvMode() && tvSearchEditing && <div data-catalog-dialog="true" role="dialog" className="fixed inset-0 z-[120] bg-black/80 flex items-start justify-center p-4"><div className="mt-2 w-full max-w-xl rounded-xl bg-[#201f21] p-4 flex flex-col gap-3"><label htmlFor="tv-catalog-query">Kanal, film veya dizi ara</label><input id="tv-catalog-query" autoFocus value={searchQuery} onChange={e=>{setSearchQuery(e.target.value);setVisibleCount(PAGE_CHUNK);}} onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();setTvSearchEditing(false);}}} className="w-full p-3 rounded-lg bg-[#131315] text-white"/><button onClick={()=>setTvSearchEditing(false)} className="rounded-lg bg-[#0566d9] p-3">Sonuçları göster</button></div></div>}
        {searchQuery && (
          <button
            onClick={() => {
              setSearchQuery('');
              setVisibleCount(PAGE_CHUNK);
            }}
            className="absolute right-3 p-1 rounded-full text-[#b9cacb] hover:text-[#e5e1e4] cursor-pointer"
          >
            <X className="w-4 h-4 text-[#b9cacb]" />
          </button>
        )}
      </div>

      {!categoryShortcut && continueWatching.some(entry=>activeTab==='all'||entry.media.type===activeTab) && (
        <section className="rounded-2xl bg-[#1d272b] border border-[#00f0ff]/20 p-3">
          <h2 className="font-bold text-sm text-[#00f0ff] mb-2">▶ İzlemeye Devam Et</h2>
          <div className="flex gap-3 overflow-x-auto pb-1">
            {continueWatching.filter(entry=>activeTab==='all'||entry.media.type===activeTab).slice(0, 40).map(entry => (
              <button key={entry.id} className="w-32 shrink-0 text-left" onClick={() => onResumeHistory(entry.media)}>
                <div className="relative"><img src={entry.media.poster} alt="" className="w-full h-20 rounded-lg object-cover bg-[#29292c]"/>{entry.media.type === 'movie' && <MovieCollectionBadge media={entry.media as MediaItem}/>}</div>
                <span className="text-xs font-bold line-clamp-2 mt-1">{entry.media.title}</span>
                {entry.media.type==='live'?<span className="block text-xs text-[#00f0ff] mt-2">Canlı yayın</span>:entry.durationSeconds>0?<div className="h-1.5 mt-2 rounded-full bg-white/10 overflow-hidden">
                  <div className="h-full bg-[#00f0ff]" style={{width: Math.min(100, Math.max(0, 100 * entry.positionSeconds / entry.durationSeconds))+'%'}} />
                </div>:<span className="block text-xs text-[#b9cacb] mt-2">İzlemeye devam et</span>}
              </button>
            ))}
          </div>
        </section>
      )}
      {/* Media Type Tabs with Real Server Totals */}
      <div hidden={!!categoryShortcut} style={categoryShortcut?{display:'none'}:undefined} className={`catalog-type-tabs flex items-center gap-1.5 p-1 rounded-full bg-[#1c1b1d] border border-white/5 ${isTvMode()&&!isChildMode?"tv-catalog-tabs-replaced":""}`}>
        <button
          onClick={() => handleTabChange('all')}
          className={`flex-1 py-1.5 px-2 rounded-full font-headline text-xs font-bold transition-all cursor-pointer truncate ${
            activeTab === 'all'
              ? 'bg-[#00f0ff] text-[#00363a] shadow-[0_0_10px_rgba(0,240,255,0.35)]'
              : 'text-[#b9cacb] hover:text-[#e5e1e4]'
          }`}
        >
          Tümü ({serverGrandTotal.toLocaleString('tr-TR')})
        </button>
        <button
          onClick={() => handleTabChange('live')}
          className={`flex-1 py-1.5 px-2 rounded-full font-headline text-xs font-bold transition-all cursor-pointer truncate ${
            activeTab === 'live'
              ? 'bg-[#00f0ff] text-[#00363a] shadow-[0_0_10px_rgba(0,240,255,0.35)]'
              : 'text-[#b9cacb] hover:text-[#e5e1e4]'
          }`}
        >
          Canlı ({serverLiveTotal.toLocaleString('tr-TR')})
        </button>
        <button
          onClick={() => handleTabChange('movie')}
          className={`flex-1 py-1.5 px-2 rounded-full font-headline text-xs font-bold transition-all cursor-pointer truncate ${
            activeTab === 'movie'
              ? 'bg-[#00f0ff] text-[#00363a] shadow-[0_0_10px_rgba(0,240,255,0.35)]'
              : 'text-[#b9cacb] hover:text-[#e5e1e4]'
          }`}
        >
          Film ({serverMovieTotal.toLocaleString('tr-TR')})
        </button>
        <button
          onClick={() => handleTabChange('series')}
          className={`flex-1 py-1.5 px-2 rounded-full font-headline text-xs font-bold transition-all cursor-pointer truncate ${
            activeTab === 'series'
              ? 'bg-[#00f0ff] text-[#00363a] shadow-[0_0_10px_rgba(0,240,255,0.35)]'
              : 'text-[#b9cacb] hover:text-[#e5e1e4]'
          }`}
        >
          Dizi ({serverSeriesTotal.toLocaleString('tr-TR')})
        </button>
      </div>

      {!isCatalogLoading && activeTab !== 'live' && !searchQuery.trim() && selectedCategory === 'Tümü' && <>
        <button onClick={event => {rememberOrigin(event.currentTarget);setDecisionOpen(true);}} className="rounded-2xl border border-[#00f0ff]/35 p-4 bg-[#00f0ff]/5 text-left flex items-center gap-3 min-h-20" aria-label="Karar veremiyorum">
          <Dices size={28} className="text-[#00f0ff] shrink-0"/><span><span className="block font-bold text-[#00f0ff]">Bu akşam ne izlesek?</span><span className="block text-xs text-[#b9cacb] mt-1">Karar veremiyorum · Kataloğundan 3 seçenek</span></span>
        </button>
        <FollowingShelf profile={profileId} catalog={visibleCatalog} playlist={activePlaylist} onOpen={(item,season,episode) => onOpenFollowed ? onOpenFollowed(item,season,episode) : onOpenSeriesDetail(item)}/>
      </>}
      {decisionOpen && <DecisionModal catalog={visibleCatalog} history={watchHistory} onClose={() => setDecisionOpen(false)} onInfo={item => {setDecisionOpen(false);onOpenTmdbInfo(item);}} onPlay={item => {setDecisionOpen(false);item.type==='series'?onOpenSeriesDetail(item):onPlayMedia(item);}}/>}
      {!isCatalogLoading && activeTab !== 'live' && !searchQuery.trim() && selectedCategory === 'Tümü' && shelves.map(shelf => (
        <section key={shelf.title} className="catalog-shelf min-w-0" aria-label={shelf.title}>
          <div className="flex items-center gap-2 mb-1"><Sparkles size={17} className="text-[#00f0ff]"/><h2 className="font-bold text-base">{shelf.title}</h2></div>
          <p className="text-[11px] text-[#849495] mb-3">{shelf.subtitle}</p>
          <div className="tv-aligned-shelf flex items-start gap-3 overflow-x-auto pb-3 snap-x">
            {shelf.items.map(item => <button type="button" key={item.id} onClick={() => item.type === 'series' ? onOpenSeriesDetail(item) : onOpenTmdbInfo(item)}
              className="tv-shelf-card relative shrink-0 w-[32vw] sm:w-36 lg:w-44 snap-start text-left group" aria-label={`${item.title} keşfet`}>
              <div className="relative aspect-[2/3] rounded-xl overflow-hidden bg-[#29292c]">
                <CatalogPoster media={item} className="w-full h-full object-cover group-hover:scale-105 transition-transform" />
                {item.type === 'movie' && <MovieCollectionBadge media={item}/>}
                {shelf.badge && <span className="absolute bottom-0 inset-x-0 px-2 py-1 bg-[#00f0ff] text-[#00363a] font-bold text-[10px] text-center">{shelf.badge}</span>}
              </div>
              <span className="tv-shelf-title block text-xs font-bold mt-1.5 line-clamp-2">{item.title}</span>
            </button>)}
          </div>
        </section>
      ))}

      {isTvMode()&&<p className="tv-catalog-hint">OK: Aç · Uzun OK: Seçenekler</p>}
      {/* Kategori çipleri ve tüm alt kategorileri açan menü */}
      {!categoryShortcut && categoriesForTab.length > 0 && (
        <div className="flex items-center gap-2 min-w-0">
          <div data-tv-category-row="true" className="flex-1 min-w-0 flex items-center gap-1.5 overflow-x-auto no-scrollbar py-1">
            {categoriesForTab.map((cat) => (
              <button
                key={cat.name}
                onClick={() => handleCategorySelect(cat.name)}
                className={`shrink-0 px-3 py-1.5 rounded-full text-xs font-headline font-semibold transition-all cursor-pointer flex items-center gap-1.5 ${selectedCategory === cat.name ? 'bg-[#0566d9] text-white shadow-[0_0_8px_rgba(5,102,217,0.4)]' : 'bg-[#201f21] text-[#b9cacb] hover:text-[#e5e1e4] border border-white/5'}`}
              >
                <span className="truncate max-w-[180px]"><span className="theme-category-icon" aria-hidden="true">{categoryIcon(cat.name)} </span>{cat.name}</span>
                <span className={`text-[10px] px-1.5 py-0.2 rounded-full font-mono ${selectedCategory === cat.name ? 'bg-white/20 text-white' : 'bg-[#2a2a2c] text-[#849495]'}`}>{cat.count.toLocaleString('tr-TR')}</span>
              </button>
            ))}
          </div>
          <button type="button" onClick={event => { rememberOrigin(event.currentTarget); setIsCategoryMenuOpen(true); setCategorySearch(''); setCategorySearchOpen(false);setCategorySortOpen(false); }} data-tv-category-tool="true" aria-label="Alt kategorileri listele" title="Alt kategorileri listele" className="shrink-0 w-10 h-10 rounded-xl bg-[#201f21] border border-white/10 text-[#00f0ff] flex items-center justify-center hover:bg-[#2a2a2c]">
            <ListFilter className="w-5 h-5" />
          </button>
          {sortable && <button type="button" onClick={event => {rememberOrigin(event.currentTarget);setOpenTools(openTools === 'sort' ? null : 'sort');}} data-tv-category-tool="true" aria-label="İçerikleri sırala" aria-expanded={openTools === 'sort'} title="İçerikleri sırala" className="shrink-0 min-h-10 px-2 rounded-xl bg-[#201f21] border border-[#00f0ff]/30 text-[#00f0ff] flex items-center gap-1.5 text-xs font-bold"><ArrowDownUp size={18}/><span className="hidden min-[400px]:inline">Sırala</span></button>}
          <button type="button" onClick={event => {rememberOrigin(event.currentTarget);setOpenTools(openTools === 'view' ? null : 'view');}} data-tv-category-tool="true" aria-label="Katalog görünümü" aria-expanded={openTools === 'view'} title="Katalog görünümü" className="shrink-0 w-10 h-10 rounded-xl bg-[#201f21] border border-white/10 text-[#00f0ff] flex items-center justify-center"><LayoutGrid size={18}/></button>
        </div>
      )}
      {sortable && <p className="text-[11px] text-[#849495] -mt-1" aria-live="polite">
        {sortPresentation.label} · {VIEW_OPTIONS.find(([key]) => key === preferences.view)?.[1]}
        {sortPresentation.usesUpdatedAt && ' · Sağlayıcı eklenme tarihi vermiyor; dizilerin son güncellenme tarihi kullanılıyor.'}
        {sortPresentation.sort.startsWith('updated-') && !sortPresentation.usesUpdatedAt && ' · Dizinin son güncellenme tarihi; yeni bölüm eklenmesi de bu tarihi değiştirebilir.'}
        {sortPresentation.sort.startsWith('added-') && !hasAddedDates && ' · Eklenme tarihi yok; sağlayıcı sırası korunuyor. Kataloğu yenileyerek tarihleri alabilirsin.'}
      </p>}
      {openTools && <div className="fixed inset-0 z-[110] bg-black/70 flex items-end sm:items-center justify-center sm:p-4" onClick={() => setOpenTools(null)}>
        <section data-catalog-dialog="true" role="dialog" aria-modal="true" aria-label={openTools === 'sort' ? 'İçerik sıralaması' : 'Katalog görünümü'} onClick={event => event.stopPropagation()} className="w-full sm:max-w-md max-h-[88dvh] overflow-auto rounded-t-3xl sm:rounded-3xl bg-[#171719] border border-white/10 p-4 pb-8">
          <div className="flex items-center justify-between mb-3"><h2 className="font-bold text-base">{openTools === 'sort' ? 'İçerikleri sırala' : 'Katalog görünümü'}</h2><button autoFocus type="button" onClick={() => setOpenTools(null)} aria-label="Seçenekleri kapat" className="min-h-10 min-w-10 flex items-center justify-center"><X size={20}/></button></div>
          <p className="text-xs text-[#b9cacb] mb-3">Seçimin bu profil ve içerik türü için ayrı hatırlanır.{openTools === 'sort' ? ' Film ve Dizi sekmelerinde, tüm alt kategorilerde uygulanır. Tarihi veya puanı olmayanlar sonda gösterilir.' : ''}</p>
          {(openTools === 'sort' ? sortOptions : VIEW_OPTIONS).map(([key, label]) => <button type="button" key={key} aria-pressed={key === (openTools === 'sort' ? (sortPresentation.usesUpdatedAt ? preferences.sort : sortPresentation.sort) : preferences.view)}
            onClick={() => openTools === 'sort' ? updatePreferences({ sort: key as CatalogSort }) : updatePreferences({ view: key as CatalogView })}
            className="w-full min-h-12 flex items-center justify-between gap-3 px-3 py-3 mb-1 rounded-xl bg-white/5 text-left text-sm">
            {label}{key === (openTools === 'sort' ? (sortPresentation.usesUpdatedAt ? preferences.sort : sortPresentation.sort) : preferences.view) && <Check size={18} className="text-[#00f0ff]"/>}
          </button>)}
          {openTools === 'sort' && <p className="text-[11px] text-[#849495] mt-3">Puanlar sağlayıcının bildirdiği 10 üzerinden puanlardır; IMDb kaynağı doğrulanmış değildir. Eklenme tarihi ile yapım yılı farklıdır.</p>}
        </section>
      </div>}

      {isCategoryMenuOpen && (
        <div className="fixed inset-0 z-[100] bg-black/75 flex items-end sm:items-center justify-center p-0 sm:p-4" onClick={() => setIsCategoryMenuOpen(false)}>
          <section data-catalog-dialog="true" role="dialog" aria-modal="true" aria-label="Alt kategoriler" onClick={(e) => e.stopPropagation()} className="w-full max-w-xl max-h-[88dvh] flex flex-col rounded-t-3xl sm:rounded-3xl bg-[#151517] border border-white/10 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-white/10 flex items-center justify-between gap-3">
              <div className="min-w-0"><h2 className="text-base font-bold text-[#e5e1e4]">Alt Kategoriler</h2><p className="text-xs text-[#849495] mt-1">{activeTab === 'all' ? 'Tüm içerikler' : activeTab === 'live' ? 'Canlı TV' : activeTab === 'movie' ? 'Filmler' : 'Diziler'} · {searchedCategories.length.toLocaleString('tr-TR')} kategori</p></div>
              <div className="flex items-center gap-2">{isTvMode()&&<><button type="button" aria-label="Alt kategori ara" onClick={()=>setCategorySearchOpen(v=>!v)} className="w-9 h-9 rounded-full bg-[#252527] flex items-center justify-center"><Search size={17}/></button><button type="button" aria-label="Alt kategorileri sırala" onClick={()=>setCategorySortOpen(v=>!v)} className="w-9 h-9 rounded-full bg-[#252527] flex items-center justify-center"><ArrowDownUp size={17}/></button></>}<button type="button" onClick={() => setIsCategoryMenuOpen(false)} className="w-9 h-9 rounded-full bg-[#252527] text-[#e5e1e4] flex items-center justify-center" aria-label="Menüyü kapat"><X className="w-5 h-5" /></button></div>
            </div>
            {(!isTvMode()||categorySearchOpen||categorySortOpen)&&<div className="p-4 flex flex-col gap-3">
              {(!isTvMode()||categorySearchOpen)&&<div className="relative"><Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-[#849495]" /><input autoFocus={isTvMode()&&categorySearchOpen} value={categorySearch} onChange={(e) => setCategorySearch(e.target.value)} placeholder="Alt kategori ara..." className="w-full bg-[#222224] border border-white/10 rounded-xl py-3 pl-10 pr-3 text-sm text-[#e5e1e4] outline-none focus:border-[#00f0ff]/50" /></div>}
              {(!isTvMode()||categorySortOpen)&&<label className="text-xs text-[#b9cacb] flex flex-col gap-1.5">Sıralama
                <select value={categorySort} onChange={(e) => setCategorySort(e.target.value as typeof categorySort)} className="w-full bg-[#222224] border border-white/10 rounded-xl px-3 py-2.5 text-sm text-[#e5e1e4] outline-none">
                  <option value="az">Alfabetik (A–Z)</option><option value="za">Alfabetik (Z–A)</option><option value="oldest">En eski içerik önce</option><option value="newest">En yeni içerik önce</option>
                </select>
              </label>}
            </div>}
            <div className="overflow-y-auto px-4 pt-2 pb-5 min-h-0">
              {searchedCategories.length ? searchedCategories.map((cat) => (
                <div key={cat.name} className="flex items-center gap-2"><button type="button" onClick={() => { handleCategorySelect(cat.name); setIsCategoryMenuOpen(false); }} className={`w-full flex items-center justify-between gap-3 px-3 py-3 mb-1 rounded-xl text-left border ${selectedCategory === cat.name ? 'bg-[#00f0ff]/10 border-[#00f0ff]/40 text-[#00f0ff]' : 'bg-[#202022] border-white/5 text-[#e5e1e4]'}`}>
                  <span className="text-sm break-words">{cat.name}</span><span className="shrink-0 text-xs font-mono text-[#849495]">{cat.count.toLocaleString('tr-TR')}</span>
                </button>{!isChildMode&&activePlaylist&&cat.name!=="Tümü"&&<button type="button" aria-label={favoriteCategory(cat.name)?"Favori kategoriden çıkar":"Favori kategoriye ekle"} aria-pressed={favoriteCategory(cat.name)} onClick={()=>setCategoryFavorites(toggleCategoryFavorite(profileId,{playlistId:activePlaylist.id,tab:activeTab,name:cat.name}))} className="shrink-0 w-9 h-9 rounded-full bg-[#252527] flex items-center justify-center text-[#ffb4ab]"><Heart size={15} fill={favoriteCategory(cat.name)?"currentColor":"none"}/></button>}</div>
              )) : <p className="text-center text-sm text-[#849495] py-8">Aramanla eşleşen kategori bulunamadı.</p>}
            </div>
          </section>
        </div>
      )}

      {/* Empty State */}
      {isCatalogLoading ? (
        <div className="flex flex-col items-center justify-center p-8 bg-[#1c1b1d] rounded-2xl border border-white/5 text-center my-4 gap-3">
          <div className="text-xs text-[#b9cacb]">Katalog yükleniyor…</div>
        </div>
      ) : catalog.length === 0 ? (
        <div className="flex flex-col items-center justify-center p-8 bg-[#1c1b1d] rounded-2xl border border-white/5 text-center my-4 gap-3">
          <div className="w-14 h-14 rounded-full bg-[#2a2a2c] flex items-center justify-center text-[#849495]">
            <Tv className="w-7 h-7 text-[#849495]" />
          </div>
          <h3 className="font-headline text-base font-bold text-[#e5e1e4]">
            {isChildMode?'Bu kategoride izin verilen içerik yok':'Kanal Listesi Bulunamadı'}
          </h3>
          <p className="text-xs text-[#b9cacb] max-w-xs leading-relaxed">
            Seçili playlist için IPTV kataloğu bu cihazda henüz oluşturulamadı.
          </p>
          {activePlaylist?.errorMessage && <p role="alert" className="text-xs text-[#ffb4ab] p-3 max-w-sm bg-[#401f24] rounded-xl break-words">
            Hata: {activePlaylist.errorMessage}
          </p>}
          {onRetryCatalog && activePlaylist && <button onClick={onRetryCatalog}
            className="px-4 py-2 rounded-full bg-[#00f0ff] text-[#00363a] font-headline text-xs font-bold">
            Kataloğu Tekrar İndir
          </button>}
          <button
            onClick={categoryShortcut?onExitShortcut:onBackToPlaylists}
            className="px-4 py-2 rounded-full bg-[#00f0ff] text-[#00363a] font-headline text-xs font-bold shadow-[0_0_10px_rgba(0,240,255,0.4)] cursor-pointer active:scale-95"
          >
            {categoryShortcut?'Favorilere dön':'Playlistlere Geri Dön'}
          </button>
        </div>
      ) : filteredItems.length === 0 ? (
        <div className="flex flex-col items-center justify-center p-8 bg-[#1c1b1d] rounded-2xl border border-white/5 text-center my-4 gap-2">
          <Sparkles className="w-8 h-8 text-[#849495]" />
          <span className="text-xs text-[#b9cacb]">
            "{searchQuery || selectedCategory}" kriterine uygun içerik bulunamadı
          </span>
          <button
            onClick={() => {
              if(!categoryShortcut)setSelectedCategory('Tümü');
              setSearchQuery('');
            }}
            className="mt-2 text-xs text-[#00f0ff] hover:underline cursor-pointer"
          >
            Filtreleri Temizle
          </button>
        </div>
      ) : (
        <>
          <div ref={gridStart} className="scroll-mt-20"><h2 className="text-sm font-bold mb-2">{sortable ? `Katalog · ${sortPresentation.label}` : 'İçerikler'}</h2>
          <VirtualCatalogGrid items={orderedItems} view={preferences.view} getKey={item => item.id} render={item => <CatalogMediaCard item={item} view={preferences.view} isChildMode={isChildMode}
              onPlay={item => { if(item.type==='live') { const list=orderedItems.filter(x=>x.type==='live'); const index=list.findIndex(x=>x.id===item.id); const start=Math.max(0,index-100); onPlayMedia({...item,nativeLiveQueue:list.slice(start,start+201).map(x=>({id:x.id,title:x.title,streamUrl:x.streamUrl})),nativeLiveIndex:index-start} as MediaItem); } else onPlayMedia(item); }} onSeries={onOpenSeriesDetail} onInfo={onOpenTmdbInfo} onEpg={onOpenEpgGuide}
              onDownload={onDownloadMedia} onSchedule={onScheduleMedia} onFavorite={onToggleFavorite}/>}/>
          </div>
          <p className="text-center text-xs text-[#849495] py-3">{orderedItems.length.toLocaleString('tr-TR')} içerik · Kaydırarak keşfet</p>
        </>
      )}
    </div>
  );
};

