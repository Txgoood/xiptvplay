import {profileTheme,menuIcon} from './services/profileThemes';
import type {CategoryFavorite} from './services/categoryFavorites';
import {detectInterfaceMode} from './services/interfaceMode';
import { createContentFilter } from './services/smartTrFilter';
import { isTvMode } from './services/tvNavigation';
import { CastModal } from './components/screens/CastModal';
import { NativeCast, EMPTY_CAST, supportsNativeCast, castMediaRequest, stopLocalPlayback, type CastState } from './services/nativeCast';
import { CloudSyncController } from './services/cloudSync';
import { DeviceProfileAccess } from './services/deviceProfileAccess';
import { useState, useEffect, useMemo, useRef, lazy, Suspense } from 'react';
import { ScreenType, AppMode, Playlist, DownloadItem, MediaItem, SeriesEpisode } from './types';
import { INITIAL_STATS } from './data/mockData';
import { StorageService } from './services/storage';
import { IptvService } from './services/iptvService';
import { XtreamClientService } from './services/xtreamClient';
import { M3UParserService } from './services/m3uParser';
import { Header } from './components/Header';
import { BottomNav } from './components/BottomNav';
import { OnboardingScreen } from './components/screens/OnboardingScreen';
import { PlaylistsScreen } from './components/screens/PlaylistsScreen';
import { AddPlaylistModal } from './components/screens/AddPlaylistModal';
import { DownloadsScreen } from './components/screens/DownloadsScreen';
import { CatalogScreen } from './components/screens/CatalogScreen';
import { FavoritesScreen } from './components/screens/FavoritesScreen';
import { SettingsScreen } from './components/screens/SettingsScreen';
import { SeriesDetailModal } from './components/screens/SeriesDetailModal';
import { TmdbInfoModal } from './components/screens/TmdbInfoModal';
import { EpgGuideModal } from './components/screens/EpgGuideModal';
import { WatchHistoryScreen } from './components/screens/WatchHistoryScreen';
import { ScheduleDownloadModal } from './components/screens/ScheduleDownloadModal';
import { ScheduleService, ScheduledDownload } from './services/downloadSchedule';
import { WatchHistoryEntry, WatchHistoryService } from './services/watchHistory';
import { FamilyProfilesModal } from './components/screens/FamilyProfilesModal';
import { CloudBackupModal } from './components/screens/CloudBackupModal';
import { FamilyConfiguration, FamilyProfile, FamilyProfilesService } from './services/familyProfiles';
const VideoPlayerModal = lazy(()=>import('./components/player/VideoPlayerModal').then(module=>({default:module.VideoPlayerModal})));
import { PrdHub } from './components/prd/PrdHub';
import { Info, Search as SearchIcon, PlayCircle, X as CloseIcon } from 'lucide-react';
import { Filesystem, Directory } from '@capacitor/filesystem';
import { Capacitor, registerPlugin } from '@capacitor/core';
import { DownloadNotifications } from './services/downloadNotifications';

// Run before React initializes playlists or automatic Drive restore starts.
if (Capacitor.getPlatform() === 'android') StorageService.initializeAndroidPlaylists();

export default function App() {
  const [categoryShortcut,setCategoryShortcut]=useState<CategoryFavorite|null>(null);
  const [tvTabRequest,setTvTabRequest]=useState<{tab:'all'|'live'|'movie'|'series';seq:number}|null>(null);
  const [tvActiveTab,setTvActiveTab]=useState<'all'|'live'|'movie'|'series'>('live');
  useEffect(()=>{
    const resume=()=>{if(document.visibilityState==='visible')void CloudSyncController.restore();};
    void CloudSyncController.restore();
    window.addEventListener('online',resume);
    document.addEventListener('visibilitychange',resume);
    return ()=>{window.removeEventListener('online',resume);document.removeEventListener('visibilitychange',resume);};
  },[]);
  const [appMode, setAppMode] = useState<AppMode>('app');
  const [currentScreen, setCurrentScreen] = useState<ScreenType>(() => {
    const config=FamilyProfilesService.get();
    const id=DeviceProfileAccess.startup(config);
    return config?.profiles.find(p=>p.id===id)?.kind==='child'||(isTvMode()&&StorageService.getPlaylists().length>0)?'catalog':'playlists';
  });
  useEffect(()=>{if(currentScreen!=='catalog')setCategoryShortcut(null);},[currentScreen]);
  const tvRecovery = useRef<ScreenType|null>(null);
  const tvStartupChecked = useRef(new Set<string>());
  const tvHistory = useRef<ScreenType[]>([]);
  const tvPrevious = useRef(currentScreen);
  const tvReturning = useRef(false);
  useEffect(() => {
    if ((!isTvMode() && detectInterfaceMode()!=='tv') || tvPrevious.current === currentScreen) return;
    if (!tvReturning.current) tvHistory.current.push(tvPrevious.current);
    tvReturning.current = false;
    tvPrevious.current = currentScreen;
  }, [currentScreen]);
  const [userEmail, setUserEmail] = useState<string | null>(null);

  // Persistent Application Data States (Clean Empty Initial States)
  const [stats, setStats] = useState(INITIAL_STATS);
  // Android reports real internal storage capacity and available bytes.
  // The UI must never infer free space from the app's download list.
  useEffect(() => {
    if (!Capacitor.isNativePlatform()) return;
    const disk = registerPlugin<{
      getStorageStats(): Promise<{ totalBytes: number; freeBytes: number }>;
    }>('DownloadFiles');
    let active = true;
    const updateStorage = async () => {
      try {
        const data = await disk.getStorageStats();
        const total = Number(data.totalBytes);
        const free = Number(data.freeBytes);
        if (!active || !Number.isFinite(total) || !Number.isFinite(free) || total <= 0) return;
        const gb = 1024 ** 3;
        setStats(previous => ({
          ...previous,
          totalStorageGb: total / gb,
          freeStorageGb: Math.max(0, Math.min(free, total)) / gb,
        }));
      } catch (error) {
        console.warn('[Storage] Android depolama bilgisi okunamadı:', error);
      }
    };
    void updateStorage();
    const onResume = () => { if (document.visibilityState === 'visible') void updateStorage(); };
    document.addEventListener('visibilitychange', onResume);
    return () => { active = false; document.removeEventListener('visibilitychange', onResume); };
  }, []);

  const [playlists, setPlaylists] = useState<Playlist[]>(() => StorageService.getPlaylists());
  const [downloads, setDownloads] = useState<DownloadItem[]>(() => StorageService.getDownloads());
  const [scheduledDownloads, setScheduledDownloads] = useState<ScheduledDownload[]>([]);
  const [scheduleSelection, setScheduleSelection] = useState<MediaItem[]>([]);
  // Track imported IDs so frequent UI polling never rechecks or resurrects
  // already imported/deleted native scheduled downloads.
  const importedScheduledIdsRef = useRef<Set<string>>(
    new Set(StorageService.getDownloads().filter(d => d.id.startsWith('sched-')).map(d => d.id))
  );
  const scheduleRefreshBusyRef = useRef(false);
  const refreshScheduled = async () => {
    if (scheduleRefreshBusyRef.current) return;
    scheduleRefreshBusyRef.current = true;
    try {
    const jobs = await ScheduleService.list();
    setScheduledDownloads(prev => JSON.stringify(prev) === JSON.stringify(jobs) ? prev : jobs);
    // A completed native job is also a regular offline item, even if the
    // app was closed during the scheduled download.
    const completed = jobs.filter(j => j.status === 'completed' && j.path && !importedScheduledIdsRef.current.has(j.id));
    if (!completed.length) return;
    const resolved = await Promise.all(completed.map(async job => {
      try {
        const stat = await Filesystem.stat(job.path!.startsWith('file://') ? {path:job.path!} : { path: job.path!, directory: Directory.Data });
        const uri = job.path!.startsWith('file://') ? {uri:job.path!} : await Filesystem.getUri({ path: job.path!, directory: Directory.Data });
        return { job, bytes: Number(stat.size || job.bytes || 0), fileUri: uri.uri };
      } catch { return null; }
    }));
    setDownloads(prev => {
      const existing = new Set(prev.map(d => d.id));
      const additions: DownloadItem[] = resolved.filter((row): row is NonNullable<typeof row> => Boolean(row))
        .filter(({job}) => !existing.has(job.id))
        .map(({job,bytes,fileUri}) => ({
          id: job.id, mediaId: job.mediaId, playlistId: job.playlistId,
          title: job.title, subtitle: (job.category || 'Zamanlanmış') + ' • İndirildi',
          type: job.mediaType || 'movie', resolutionBadge: job.resolution || 'HD',
          totalSizeGb: bytes / 1e9, downloadedGb: bytes / 1e9,
          speedMbps: 0, eta: 'Tamamlandı', progressPercent: 100,
          status: 'completed' as const, statusLabel: 'Tamamlandı', source: 'scheduled' as const,
          poster: job.poster || '', streamUrl: job.url, rawStreamUrl: job.url,
          offlinePath: job.path, fileUri,
          seriesTitle: job.seriesTitle, seasonNumber: job.seasonNumber,
          episodeNumber: job.episodeNumber, episodeTitle: job.episodeTitle,
        }));
      // Import exactly once, even when completed tasks stay in native storage.
      for (const row of resolved) if (row) importedScheduledIdsRef.current.add(row.job.id);
      return additions.length ? [...additions, ...prev] : prev;
    });
    } finally {
      scheduleRefreshBusyRef.current = false;
    }
  };
  useEffect(() => {
    if (document.visibilityState === 'visible') void refreshScheduled();
    // Foreground Downloads screen follows the native background worker live.
    // Other screens only need occasional synchronization.
    const id = window.setInterval(() => {
      if (document.visibilityState === 'visible') void refreshScheduled();
    }, currentScreen === 'downloads' ? 2000 : 15000);
    const onVisible = () => { if (document.visibilityState === 'visible') void refreshScheduled(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => { window.clearInterval(id); document.removeEventListener('visibilitychange', onVisible); };
  }, [currentScreen]);

  const [favoriteItems, setFavoriteItems] = useState<MediaItem[]>(() => StorageService.getFavoriteItems());

  // Active Selected Playlist and Its Loaded Items
  const [activePlaylist, setActivePlaylist] = useState<Playlist | null>(() => StorageService.selectedPlaylist(playlists));
  const [catalogItems, setCatalogItems] = useState<MediaItem[]>([]);
  const [tmdbInfoItem, setTmdbInfoItem] = useState<MediaItem | null>(null);
  const [epgGuideItem, setEpgGuideItem] = useState<MediaItem | null>(null);
  const [isCatalogLoading, setIsCatalogLoading] = useState(false);
  const autoRefreshAttemptedRef = useRef<Set<string>>(new Set());
  const refreshingPlaylistIdsRef = useRef<Set<string>>(new Set());
  const catalogQueueRef = useRef<Promise<void>>(Promise.resolve());
  // The Drive merge can import a playlist between React renders. Always
  // resolve refresh actions from the latest local source of truth.
  const playlistsRef = useRef(playlists);
  playlistsRef.current = playlists;
  const activePlaylistRef = useRef(activePlaylist);
  activePlaylistRef.current = activePlaylist;

  // Modals & Player State
  const [isAddModalOpen, setIsAddModalOpen] = useState(false);
  const [addModalType, setAddModalType] = useState<'xtream' | 'm3u'>('xtream');
  const historyPlayRequestRef = useRef(0);
  const [activePlayerMedia, setActivePlayerMedia] = useState<MediaItem | DownloadItem | null>(null);
  // Central history hook also covers TMDB, EPG, offline playback and automatic selections.
  useEffect(() => {
    if (!activePlayerMedia) return;
    const profileId = profileRef.current;
    setWatchHistory(WatchHistoryService.record(profileId, activePlayerMedia));
  }, [activePlayerMedia?.id]);
  const [selectedSeriesItem, setSelectedSeriesItem] = useState<MediaItem | null>(null);
  const [catalogTargetSeason, setCatalogTargetSeason] = useState<number | undefined>(undefined);

  // Cast, Search & Profile Modals
  const [isCastOpen, setIsCastOpen] = useState(false);
  const [castState, setCastState] = useState<CastState>(EMPTY_CAST);
  const isCastConnected = castState.connected;
  const [castCandidate,setCastCandidate] = useState<MediaItem|null>(null);
  const updateCast = (state:CastState) => setCastState(old=>JSON.stringify(old)===JSON.stringify(state)?old:state);
  useEffect(()=>{
    if(!supportsNativeCast())return;
    let alive=true;let listener: {remove:()=>Promise<void>}|undefined;let polling=false;
    NativeCast.addListener('castState',state=>{if(alive)updateCast(state);}).then(handle=>{if(alive)listener=handle;else void handle.remove();});
    const poll=async()=>{if(polling||document.visibilityState!=='visible')return;polling=true;try{const state=await NativeCast.status();if(alive)updateCast(state);}catch{}finally{polling=false;}};
    void poll();const timer=setInterval(()=>void poll(),5000);
    return()=>{alive=false;clearInterval(timer);void listener?.remove();};
  },[]);
  const sendToTv = async(item:MediaItem) => {
    const request=castMediaRequest(item);
    if(activePlayerMedia&&supportsNativeCast())await stopLocalPlayback();
    setActivePlayerMedia(null);
    // Yerel oynatıcı kapanmadan TV'yi başlatmak tek bağlantılı sağlayıcıyı kilitleyebilir.
    await new Promise(resolve=>setTimeout(resolve,350));
    updateCast(await NativeCast.loadMedia(request));setCastCandidate(item);
  };
  const [isSearchOpen, setIsSearchOpen] = useState(false);
  const [globalSearchTerm, setGlobalSearchTerm] = useState('');
  const [isProfileOpen, setIsProfileOpen] = useState(false);
  const [isCloudBackupOpen, setIsCloudBackupOpen] = useState(false);
  const [familyConfiguration, setFamilyConfiguration] = useState<FamilyConfiguration | null>(() => FamilyProfilesService.get());
  // Device-local opt-in may resume the last authenticated adult; child sessions stay restricted.
  const [currentProfileId, setCurrentProfileId] = useState<string | null>(() => DeviceProfileAccess.startup(FamilyProfilesService.get()));
  const [familyDialogMode, setFamilyDialogMode] = useState<'setup' | 'manage' | null>(null);
  const [profileFavorites, setProfileFavorites] = useState<MediaItem[]>([]);
  const readProfileFavorites = (profileId: string): MediaItem[] => {
    if (profileId === 'parent') return StorageService.getFavoriteItems();
    try {
      const primary = localStorage.getItem('xiptvplay_profile_favorites_v1_' + profileId);
      // Preserve existing child favorites when migrating the original 'child' profile.
      const raw = primary ?? (profileId === 'child' ? localStorage.getItem('xiptvplay_child_favorite_items_v1') : null);
      const parsed = JSON.parse(raw || '[]');
      return Array.isArray(parsed) ? parsed : [];
    } catch { return []; }
  };
  const activeFamilyProfile = familyConfiguration?.profiles.find(p => p.id === currentProfileId) || null;
  const historyProfileId = currentProfileId || 'parent';
  const [watchHistory, setWatchHistory] = useState<WatchHistoryEntry[]>(() => WatchHistoryService.read('parent'));
  const profileRef = useRef(historyProfileId);
  profileRef.current = historyProfileId;
  useEffect(() => { setWatchHistory(WatchHistoryService.read(historyProfileId)); }, [historyProfileId]);
  // Drive synchronization changes persistent records outside the React state.
  // Refresh the visible profile after remote events have been merged.
  useEffect(() => {
    const onCloudChange = () => {
      playlistsRef.current = StorageService.getPlaylists();
      setFavoriteItems(StorageService.getFavoriteItems());
      setProfileFavorites(historyProfileId === 'parent' ? [] : readProfileFavorites(historyProfileId));
      setWatchHistory(WatchHistoryService.read(historyProfileId));
      const syncedPlaylists = StorageService.getPlaylists();
      setPlaylists(syncedPlaylists);
      setActivePlaylist(prev => prev ? (syncedPlaylists.find(p => p.id === prev.id) || syncedPlaylists[0] || null) : syncedPlaylists[0] || null);
      // Newly imported connections need a local catalog fetch. Process one
      // at a time instead of flooding the IPTV provider with many requests.
      void (async () => {
        for (const imported of syncedPlaylists) {
          if (StorageService.getPlaylistItems(imported.id).length ||
              autoRefreshAttemptedRef.current.has(imported.id)) continue;
          const persisted = await StorageService.loadPlaylistItemsPersistent(imported.id);
          if (persisted?.length) continue;
          autoRefreshAttemptedRef.current.add(imported.id);
          await handleRefreshPlaylist(imported.id);
        }
      })();
      const syncedFamily = FamilyProfilesService.get();
      setFamilyConfiguration(syncedFamily);
    };
    window.addEventListener('xiptv-cloud-data-changed', onCloudChange);
    return () => window.removeEventListener('xiptv-cloud-data-changed', onCloudChange);
  }, [historyProfileId]);
  const isChildProfile = activeFamilyProfile?.kind === 'child';
  const visualTheme=profileTheme(activeFamilyProfile);
  useEffect(()=>{document.documentElement.dataset.xiptvTheme=visualTheme;return()=>{delete document.documentElement.dataset.xiptvTheme;};},[visualTheme]);
  const isAdminProfile = !familyConfiguration || historyProfileId === 'parent';
  const canAccessMedia = (item: MediaItem): boolean => !isChildProfile || FamilyProfilesService.allows(activeFamilyProfile, item);
  const activeFavoriteItems = historyProfileId === 'parent' ? favoriteItems : profileFavorites;
  useEffect(() => {
    setProfileFavorites(historyProfileId === 'parent' ? [] : readProfileFavorites(historyProfileId));
  }, [historyProfileId]);
  const childVisibleCatalog = useMemo(() => isChildProfile
    ? catalogItems.filter(item => FamilyProfilesService.allows(activeFamilyProfile, item))
    : catalogItems, [catalogItems, currentProfileId, familyConfiguration]);
  const selectFamilyProfile = (profile: FamilyProfile) => {
    setActivePlayerMedia(null);
    setSelectedSeriesItem(null);
    setTmdbInfoItem(null);
    setEpgGuideItem(null);
    setIsSearchOpen(false);
    setIsAddModalOpen(false);
    setIsProfileOpen(false);
    setAppMode('app');
    setCurrentScreen(profile.kind === 'child' || (isTvMode() && playlists.length>0) ? 'catalog' : 'playlists');
    if(familyConfiguration)DeviceProfileAccess.remember(profile,familyConfiguration);
    if(profile.kind==='child'&&supportsNativeCast()){void NativeCast.disconnect().catch(()=>{});setCastCandidate(null);}
    setCurrentProfileId(profile.id);
    setFamilyDialogMode(null);
  };
  const startFamilySetup = () => {
    if (!isAdminProfile) return;
    setIsProfileOpen(false);
    setFamilyDialogMode(familyConfiguration ? 'manage' : 'setup');
  };
  const safePlay = (item: MediaItem) => {
    historyPlayRequestRef.current += 1;
    if (canAccessMedia(item)) { setWatchHistory(WatchHistoryService.record(historyProfileId, item)); setCastCandidate(item); if(isCastConnected&&!isChildProfile){void sendToTv(item).then(()=>showToast('Yayın TV’ye gönderildi.')).catch(error=>showToast(error.message));}else setActivePlayerMedia(item); }
    else showToast('Bu içerik çocuk profili için izinli değil.');
  };

  // Toast System
  const [toast, setToast] = useState<string | null>(null);
  const showToast = (message: string) => {
    setToast(message);
    setTimeout(() => setToast(null), 3200);
  };

  // Android bildirim iznini iste; izin reddedilirse uygulama normal çalışmaya devam eder.
  useEffect(() => { void DownloadNotifications.requestPermission(); }, []);

  // Bildirimdeki tekil ✕: aktif transferi iptal et, kuyruktan ve listeden sil.
  // Tamamlanmis dosya icin depolamadaki kopyasini da sil.
  useEffect(() => {
    let listener: { remove: () => Promise<void> } | null = null;
    let mounted = true;
    void DownloadNotifications.onCancelItemRequested((id) => {
      void import('./services/downloadManager').then(dm => dm.cancelDownload(id));
      setDownloads(prev => {
        const target = prev.find(d => d.id === id);
        if (target?.offlinePath) {
          void (async () => {
            for (const directory of [Directory.Data, Directory.Documents]) {
              try {
                await Filesystem.deleteFile(target.offlinePath!.startsWith('file://') ? {path:target.offlinePath!} : { path: target.offlinePath!, directory });
                break;
              } catch { /* dosya diger dizinde olabilir veya zaten silinmis olabilir */ }
            }
          })();
        }
        return prev.filter(d => d.id !== id);
      });
      void DownloadNotifications.cancel(id);
    }).then(handle => {
      if (mounted) listener = handle;
      else if (handle) void handle.remove();
    });
    return () => {
      mounted = false;
      if (listener) void listener.remove();
    };
  }, []);

  // Bildirim panelindeki toplu iptal düğmesi kuyruktaki ve aktif indirmeleri gerçekten durdurur.
  useEffect(() => {
    let listener: { remove: () => Promise<void> } | null = null;
    let mounted = true;
    void DownloadNotifications.onCancelAllRequested(async () => {
      const dm = await import('./services/downloadManager');
      dm.cancelAllDownloads();
    }).then((handle) => {
      if (mounted) listener = handle;
      else if (handle) void handle.remove();
    });
    return () => {
      mounted = false;
      if (listener) void listener.remove();
    };
  }, []);



  // A failed read can yield an empty UI. Do not write it over existing data on mount.
  const persistedLists = useRef({playlists, downloads, favoriteItems, activePlaylist});
  // Sync playlists to persistent storage whenever modified
  useEffect(() => {
    if (persistedLists.current.playlists !== playlists && StorageService.savePlaylists(playlists))
      persistedLists.current.playlists = playlists;
    setStats((prev) => ({
      ...prev,
      activePlaylistsCount: playlists.length,
    }));
  }, [playlists]);

  // Sync downloads to persistent storage
  useEffect(() => {
    if (persistedLists.current.downloads !== downloads && StorageService.saveDownloads(downloads))
      persistedLists.current.downloads = downloads;
  }, [downloads]);

  // Sync favorites to persistent storage
  useEffect(() => {
    if (persistedLists.current.favoriteItems !== favoriteItems && StorageService.saveFavoriteItems(favoriteItems))
      persistedLists.current.favoriteItems = favoriteItems;
  }, [favoriteItems]);

  // Aktif playlist id'sini kalıcı sakla (açılışta geri yüklemek için)
  useEffect(() => {
    if (persistedLists.current.activePlaylist === activePlaylist) return;
    StorageService.setActivePlaylistId(activePlaylist ? activePlaylist.id : null);
    persistedLists.current.activePlaylist = activePlaylist;
  }, [activePlaylist]);

  // Every imported or selected playlist must be rebuilt on this device:
  // Drive sync intentionally copies credentials, NOT the enormous catalog.
  useEffect(() => {
    if (!activePlaylist) {
      setCatalogItems([]);
      setIsCatalogLoading(false);
      return;
    }
    const selectedId = activePlaylist.id;
    let cancelled = false;
    const cached = StorageService.getPlaylistItems(selectedId);
    setCatalogItems(cached);
    setIsCatalogLoading(cached.length === 0);
    void StorageService.loadPlaylistItemsPersistent(selectedId).then(persistent => {
      if (cancelled || activePlaylistRef.current?.id !== selectedId ||
          activePlaylistRef.current.catalogRevision !== activePlaylist.catalogRevision) return;
      const effective = persistent && persistent.length > cached.length ? persistent : cached;
      if(persistent && persistent.length > cached.length)setCatalogItems(persistent);
      if(effective.length) { setIsCatalogLoading(false); return; }
      if (!refreshingPlaylistIdsRef.current.has(selectedId) &&
          !autoRefreshAttemptedRef.current.has(selectedId)) {
        autoRefreshAttemptedRef.current.add(selectedId);
        void handleRefreshPlaylist(selectedId);
      } else if (!refreshingPlaylistIdsRef.current.has(selectedId)) {
        setIsCatalogLoading(false);
      }
    }).catch(() => {
      if(!cancelled && activePlaylistRef.current?.id === selectedId) {
        setIsCatalogLoading(false);
        if(!autoRefreshAttemptedRef.current.has(selectedId)){
          autoRefreshAttemptedRef.current.add(selectedId);
          void handleRefreshPlaylist(selectedId);
        }
      }
    });
    return () => { cancelled = true; };
  }, [activePlaylist?.id, activePlaylist?.catalogRevision]);

  // Add Playlist Handler
  const handleOpenAddModal = (type: 'xtream' | 'm3u' = 'xtream') => {
    setAddModalType(type);
    setIsAddModalOpen(true);
  };

  const handleAddPlaylist = (newPl: Playlist, items: MediaItem[]) => {
    setPlaylists((prev) => [newPl, ...prev]);
    setActivePlaylist(newPl);
    setCatalogItems(items);
    setAppMode('app');
    setCurrentScreen('catalog');

    // 3. M3U listesi başarıyla yüklendiğinde katalog ekranında hemen listele ve ilk kanalı VideoPlayerModal'da otomatik oynat
    if (items.length > 0 && !isTvMode()) {
      const firstPlayable = items.find((i) => i.type === 'live') || items[0];
      setActivePlayerMedia(firstPlayable);
      showToast(
        `"${newPl.name}" başarıyla yüklendi (${items.length} kanal). "${firstPlayable.title}" otomatik başlatılıyor...`
      );
    } else {
      showToast(`"${newPl.name}" başarıyla doğrulandı ve kaydedildi!`);
    }
  };

  // Permanent Delete Handler
  const handleDeletePlaylist = (id: string) => {
    if (!StorageService.deletePlaylist(id)) {
      showToast('Playlist silinemedi. Depolama kaydı başarısız.');
      return;
    }
    autoRefreshAttemptedRef.current.delete(id);
    setPlaylists((prev) => prev.filter((p) => p.id !== id));
    if (activePlaylist?.id === id) {
      setActivePlaylist(null);
      setCatalogItems([]);
    }
    showToast('Playlist kalıcı olarak silindi.');
  };

  // Validate a changed provider and stage its entire catalog BEFORE switching credentials.
  // Never mix a new host with cached old-host stream URLs or modify offline downloads.
  const isolateProviderItems = (playlist: Playlist, items: MediaItem[]) =>
    playlist.catalogRevision
      ? items.map(item => ({ ...item, id: `${item.id}-${playlist.catalogRevision}` }))
      : items;

  const handleUpdatePlaylist = async (updated: Playlist): Promise<boolean> => {
    const old = StorageService.getPlaylists().find(p => p.id === updated.id);
    if (!old || refreshingPlaylistIdsRef.current.has(updated.id)) {
      showToast('Playlist şu anda yenileniyor. İşlem tamamlanınca yeniden deneyin.');
      return false;
    }
    const changed = old.type !== updated.type ||
      (old.type === 'xtream'
        ? old.serverUrl !== updated.serverUrl || old.username !== updated.username || old.password !== updated.password
        : old.m3uUrl !== updated.m3uUrl);
    if (!changed) {
      if (!StorageService.upsertPlaylist(updated)) return false;
      setPlaylists(prev => prev.map(p => p.id === updated.id ? updated : p));
      if (activePlaylistRef.current?.id === updated.id) setActivePlaylist(updated);
      showToast('Playlist adı kaydedildi.');
      return true;
    }
    refreshingPlaylistIdsRef.current.add(updated.id);
    showToast('Yeni sunucu doğrulanıyor. Eski katalog korunuyor.');
    const previousJob = catalogQueueRef.current;
    let releaseQueue = () => {};
    catalogQueueRef.current = new Promise<void>(resolve => { releaseQueue = resolve; });
    try {
      let items: MediaItem[];
      let counts: { live: number; movie: number; series: number };
      await previousJob;
      let verified: Playlist = {
        ...updated, catalogRevision: crypto.randomUUID(), m3uContent: undefined,
        activeConnections: undefined, maxConnections: undefined, pingMs: undefined, badge: undefined,
      };
      if (updated.type === 'xtream') {
        if (!updated.serverUrl || !updated.username || !updated.password)
          throw Error('Yeni Xtream sunucu bilgileri eksik.');
        const check = await XtreamClientService.verifyConnection(updated.serverUrl, updated.username, updated.password);
        if (!check.success) throw Error('Yeni sunucu bağlantısı doğrulanamadı.');
        const result = await XtreamClientService.fetchCatalog(
          check.effectiveServerUrl || updated.serverUrl, updated.username, updated.password, updated.id, undefined, undefined, true
        );
        items = result.items;
        counts = result.counts;
        verified.serverUrl = result.workingServer || check.effectiveServerUrl || updated.serverUrl;
        verified.pingMs = check.pingMs;
        verified.expiryDays = check.expiryDays ?? 0;
        verified.expiryDateStr = check.expiryDateStr ?? 'Bilinmiyor';
      } else {
        if (!updated.m3uUrl) throw Error('Yeni M3U bağlantısı eksik.');
        const response = await M3UParserService.fetchM3U(updated.m3uUrl);
        if (!response.success || !response.content) throw Error('Yeni M3U listesi indirilemedi.');
        if (!/^\s*#EXTM3U(?:\s|$)/i.test(response.content) || /^#EXT-X-/im.test(response.content)) {
          throw Error('Sunucu geçerli bir IPTV M3U kataloğu döndürmedi.');
        }
        verified.expiryDays = 0;
        verified.expiryDateStr = 'Bilinmiyor';
        const result = M3UParserService.parse(response.content, updated.id, response.effectiveUrl || updated.m3uUrl);
        items = result.items;
        counts = result.counts;
        verified.m3uContent = undefined;
      }
      if (!items.length || !(counts.live + counts.movie + counts.series))
        throw Error('Yeni sunucu boş katalog döndürdü.');
      if (StorageService.isPlaylistDeleted(updated.id) ||
          !StorageService.getPlaylists().some(p => p.id === updated.id))
        throw Error('Playlist işlem sırasında silindi.');
      verified = {
        ...verified, status: 'active', statusLabel: 'Bağlı (Aktif)',
        liveCount: counts.live, movieCount: counts.movie, seriesCount: counts.series,
        isCached: true, lastSync: 'Şimdi', errorMessage: undefined
      };
      items = isolateProviderItems(verified, items);
      if (!await StorageService.commitProviderChange(old, verified, items)) {
        throw Error('Yeni sunucu ayarları kaydedilemedi.');
      }
      historyPlayRequestRef.current += 1;
      autoRefreshAttemptedRef.current.delete(updated.id);
      setPlaylists(prev => {
        const next = prev.map(p => p.id === updated.id ? verified : p);
        playlistsRef.current = next;
        return next;
      });
      if (activePlaylistRef.current?.id === updated.id) {
        setCatalogItems(items);
        setActivePlaylist(verified);
        setIsCatalogLoading(false);
      }
      if(isTvMode() && tvRecovery.current){setCurrentScreen(tvRecovery.current);tvRecovery.current=null;}
      showToast(`Yeni sunucuya geçildi: ${counts.live} canlı, ${counts.movie} film, ${counts.series} dizi.`);
      return true;
    } catch (error) {
      // Avoid displaying source URLs with embedded Xtream credentials.
      console.warn('[Playlist] Safe provider migration was rejected.');
      showToast('Yeni sunucuya geçilemedi. Eski bağlantı ve indirmeler korundu.');
      return false;
    } finally {
      refreshingPlaylistIdsRef.current.delete(updated.id);
      releaseQueue();
    }
  };

  // New devices receive connection details from Drive, then rebuild the
  // actual live/movie/series catalog from the IPTV source. Do not mistake
  // empty API responses for successful 70,000-item imports.
  const handleRefreshPlaylist = async (id: string) => {
    if(refreshingPlaylistIdsRef.current.has(id))return;
    const target = playlistsRef.current.find(p=>p.id===id) || StorageService.getPlaylists().find(p=>p.id===id);
    if(!target)return;
    refreshingPlaylistIdsRef.current.add(id);
    // Only one bulk catalog fetch at a time, across all playlists/profiles.
    // Concurrent large Xtream requests can overwhelm IPTV servers or Android.
    const previousJob=catalogQueueRef.current;
    let releaseQueue:()=>void=()=>{};
    catalogQueueRef.current=new Promise<void>(resolve=>{releaseQueue=resolve;});
    await previousJob.catch(()=>{});
    const isSelected=()=>activePlaylistRef.current?.id===id;
    // Every catalog rebuild must end in success or a visible error. Network
    // stalls and a frozen WebView bridge must not leave "downloading" forever.
    let catalogStage = 'IPTV bağlantı kontrolü';
    const withDeadline = async <T,>(work:Promise<T>, timeoutMs:number):Promise<T> => {
      let deadline:ReturnType<typeof setTimeout>|undefined;
      try {
        return await Promise.race([
          work,
          new Promise<T>((_,reject)=>{
            deadline=setTimeout(()=>reject(new Error(catalogStage + ': süre sınırı aşıldı. Tekrar deneyin.')),timeoutMs);
          })
        ]);
      }finally{if(deadline)clearTimeout(deadline);}
    };
    if (!StorageService.isCurrentSource(target)) {
      refreshingPlaylistIdsRef.current.delete(id);
      releaseQueue();
      return;
    }
    if(isSelected())setIsCatalogLoading(StorageService.getPlaylistItems(id).length === 0);
    setPlaylists(prev=>prev.map(p=>p.id===id?{...p,lastSync:'Yenileniyor',statusLabel:'Bağlantı kontrol ediliyor...',errorMessage:undefined}:p));
    try {
      let items:MediaItem[]=[];
      let counts:{live:number;movie:number;series:number};
      let workingServer=target.serverUrl;
      let expiryDays=target.expiryDays, expiryDateStr=target.expiryDateStr;
      let pingMs=target.pingMs;

      if(target.type==='xtream'){
        if(!target.serverUrl || !target.username || !target.password)
          throw Error('Aktarılan Xtream bağlantısında sunucu adresi, kullanıcı adı veya parola eksik.');
        const verify=await withDeadline(XtreamClientService.verifyConnection(target.serverUrl,target.username,target.password),35000);
        if(!verify.success)
          throw Error('IPTV bağlantısı doğrulanamadı: '+(verify.error || 'Sunucu yanıt vermedi.'));
        const effectiveServer = verify.effectiveServerUrl || target.serverUrl;
        const redirected = effectiveServer !== XtreamClientService.normalizeServerUrl(target.serverUrl);
        const persistedCatalog = await StorageService.loadPlaylistItemsPersistent(id);
        let retainedCatalog = StorageService.getPlaylistItems(id);
        if(persistedCatalog && persistedCatalog.length > retainedCatalog.length) retainedCatalog = persistedCatalog;
        const result=await XtreamClientService.fetchCatalog(
          effectiveServer,target.username,target.password,target.id,
          stage => {
            if (!playlistsRef.current.some(p => p.id === id && p.catalogRevision === target.catalogRevision)) return;
            catalogStage = stage;
            setPlaylists(prev=>prev.map(p=>p.id===id?{...p,statusLabel:stage+' alınıyor...'}:p));
          },
          redirected ? undefined : (type, sectionItems) => {
            if (!StorageService.isCurrentSource(target)) return;
            const previous = retainedCatalog;
            const merged = [...previous.filter(item=>item.type!==type), ...isolateProviderItems(target, sectionItems)];
            retainedCatalog = merged;
            StorageService.savePlaylistItems(id,merged);
            const sectionCounts = {
              liveCount: merged.filter(item=>item.type==='live').length,
              movieCount: merged.filter(item=>item.type==='movie').length,
              seriesCount: merged.filter(item=>item.type==='series').length
            };
            setPlaylists(prev=>prev.map(p=>p.id===id?{...p,...sectionCounts,isCached:true}:p));
            if(isSelected()){
              setCatalogItems(merged);
              setIsCatalogLoading(false);
              setActivePlaylist(prev=>prev?.id===id?{...prev,...sectionCounts,isCached:true}:prev);
            }
          }, redirected || Boolean(target.catalogRevision));
        items=isolateProviderItems(target, result.items);counts=result.counts;
        workingServer=result.workingServer || verify.effectiveServerUrl || target.serverUrl;
        expiryDays=verify.expiryDays??expiryDays;
        expiryDateStr=verify.expiryDateStr??expiryDateStr;
        pingMs=verify.pingMs??pingMs;
      }else if(target.type==='m3u'){
        catalogStage = 'M3U listesi';
        let content=target.m3uContent;
        let effectiveM3uUrl = target.m3uUrl;
        if(target.m3uUrl){
          const fetched=await withDeadline(M3UParserService.fetchM3U(target.m3uUrl),90000);
          if(!fetched.success || !fetched.content)
            throw Error('M3U indirilemedi: '+(fetched.error||'Sunucu boş yanıt verdi.'));
          content=fetched.content;
          effectiveM3uUrl=fetched.effectiveUrl||target.m3uUrl;
        }
        if(!content)throw Error('Bu M3U listesi dosyadan eklenmiş, URL bulunamadı. Büyük M3U dosyaları buluta yüklenmez; kaynak dosyayı bu telefona aktarman gerekiyor.');
        const parsed=M3UParserService.parse(content,target.id,effectiveM3uUrl);
        items=isolateProviderItems(target, parsed.items);counts=parsed.counts;
      }else throw Error('Playlist türü desteklenmiyor.');

      if(!items.length || (counts.live+counts.movie+counts.series)===0)
        throw Error('IPTV sunucusu boş katalog döndürdü. Eski kanal/film/dizi kayıtları korunuyor.');
      // The user may have permanently deleted this playlist while its
      // network refresh was pending. Never restore a stale catalog.
      if (!StorageService.isCurrentSource(target)) return;
      StorageService.savePlaylistItems(id,items);
      setPlaylists(prev=>{
        const updated=prev.map(p=>p.id===id?{
          ...p,status:'active' as const,statusLabel:'Bağlı (Aktif)',
          serverUrl:workingServer||p.serverUrl,
          liveCount:counts.live,movieCount:counts.movie,seriesCount:counts.series,
          expiryDays,expiryDateStr,pingMs,lastSync:'Şimdi',errorMessage:undefined,
          isCached:true
        }:p);
        playlistsRef.current=updated;
        return updated;
      });
      if(isSelected()){
        setActivePlaylist(prev => prev?.id===id ? {
          ...prev,status:'active',statusLabel:'Bağlı (Aktif)',serverUrl:workingServer || prev.serverUrl,
          liveCount:counts.live,movieCount:counts.movie,seriesCount:counts.series,
          lastSync:'Şimdi',isCached:true,errorMessage:undefined
        } : prev);
        setCatalogItems(items);setIsCatalogLoading(false);
      }
      if(isTvMode() && isSelected() && tvRecovery.current){setCurrentScreen(tvRecovery.current);tvRecovery.current=null;}
      showToast(`"${target.name}" kataloğu yüklendi: ${counts.live} canlı, ${counts.movie} film, ${counts.series} dizi.`);
    }catch(e:any){
      if (!StorageService.isCurrentSource(target)) return;
      const message=e?.message||'Katalog indirme hatası';
      setPlaylists(prev=>prev.map(p=>p.id===id?{
        ...p,status:'error' as const,statusLabel:'Katalog yüklenemedi',
        lastSync:'Hata',errorMessage:message
      }:p));
      if(isSelected()){
        setIsCatalogLoading(false);
        setActivePlaylist(prev=>prev?.id===id?{...prev,status:'error',statusLabel:'Katalog yüklenemedi',lastSync:'Hata',errorMessage:message}:prev);
      }
      showToast(`"${target.name}" katalog hatası: ${message}`);
    }finally{
      refreshingPlaylistIdsRef.current.delete(id);
      releaseQueue();
    }
  };

  // Katalog ekranına güvenli geçiş: playlist yoksa ekle, hiç playlist yoksa listeye yönlendir
  const handleNavigateToCatalog = () => {
    setCategoryShortcut(null);
    if (activePlaylist) {
      setCurrentScreen('catalog');
    } else if (playlists.length > 0) {
      setActivePlaylist(playlists[0]);
      setCurrentScreen('catalog');
    } else {
      setCurrentScreen('playlists');
      showToast('Önce bir playlist ekleyin.');
    }
  };

  // Open Playlist in Catalog
  const handleSelectPlaylist = (playlist: Playlist) => {
    setCategoryShortcut(null);
    setActivePlaylist(playlist);
    // The active catalog may be richer than the synchronous storage cache.
    // Selecting a favorite within the same playlist must never overwrite it.
    if (activePlaylistRef.current?.id !== playlist.id) {
      setCatalogItems(StorageService.getPlaylistItems(playlist.id));
    }
    setCurrentScreen('catalog');
  };

  // Favorites Toggle
  const handleToggleFavorite = (mediaId: string, sourceItem?: MediaItem) => {
    const currentItem = catalogItems.find(item => item.id === mediaId) || (sourceItem?.id===mediaId?sourceItem:undefined);
    if (isChildProfile && (!currentItem || !canAccessMedia(currentItem))) return;
    const profileId = historyProfileId;
    const setter = profileId === 'parent' ? setFavoriteItems : setProfileFavorites;
    setter((prev) => {
      const exists = prev.find(item => item.id === mediaId);
      const next = exists 
        ? prev.filter((item) => item.id !== mediaId) 
        : [...prev, currentItem || { id: mediaId, title: 'Bilinmiyor', category: 'Genel', type: 'movie', resolution: 'HD', poster: '', streamUrl: '' } as MediaItem];
      showToast(exists ? 'Favorilerden çıkarıldı' : 'Favorilere eklendi');
      if (profileId !== 'parent') localStorage.setItem('xiptvplay_profile_favorites_v1_' + profileId, JSON.stringify(next));
      return next;
    });
  };

  // Download Media Handler
  const handleScheduleEpisodes = (episodes: SeriesEpisode[], seriesItem: MediaItem) => {
    if (isChildProfile) return;
    const media = episodes.map(ep => {
      const ext = ep.containerExtension || 'mp4';
      const server = activePlaylist?.serverUrl;
      const directUrl = activePlaylist?.type === 'xtream' && server && activePlaylist.username && activePlaylist.password
        ? `${XtreamClientService.normalizeServerUrl(server)}/series/${activePlaylist.username}/${activePlaylist.password}/${ep.id}.${ext}`
        : ep.rawStreamUrl || ep.streamUrl;
      const season = String(ep.seasonNum).padStart(2, '0'), part = String(ep.episodeNum).padStart(2, '0');
      return {
        ...seriesItem,
        id: `ep-${seriesItem.id}-${ep.id}`,
        parentSeriesId: seriesItem.id,
        title: `${seriesItem.title} - S${season}E${part}: ${ep.title}`,
        streamUrl: directUrl, rawStreamUrl: directUrl, streamId: ep.id,
        seasonNumber: ep.seasonNum, episodeNumber: ep.episodeNum,
        seriesTitle: seriesItem.title, episodeTitle: ep.title,
      } as MediaItem;
    });
    setScheduleSelection(media);
  };

  const handleDownloadMedia = (item: MediaItem) => {
    if (isChildProfile) { showToast('Çocuk profilinde indirme kapalı.'); return; }
    const existing = downloads.find((d) => d.mediaId === item.id && d.status !== 'error');
    if (existing) {
      showToast(`"${item.title}" zaten indirme listesinde mevcut.`);
      setCurrentScreen('downloads');
      return;
    }

    const newDownload: DownloadItem = {
      id: `dl-${Date.now()}-${Math.random().toString(36).substring(2, 6)}`,
      mediaId: item.id,
      playlistId: item.playlistId,
      title: item.title,
      subtitle: `${item.category} • ${item.resolution} • ${item.fileSizeGb && item.fileSizeGb > 0 ? `${item.fileSizeGb.toFixed(2)} GB` : 'Boyut bekleniyor'}`, 
      type: item.type === 'movie' ? 'movie' : 'series',
      resolutionBadge: item.resolution,
      totalSizeGb: item.fileSizeGb && item.fileSizeGb > 0 ? item.fileSizeGb : 0,
      downloadedGb: 0,
      speedMbps: 0,
      eta: '0s',
      progressPercent: 0,
      status: 'queued',
      statusLabel: 'Sırada bekliyor',
      source: 'manual',
      poster: item.poster,
      streamUrl: item.streamUrl,
      rawStreamUrl: item.rawStreamUrl || item.streamUrl,
      ...(item.seriesTitle ? { seriesTitle: item.seriesTitle } : {}),
      ...(typeof item.seasonNumber === 'number' ? { seasonNumber: item.seasonNumber } : {}),
      ...(typeof item.episodeNumber === 'number' ? { episodeNumber: item.episodeNumber } : {}),
      ...(item.episodeTitle ? { episodeTitle: item.episodeTitle } : {}),
    };

    setDownloads((prev) => [newDownload, ...prev.filter(d => d.mediaId !== item.id || d.status !== 'error')]);
    showToast(`"${item.title}" indirme başlatılıyor...`);
    void DownloadNotifications.progress(newDownload.id, item.title, 0, 'İndirme başlatılıyor');
    
    import('./services/downloadManager').then(dm => {
        dm.startDownload(
            newDownload,
            (progress, downloadedGb, speedMbps, eta, reportedTotalSizeGb, totalEstimated) => {
                 // Native Android indirme motoru bildirimin tek ilerleme kaynagidir.
                 // Geciken JS olaylari daha eski yuzdeyle bildirimi ezmemeli.
                setDownloads(prev => prev.map(d => {
                  if (d.id !== newDownload.id) return d;
                  const totalSizeGb = reportedTotalSizeGb && reportedTotalSizeGb > 0 ? reportedTotalSizeGb : d.totalSizeGb;
                  const sizeLabel = totalSizeGb > 0 ? `${totalSizeGb.toFixed(2)} GB` : 'Boyut bekleniyor';
                  return {
                    ...d,
                    progressPercent: progress,
                    downloadedGb,
                    speedMbps,
                    eta,
                    totalSizeGb,
                    totalSizeEstimated: totalEstimated === true,
                    subtitle: `${item.category} • ${item.resolution} • ${sizeLabel}`,
                  };
                }));
            },
            (localUrl, relativePath, fileUri) => {
                (async () => {
                  let actualSizeGb = 0;
                  try {
                    if (relativePath) {
                      const info = await Filesystem.stat(relativePath.startsWith('file://') ? {path:relativePath} : { path: relativePath, directory: Directory.Data });
                      actualSizeGb = Number(info.size || 0) / 1_000_000_000;
                    }
                  } catch (sizeError) {
                    console.warn('[Downloads] Gerçek dosya boyutu okunamadı.', sizeError);
                  }
                  setDownloads(prev => prev.map(d => d.id === newDownload.id ? {
                    ...d,
                    status: 'completed',
                    totalSizeEstimated: false,
                    statusLabel: 'Tamamlandı',
                    localUrl,
                    offlinePath: relativePath,
                    fileUri,
                    ...(actualSizeGb > 0 ? {
                      totalSizeGb: actualSizeGb,
                      downloadedGb: actualSizeGb,
                      subtitle: d.subtitle.replace(/\d+(?:\.\d+)? GB/, `${actualSizeGb.toFixed(2)} GB`)
                    } : {}),
                    progressPercent: 100,
                    eta: 'Tamamlandı'
                  } : d));
                })();
                void DownloadNotifications.complete(newDownload.id, item.title);
                showToast(`"${item.title}" indirildi.`);
            },
            (error) => {
                // Bildirim çubuğundaki sistem iptali uygulamanın cancelDownload
                // fonksiyonunu çağırmayabilir; iptal hatasını listeden de kaldır.
                if (/iptal|cancel(?:led|ed)?|canceled|aborted by user/i.test(error)) {
                  void DownloadNotifications.cancel(newDownload.id);
                  setDownloads(prev => prev.filter(d => d.id !== newDownload.id));
                  showToast(`"${item.title}" indirmesi iptal edildi; yarım kalan dosya temizlendi.`);
                  return;
                }
                void DownloadNotifications.cancel(newDownload.id);
                setDownloads(prev => prev.map(d => d.id === newDownload.id ? { ...d, status: 'error', statusLabel: 'Hata', errorMessage: error, progressPercent: 0, speedMbps: 0, downloadedGb: 0 } : d));
                showToast(`İndirme hatası: ${error}`);
            },
            (status, queueOrder) => {
              setDownloads(prev => prev.map(d => d.id === newDownload.id ? {
                ...d,
                status,
                statusLabel: status === 'downloading' ? 'İniyor' : status === 'paused' ? 'Duraklatıldı' : 'Sırada bekliyor',
                queueOrder: status === 'queued' ? queueOrder : undefined,
                speedMbps: status !== 'downloading' ? 0 : d.speedMbps,
              } : d));
            }
        );
    });
    
    setCurrentScreen('downloads');
  };

  // İndirme küçük resminden ilgili katalog konumuna dön.
  const handleOpenCatalogFromDownload = (item: DownloadItem) => {
    const playlist = playlists.find((p) => p.id === item.playlistId) || activePlaylist || playlists[0];
    if (!playlist) {
      showToast('Kataloğu açmak için önce ilgili playlist eklenmeli.');
      setCurrentScreen('playlists');
      return;
    }
    setActivePlaylist(playlist);
    setCatalogItems(StorageService.getPlaylistItems(playlist.id));
    setCurrentScreen('catalog');
    if (item.type === 'series') {
      const seriesTitle = item.seriesTitle || item.title.replace(/\\s*-\\s*S\\d{1,2}E\\d{1,2}:.*$/i, '').trim();
      const series = StorageService.getPlaylistItems(playlist.id).find((entry) => entry.type === 'series' && entry.title.toLocaleLowerCase('tr') === seriesTitle.toLocaleLowerCase('tr'));
      if (series) {
        setCatalogTargetSeason(item.seasonNumber || 1);
        setSelectedSeriesItem(series);
      } else {
        showToast('Dizi katalogda bulunamadı; playlist önbelleğini yenilemeyi deneyin.');
      }
    } else {
      showToast('İlgili playlist kataloğu açıldı.');
    }
  };

  const buildEpisodeMedia = (episode: SeriesEpisode, seriesItem: MediaItem, playlist: Playlist | null): MediaItem => {
    const seasonStr = String(episode.seasonNum).padStart(2, '0');
    const epStr = String(episode.episodeNum).padStart(2, '0');

    // 1- Dizi Bölümü URL Oluşturma Mantığı:
    // ${serverUrl}/series/${username}/${password}/${episode.id}.${episode.container_extension || 'mp4'}
    let finalStreamUrl = episode.streamUrl;
    let directUrl = episode.rawStreamUrl;
    if (
      playlist &&
      playlist.type === 'xtream' &&
      playlist.serverUrl &&
      playlist.username &&
      playlist.password
    ) {
      const serverUrl = XtreamClientService.normalizeServerUrl(playlist.serverUrl);
      const ext = episode.containerExtension || 'mp4';
      directUrl = `${serverUrl}/series/${playlist.username}/${playlist.password}/${episode.id}.${ext}`;
      // 2- Proxy ve Güvenli Oynatıcı:
      finalStreamUrl = XtreamClientService.getSafeStreamUrl(directUrl);
    } else if (finalStreamUrl && !finalStreamUrl.startsWith('/api/')) {
      directUrl = finalStreamUrl;
      finalStreamUrl = XtreamClientService.getSafeStreamUrl(finalStreamUrl);
    }

    return {
      id: `ep-${seriesItem.id}-${episode.id}`,
      parentSeriesId: seriesItem.id,
      playlistId: seriesItem.playlistId,
      title: `${seriesItem.title} - S${seasonStr}E${epStr}: ${episode.title}`,
      category: seriesItem.category || 'Dizi',
      type: 'series',
      resolution: seriesItem.resolution || 'FHD 60P',
      duration: episode.duration,
      rating: episode.rating,
      poster: episode.image || seriesItem.poster,
      streamUrl: finalStreamUrl,
      rawStreamUrl: directUrl || episode.rawStreamUrl,
      audioTracks: ['Türkçe Dublaj', 'English (Dolby)'],
      subtitles: ['Türkçe', 'English', 'Off'],
      containerExtension: episode.containerExtension || 'mp4',
      streamId: episode.id,
      seasonNumber: episode.seasonNum,
      episodeNumber: episode.episodeNum,
      episodeTitle: episode.title,
    };
  };

  const buildEpisodeQueue = (upcoming: SeriesEpisode[], series: MediaItem, playlist: Playlist | null) =>
    upcoming.slice(0, 200)
      .map(episode => buildEpisodeMedia(episode, series, playlist))
      .map(media => ({ uri: media.rawStreamUrl || media.streamUrl, media }))
      .filter(entry => /^https?:\/\//i.test(entry.uri));

  const handlePlayEpisode = (episode: SeriesEpisode, seriesItem: MediaItem, upcoming: SeriesEpisode[]) => {
    if (!canAccessMedia(seriesItem)) return;
    const episodeMedia = buildEpisodeMedia(episode, seriesItem, activePlaylist);
    safePlay({ ...episodeMedia, nativeEpisodeQueue: buildEpisodeQueue(upcoming, seriesItem, activePlaylist) });
  };

  const handlePlayFromHistory = async (item: MediaItem | DownloadItem) => {
    if (!canAccessMedia(item as MediaItem)) {
      showToast('Bu içerik çocuk profili için izinli değil.');
      return;
    }
    if (!('audioTracks' in item)) {
      historyPlayRequestRef.current += 1;
      const localDownload = downloads.find(download => download.id === item.id && download.status === 'completed');
      if (localDownload) await handlePlayDownloadedItem(localDownload);
      else setActivePlayerMedia(item);
      return;
    }
    if (item.type !== 'series' || !item.playlistId) {
      safePlay(item);
      return;
    }

    // Eski geçmiş kayıtlarının bazılarında ana dizi kimliği ayrı alan olarak bulunmaz.
    const suffix = item.streamId == null ? '' : `-${item.streamId}`;
    const seriesId = item.parentSeriesId || (suffix && item.id.startsWith('ep-') && item.id.endsWith(suffix)
      ? item.id.slice(3, -suffix.length) : undefined);
    const playlist = playlistsRef.current.find(candidate => candidate.id === item.playlistId)
      || StorageService.getPlaylists().find(candidate => candidate.id === item.playlistId);
    if (!seriesId || !playlist) {
      safePlay(item);
      return;
    }

    const request = ++historyPlayRequestRef.current;
    showToast('Sonraki bölümler hazırlanıyor…');
    const profile = profileRef.current;
    const {
      nextEpisodeUrl: _nextUrl, nextEpisodeTitle: _nextTitle,
      nextNextEpisodeUrl: _afterUrl, nextNextEpisodeTitle: _afterTitle,
      ...currentEpisode
    } = item;
    let timer: number | undefined;
    let queue: NonNullable<MediaItem['nativeEpisodeQueue']> = [];
    let queueUnavailable = false;
    try {
      const loadQueue = async () => {
        const savedCatalog = StorageService.getPlaylistItems(playlist.id);
        const findSeries = (items: MediaItem[]) =>
          items.find(media => media.id === seriesId && media.type === 'series');
        const series = findSeries(savedCatalog)
          || findSeries(await StorageService.loadPlaylistItemsPersistent(playlist.id) || []);
        if (!series || !canAccessMedia(series)) return undefined;
        const result = await IptvService.fetchSeriesDetail(series, playlist);
        if (!result.success) return undefined;
        const episodes = Object.values(result.seriesDetail.episodes).flat()
          .sort((a, b) => a.seasonNum - b.seasonNum || a.episodeNum - b.episodeNum);
        const index = episodes.findIndex(episode => item.id === `ep-${series.id}-${episode.id}`
          || (item.streamId != null && String(episode.id) === String(item.streamId)));
        return index < 0 ? undefined : buildEpisodeQueue(episodes.slice(index + 1), series, playlist);
      };
      const loaded = await Promise.race([
        loadQueue(),
        new Promise<undefined>(resolve => { timer = window.setTimeout(resolve, 7000); }),
      ]);
      queue = loaded || [];
      queueUnavailable = !loaded;
    } catch {
      queueUnavailable = true;
    } finally {
      clearTimeout(timer);
    }
    if (historyPlayRequestRef.current !== request || profileRef.current !== profile) return;
    if (queueUnavailable) showToast('Sonraki bölümler alınamadı. Kaldığın bölüm açılıyor.');
    safePlay({ ...currentEpisode, nativeEpisodeQueue: queue });
  };

  // Series Episode Download Handler
  const handleDownloadEpisode = (episode: SeriesEpisode, seriesItem: MediaItem) => {
    const seasonStr = String(episode.seasonNum).padStart(2, '0');
    const epStr = String(episode.episodeNum).padStart(2, '0');

    let finalStreamUrl = episode.streamUrl;
    let directUrl = episode.rawStreamUrl;
    if (
      activePlaylist &&
      activePlaylist.type === 'xtream' &&
      activePlaylist.serverUrl &&
      activePlaylist.username &&
      activePlaylist.password
    ) {
      const serverUrl = XtreamClientService.normalizeServerUrl(activePlaylist.serverUrl);
      const ext = episode.containerExtension || 'mp4';
      directUrl = `${serverUrl}/series/${activePlaylist.username}/${activePlaylist.password}/${episode.id}.${ext}`;
      finalStreamUrl = XtreamClientService.getSafeStreamUrl(directUrl);
    } else if (finalStreamUrl && !finalStreamUrl.startsWith('/api/')) {
      finalStreamUrl = XtreamClientService.getSafeStreamUrl(finalStreamUrl);
    }

    const episodeMedia: MediaItem = {
      id: `ep-${seriesItem.id}-${episode.id}`,
      playlistId: seriesItem.playlistId,
      title: `${seriesItem.title} - S${seasonStr}E${epStr}: ${episode.title}`,
      category: seriesItem.category || 'Dizi',
      type: 'series',
      resolution: seriesItem.resolution || 'FHD 60P',
      duration: episode.duration,
      rating: episode.rating,
      poster: episode.image || seriesItem.poster,
      streamUrl: finalStreamUrl,
      rawStreamUrl: directUrl || episode.rawStreamUrl,
      fileSizeGb: 0,
      audioTracks: ['Türkçe Dublaj', 'English (Dolby)'],
      subtitles: ['Türkçe', 'English', 'Off'],
      containerExtension: episode.containerExtension || 'mp4',
      streamId: episode.id,
      seriesTitle: seriesItem.title,
      seasonNumber: episode.seasonNum,
      episodeNumber: episode.episodeNum,
      episodeTitle: episode.title,
    };
    handleDownloadMedia(episodeMedia);
  };

  // İndirilen dosyayı oynatmadan önce gerçek dosyanın hâlâ cihazda olduğunu doğrula.
  // Yeni indirmeler Data/downloads altına kaydedilir; eski Documents kayıtları da desteklenir.
  const handlePlayDownloadedItem = async (item: DownloadItem) => {
    if (isChildProfile) return;
    const relativePath = item.offlinePath;
    if (relativePath) {
      try {
        // Önce yeni indirmelerin uygulama özelindeki güvenli klasörünü kontrol et.
        let directory = Directory.Data;
        try {
          await Filesystem.stat({ path: relativePath, directory: Directory.Data });
        } catch {
          // Eski sürümde Documents klasörüne kaydedilmiş dosyalarla geriye dönük uyumluluk.
          directory = Directory.Documents;
          await Filesystem.stat(relativePath.startsWith('file://') ? {path:relativePath} : { path: relativePath, directory });
        }
        const uriResult = (relativePath.startsWith('file://') ? {uri:relativePath} : await Filesystem.getUri({ path: relativePath, directory }));
        const localFileUri = uriResult.uri;
        const localUrl = Capacitor.convertFileSrc(localFileUri);
        const fileInfo = await Filesystem.stat({ path: relativePath, directory });
        const actualSizeGb = Number(fileInfo.size || 0) / 1_000_000_000;
        // Offline dizilerde yalnizca ayni dizinin art arda gelen,
        // telefonda gercekten bulunan bolumlerini siraya ekle.
        const offlineNext: NonNullable<MediaItem['nativeEpisodeQueue']> = [];
        if (item.type === 'series' && item.seriesTitle &&
            typeof item.seasonNumber === 'number' &&
            typeof item.episodeNumber === 'number') {
          const available = downloads.filter(d =>
            d.id !== item.id && d.type === 'series' && d.status === 'completed' &&
            d.seriesTitle === item.seriesTitle &&
            d.playlistId === item.playlistId &&
            typeof d.seasonNumber === 'number' &&
            typeof d.episodeNumber === 'number' && !!d.offlinePath
          ).sort((a, b) =>
            (a.seasonNumber! - b.seasonNumber!) ||
            (a.episodeNumber! - b.episodeNumber!)
          );
          let expectedSeason = item.seasonNumber;
          let expectedEpisode = item.episodeNumber + 1;
          for (const next of available) {
            if (next.seasonNumber !== expectedSeason || next.episodeNumber !== expectedEpisode) continue;
            try {
              let nextDirectory = Directory.Data;
              try {
                await Filesystem.stat(next.offlinePath!.startsWith('file://') ? {path:next.offlinePath!} : { path: next.offlinePath!, directory: nextDirectory });
              } catch {
                nextDirectory = Directory.Documents;
                await Filesystem.stat(next.offlinePath!.startsWith('file://') ? {path:next.offlinePath!} : { path: next.offlinePath!, directory: nextDirectory });
              }
              const found = (next.offlinePath!.startsWith('file://') ? {uri:next.offlinePath!} : await Filesystem.getUri({ path: next.offlinePath!, directory: nextDirectory }));
              if (!found.uri?.startsWith('file://')) break;
              offlineNext.push({ uri: found.uri, media: { ...next, fileUri: found.uri, localUrl: Capacitor.convertFileSrc(found.uri) } });
              expectedEpisode++;
            } catch {
              break; // Siradaki bolum yoksa asla internete gecme.
            }
          }
        }
        setActivePlayerMedia({
          ...item,
          fileUri: localFileUri,
          localUrl,
          nativeEpisodeQueue: offlineNext.slice(0, 200),
          ...(actualSizeGb > 0 ? { totalSizeGb: actualSizeGb, downloadedGb: actualSizeGb } : {}),
        });
        showToast('İndirilen dosya telefondan açılıyor; internetten yeniden indirilmeyecek.');
        return;
      } catch (err) {
        console.warn('[Downloads] Yerel dosya bulunamadı; çevrimiçi kaynağa geçiliyor.', err);
      }
    }

    if(relativePath?.startsWith('file://')) { showToast('USB dosyası erişilemiyor. Belleği yeniden takın.'); return; }
    // Dosya silinmişse, varsa kayıtlı akış adresiyle çevrimiçi oynat.
    const { localUrl: _localUrl, fileUri: _fileUri, offlinePath: _offlinePath, ...onlineItem } = item;
    setActivePlayerMedia(onlineItem);
    showToast('Yerel dosya bulunamadı. İnternet üzerinden oynatılacak.');
  };

  // Android 10+ scoped storage: videoyu Movies/XIPTVPlay icine yayinlayip
  // sistem dosya yoneticisinde konumunu goster. Genel dosya erisim izni gerekmez.
  const handleOpenDownloadedFile = async (item: DownloadItem) => {
    if (!item.offlinePath) {
      showToast('Önce video indirmesinin tamamlanması gerekiyor.');
      return;
    }
    if (!Capacitor.isNativePlatform()) {
      showToast(`Dosya yolu: ${item.offlinePath}`);
      return;
    }
    try {
      const DownloadFiles = registerPlugin<{ openLocation(options: { path: string }): Promise<void> }>('DownloadFiles');
      await DownloadFiles.openLocation({ path: item.offlinePath });
      showToast('Dosya Movies/XIPTVPlay klasörüne aktarıldı. Dosya yöneticisinden Movies → XIPTVPlay klasörünü aç.');
    } catch (err: any) {
      showToast(`Dosya konumu açılamadı: ${err?.message || 'Bilinmeyen hata'}`);
    }
  };

  // Duraklat/devam: gercek native akisi kontrol eder, dosyayi silmez.
  const handlePauseAll = () => {
    void import('./services/downloadManager').then(dm => dm.pauseAllDownloads());
  };

  const handleResumeAll = () => {
    void import('./services/downloadManager').then(dm => dm.resumeAllDownloads());
  };

  const handleClearCompleted = () => {
    setDownloads((prev) => prev.filter((d) => d.status !== 'completed'));
    showToast('Tamamlanan indirme bildirimleri temizlendi.');
  };

  const handleTogglePauseItem = (id: string) => {
    const item = downloads.find(d => d.id === id);
    if (!item || item.status === 'completed') return;
    void import('./services/downloadManager').then(async dm => {
      const success = item.status === 'paused'
        ? await dm.resumeDownload(id)
        : await dm.pauseDownload(id);
      if (!success) showToast('İndirme durumu değiştirilemedi. Tekrar deneyin.');
    });
  };

  const handleDeleteDownload = async (id: string) => {
    const item = downloads.find((d) => d.id === id);
    if (!item) return;
    if (item.status !== 'completed') {
      showToast('Yalnızca tamamlanmış indirmeler buradan silinebilir.');
      return;
    }
    if (item.offlinePath) {
      let deleted = false;
      for (const directory of [Directory.Data, Directory.Documents]) {
        try {
          await Filesystem.deleteFile(item.offlinePath.startsWith('file://') ? {path:item.offlinePath} : { path: item.offlinePath, directory });
          deleted = true;
          break;
        } catch {
          // Dosya diğer uygulama dizininde olabilir; ikinci dizini dene.
        }
      }
      if (!deleted) {
        showToast('Dosya cihazda bulunamadı veya silinemedi; kayıt korunuyor.');
        return;
      }
    }
    setDownloads((prev) => prev.filter((d) => d.id !== id));
    showToast('İndirilen dosya ve kaydı silindi.');
  };

  const handleCancelItem = (id: string) => {
    const item = downloads.find(d => d.id === id);
    void import('./services/downloadManager').then(dm => dm.cancelDownload(id));
    setDownloads(prev => prev.filter(d => d.id !== id));
    showToast(item?.status === 'queued'
      ? 'Bekleyen indirme kuyruktan kaldırıldı.'
      : 'İndirme iptal ediliyor; ağ bağlantısı kesiliyor.');
  };

  const handlePromoteItem = (id: string) => {
    void import('./services/downloadManager').then(dm => {
      const promoted = dm.promoteDownload(id);
      if (promoted) {
        setDownloads(prev => {
          const target = prev.find(d => d.id === id);
          if (!target || target.status !== 'queued') return prev;
          const queued = prev.filter(d => d.status === 'queued' && d.id !== id);
          const others = prev.filter(d => d.status !== 'queued');
          return [
            ...others.filter(d => d.status === 'downloading'),
            { ...target, queueOrder: 1 },
            ...queued.map((d, index) => ({ ...d, queueOrder: index + 2 })),
            ...others.filter(d => d.status !== 'downloading'),
          ];
        });
        showToast('Bekleyen indirme kuyruğun başına alındı; mevcut indirme bitince başlayacak.');
      } else {
        showToast('Bu içerik artık kuyrukta beklemiyor.');
      }
    });
  };

  // Clear Storage and Reset
  const handleClearCache = () => {
    setStats((prev) => ({
      ...prev,
      releasableMb: 0,
      cacheSizeGb: 0,
    }));
  };

  const handleResetApp = () => {
    StorageService.clearAll();
    setPlaylists([]);
    setDownloads([]);
    setFavoriteItems([]);
    setActivePlaylist(null);
    setCatalogItems([]);
    setSelectedSeriesItem(null);
    setStats((prev) => ({
      ...prev,
      activePlaylistsCount: 0,
      cacheSizeGb: 0,
      releasableMb: 0,
      iptvArchiveGb: 0,
      usedPercent: 0,
      downloadSpeedMbps: 0,
    }));
    showToast('Tüm veriler ve kayıtlı playlistler silindi.');
  };

  // 1- Rozet Sayısı Hesaplaması: Sadece mevcut katalogda gerçekten eşleşen favorileri say
  const decoratedCatalog = useMemo(() => {
    const favorites = new Set(activeFavoriteItems.map(item=>item.id));
    return childVisibleCatalog.map(item=>({...item,isFavorite:favorites.has(item.id)}));
  },[childVisibleCatalog,activeFavoriteItems]);
  const trFilterKey = JSON.stringify(StorageService.getSettings());
  const trFilter = useMemo(() => createContentFilter(JSON.parse(trFilterKey)), [trFilterKey]);
  const relatedCatalog = useMemo(() => childVisibleCatalog.filter(trFilter), [childVisibleCatalog,trFilter]);
  const continueWatching = useMemo(()=>watchHistory.filter(e=>trFilter(e.media)&&(e.media.type==='live'||!e.completed)&&(!isChildProfile||FamilyProfilesService.allows(activeFamilyProfile,e.media as MediaItem))),[watchHistory,isChildProfile,activeFamilyProfile,trFilter]);
  const [followEpisode,setFollowEpisode]=useState<number|undefined>();
  const allFavoritesList = useMemo(() => {
    return activeFavoriteItems.filter(item => trFilter(item) && (!isChildProfile || FamilyProfilesService.allows(activeFamilyProfile, item)));
  }, [isChildProfile, activeFavoriteItems, familyConfiguration,trFilter]);
  const activeDownloadsCount = downloads.filter(
    (d) => d.status === 'downloading' || d.status === 'queued'
  ).length;

  useEffect(() => {
    if (!isTvMode() && detectInterfaceMode()!=='tv') return;
    const back = (event: Event) => {
      if(event.defaultPrevented||document.querySelector('[data-catalog-dialog="true"]')||document.querySelector('[data-trailer-overlay="true"],[data-trailer-loading="true"]'))return;
      if (activePlayerMedia) { setActivePlayerMedia(null); return; }
      if (isSearchOpen) { setIsSearchOpen(false); return; }
      if (familyDialogMode) { setFamilyDialogMode(null); return; }
      if (isCloudBackupOpen) { setIsCloudBackupOpen(false); return; }
      if (isCastOpen) { setIsCastOpen(false); return; }
      if (isProfileOpen) { setIsProfileOpen(false); return; }
      if (scheduleSelection.length) { setScheduleSelection([]); return; }
      if (tmdbInfoItem) { setTmdbInfoItem(null); return; }
      if (epgGuideItem) { setEpgGuideItem(null); return; }
      if (selectedSeriesItem) { setSelectedSeriesItem(null); setCatalogTargetSeason(undefined); setFollowEpisode(undefined); return; }
      if (isAddModalOpen) { setIsAddModalOpen(false); return; }
      if (appMode !== 'app') { setAppMode('app'); return; }
      if(categoryShortcut){setCategoryShortcut(null);tvReturning.current=true;setCurrentScreen('favorites');return;}
      const previous = tvHistory.current.pop();
      if (previous && previous !== currentScreen && (!isChildProfile || ['catalog','history'].includes(previous))) {
        tvReturning.current = true; setCurrentScreen(previous); return;
      }
      showToast('Çıkmak için geri tuşunu 2 saniye basılı tutun.');
    };
    window.addEventListener('xiptv-tv-back', back);
    return () => window.removeEventListener('xiptv-tv-back', back);
  });
  useEffect(()=>{
    if(!isTvMode() || !isAdminProfile || !activePlaylist || (familyConfiguration && currentProfileId===null))return;
    const p=activePlaylist;
    if(tvStartupChecked.current.has(p.id))return;
    tvStartupChecked.current.add(p.id);
    if(p.type!=='xtream')return;
    if(!p.serverUrl||!p.username||!p.password){
      tvRecovery.current='catalog';setCurrentScreen('playlists');return;
    }
    let cancelled=false;
    const check=async()=>{
      if(!navigator.onLine){showToast('İnternet bağlantısını kontrol edin.');return;}
      for(let attempt=0;attempt<2;attempt++){
        try{
          const result=await XtreamClientService.verifyConnection(p.serverUrl!,p.username!,p.password!);
          if(cancelled||activePlaylistRef.current?.id!==p.id)return;
          if(result.success)return;
        }catch{}
        if(attempt===0)await new Promise(resolve=>setTimeout(resolve,2000));
        if(cancelled)return;
      }
      if(!cancelled&&activePlaylistRef.current?.id===p.id){
        tvRecovery.current='catalog';setCurrentScreen('playlists');
        showToast('Sunucu doğrulanamadı. Bilgileri kontrol edin veya tekrar deneyin.');
      }
    };
    void check();
    return()=>{cancelled=true;};
  },[activePlaylist?.id,isAdminProfile,currentProfileId]);
  if (familyConfiguration && currentProfileId === null) {
    return <FamilyProfilesModal
      mode="choose"
      configuration={familyConfiguration}
      catalog={[]}
      onCreate={() => {}}
      onSave={() => {}}
      onSelect={selectFamilyProfile}
    />;
  }

  return (
    <div className="min-h-screen bg-[#131315] text-[#e5e1e4] flex flex-col font-body selection:bg-[#00f0ff] selection:text-[#00363a]">
      {/* Toast Notification Container */}
      {toast && (
        <div className="fixed top-20 inset-x-0 flex justify-center z-50 pointer-events-none px-4">
          <div className="px-4 py-2 rounded-full bg-[#00f0ff] text-[#00363a] font-headline text-xs font-bold shadow-2xl flex items-center gap-1.5 border border-white/20 pointer-events-auto">
            <Info className="w-4 h-4 shrink-0" />
            <span>{toast}</span>
          </div>
        </div>
      )}

      {/* Children only see a restricted header without global search or settings. */}
      {isChildProfile && <header className="fixed inset-x-0 top-0 z-40 bg-[#1d1d20] border-b border-white/10 px-4 h-14 flex items-center justify-between">
        <span className="font-bold text-sm text-[#00f0ff]">XIPTV Play · {activeFamilyProfile?.name}</span>
        <button onClick={() => { setActivePlayerMedia(null); setCurrentProfileId(null); }} className="bg-[#29292c] rounded-xl border border-white/10 px-3 py-2 text-xs">Profil Değiştir</button>
      </header>}
      {!isChildProfile && <Header
        currentScreen={currentScreen}
        appMode={appMode}
        setAppMode={setAppMode}
        onOpenDownloads={isTvMode()?()=>setCurrentScreen('downloads'):undefined}
        onOpenSettings={isTvMode()&&isAdminProfile?()=>setCurrentScreen('settings'):undefined}
        onOpenSearch={() => setIsSearchOpen(true)}
        onOpenCast={() => {if(activePlayerMedia)setCastCandidate('audioTracks' in activePlayerMedia?activePlayerMedia:null);setIsCastOpen(true);}}
        isCastConnected={isCastConnected}
        userEmail={userEmail}
        onOpenProfile={() => setIsProfileOpen(true)}
      />}

      {isTvMode() && appMode==='app' && !isChildProfile && currentScreen!=='onboarding' && <nav className="tv-experience-nav" aria-label="TV ana menü">{([['all','Tümü'],['live','Canlı TV'],['movie','Filmler'],['series','Diziler'],['favorites','Favoriler'],['history','Geçmiş']] as const).map(([id,label])=>{const catalogTab=id==='all'||id==='live'||id==='movie'||id==='series';const active=catalogTab?currentScreen==='catalog'&&tvActiveTab===id:currentScreen===id;return <button key={id} aria-current={active?'page':undefined} onClick={()=>{if(catalogTab){setTvTabRequest(prev=>({tab:id,seq:(prev?.seq||0)+1}));setTvActiveTab(id);handleNavigateToCatalog();}else{setTvTabRequest(null);setCurrentScreen(id);}}} ><span className="theme-menu-icon" aria-hidden="true">{menuIcon(visualTheme,id)}</span>{label}</button>;})}</nav>}
      {/* Main View Port */}
      <main className="flex-1 w-full pt-16 flex flex-col">
        {appMode === 'prd' && !isChildProfile ? (
          <PrdHub onBackToApp={() => setAppMode('app')} />
        ) : (
          <>
            {!isChildProfile && currentScreen === 'onboarding' && (
              <OnboardingScreen
                onContinueAsGuest={() => {
                  setCurrentScreen('playlists');
                  showToast('Misafir oturumu ile giriş yapıldı.');
                }}
                onSignInWithGoogle={() => {
                  setUserEmail('bahritugtekin@gmail.com');
                  setCurrentScreen('playlists');
                  showToast('Google Hesabı ile giriş yapıldı.');
                }}
              />
            )}

            {!isChildProfile && currentScreen === 'playlists' && (
              <>
              {isTvMode() && <div className="flex gap-3 px-4 py-2"><button className="rounded-xl bg-[#29292c] px-4 py-2" onClick={()=>setCurrentScreen('settings')}>Ayarlar’a dön</button>{playlists.length>0&&<button className="rounded-xl bg-[#0566d9] px-4 py-2" onClick={handleNavigateToCatalog}>Kataloğa dön</button>}</div>}
              <PlaylistsScreen
                playlists={playlists}
                stats={stats}
                onOpenAddModal={handleOpenAddModal}
                onSelectPlaylist={handleSelectPlaylist}
                onRefreshPlaylist={handleRefreshPlaylist}
                onDeletePlaylist={handleDeletePlaylist}
                onUpdatePlaylist={handleUpdatePlaylist}
              />
              </>
            )}

            {currentScreen === 'catalog' && (
              <CatalogScreen
                key={historyProfileId+'_'+(activePlaylist?.id||'all')+'_'+(categoryShortcut?JSON.stringify(categoryShortcut):'normal')}
                categoryShortcut={categoryShortcut}
                onExitShortcut={()=>{setCategoryShortcut(null);setCurrentScreen('favorites');}}
                tvTabRequest={isTvMode()&&!categoryShortcut?tvTabRequest:null}
                onTvTabChange={setTvActiveTab}
                profileId={historyProfileId}
                watchHistory={watchHistory}
                catalog={decoratedCatalog}
                isChildMode={Boolean(isChildProfile)}
                continueWatching={continueWatching}
                onResumeHistory={(item) => { void handlePlayFromHistory(item); }}
                onOpenFollowed={(item,season,episode)=>{if(canAccessMedia(item)){setCatalogTargetSeason(season);setFollowEpisode(episode);setSelectedSeriesItem(item);}}}
                activePlaylist={activePlaylist}
                onBackToPlaylists={() => { if (!isChildProfile) setCurrentScreen('playlists'); }}
                onRetryCatalog={() => { if(activePlaylist)void handleRefreshPlaylist(activePlaylist.id); }}
                onPlayMedia={safePlay}
                onDownloadMedia={handleDownloadMedia}
                onScheduleMedia={(item) => { if (!isChildProfile) setScheduleSelection([item]); }}
                onToggleFavorite={handleToggleFavorite}
                onOpenSeriesDetail={(item) => { if (canAccessMedia(item)) { setCatalogTargetSeason(undefined); setFollowEpisode(undefined); setSelectedSeriesItem(item); } }}
                onOpenTmdbInfo={(item) => { if (canAccessMedia(item)) setTmdbInfoItem(item); }}
                onOpenEpgGuide={(item) => { if (canAccessMedia(item)) setEpgGuideItem(item); }}
                isCatalogLoading={isCatalogLoading}
              />
            )}

            {!isChildProfile && currentScreen === 'downloads' && (
              <DownloadsScreen
                downloads={downloads}
                watchHistory={watchHistory}
                scheduledDownloads={scheduledDownloads}
                onRefreshScheduled={() => void refreshScheduled()}
                onCancelScheduled={(id) => { void ScheduleService.cancel(id).then(() => refreshScheduled()).catch(err => showToast(String(err))); }}
                stats={stats}
                onPlayMedia={handlePlayDownloadedItem}
                onOpenDownloadedFile={handleOpenDownloadedFile}
                onOpenCatalog={handleOpenCatalogFromDownload}
                onPauseAll={handlePauseAll}
                onResumeAll={handleResumeAll}
                onClearCompleted={handleClearCompleted}
                onTogglePauseItem={handleTogglePauseItem}
                onCancelItem={handleCancelItem}
                onDeleteItem={handleDeleteDownload}
                onPromoteItem={handlePromoteItem}
              />
            )}

            {!isChildProfile && currentScreen === 'favorites' && (
              <FavoritesScreen
                key={historyProfileId}
                profileId={historyProfileId}
                onOpenInfo={item=>item.type==='live'?setEpgGuideItem(item):setTmdbInfoItem(item)}
                allowCategory={row=>trFilter({category:row.name,type:row.tab})}
                favorites={allFavoritesList}
                onPlayMedia={(item) => {
                  setWatchHistory(WatchHistoryService.record(historyProfileId, item));
                  if (item.type === 'series') {
                    setSelectedSeriesItem(item);
                  } else {
                    safePlay(item);
                  }
                }}
                onRemoveFavorite={handleToggleFavorite}
                onOpenCategory={row=>{setTvTabRequest(null);const target=playlists.find(p=>p.id===row.playlistId);if(!target){showToast('Playlist bulunamadı.');return;}handleSelectPlaylist(target);setCategoryShortcut(row);}}
                 onOpenCatalog={handleNavigateToCatalog}
              />
            )}

            {currentScreen === 'history' && (
              <WatchHistoryScreen
                entries={watchHistory.filter(e => trFilter(e.media) && (!isChildProfile || FamilyProfilesService.allows(activeFamilyProfile, e.media as MediaItem)))}
                isChildMode={Boolean(isChildProfile)}
                onPlay={(item) => { void handlePlayFromHistory(item); }}
                onRemove={(id) => setWatchHistory(WatchHistoryService.remove(historyProfileId, id))}
                onComplete={(id) => setWatchHistory(WatchHistoryService.complete(historyProfileId, id))}
                onClear={() => setWatchHistory(WatchHistoryService.clear(historyProfileId))}
                onBack={() => setCurrentScreen('catalog')}
              />
            )}
            {isAdminProfile && currentScreen === 'settings' && (
              <SettingsScreen
                onOpenPlaylists={isTvMode()?()=>setCurrentScreen('playlists'):undefined}
                catalog={catalogItems}
                stats={stats}
                onClearCache={handleClearCache}
                onResetApp={handleResetApp}
              />
            )}
          </>
        )}
      </main>

      {/* Bottom Nav: Only visible when in 'app' mode and not in onboarding */}
      {appMode === 'app' && !isTvMode() && !isChildProfile && currentScreen !== 'onboarding' && (
        <BottomNav
          currentScreen={currentScreen}
          onSelectScreen={(s) => {
            if (s === 'catalog') handleNavigateToCatalog();
            else setCurrentScreen(s);
          }}
          activeDownloadsCount={activeDownloadsCount}
          favoritesCount={allFavoritesList.length}
        />
      )}

      {isChildProfile && <button onClick={() => setCurrentScreen(currentScreen === 'history' ? 'catalog' : 'history')}
        className="fixed bottom-5 right-5 z-40 rounded-full bg-[#00f0ff] text-[#00363a] px-4 py-3 text-xs font-bold shadow-xl">
        {currentScreen === 'history' ? 'Kataloğa Dön' : '🕘 Geçmiş'}
      </button>}

      {/* Add Playlist Modal */}
      {isAdminProfile && <AddPlaylistModal
        initialType={addModalType}
        isOpen={isAddModalOpen}
        onClose={() => setIsAddModalOpen(false)}
        onAddPlaylist={handleAddPlaylist}
      />}

      <EpgGuideModal
        channel={epgGuideItem}
        playlist={activePlaylist}
        onClose={() => setEpgGuideItem(null)}
        onPlay={safePlay}
      />

      <TmdbInfoModal
        media={tmdbInfoItem}
        profileId={historyProfileId}
        catalog={relatedCatalog}
        isChildMode={Boolean(isChildProfile)}
        onSelectRelated={item => { if (canAccessMedia(item)) setTmdbInfoItem(item); }}
        onClose={() => setTmdbInfoItem(null)}
        onPlay={safePlay}
        onDownload={handleDownloadMedia}
        onFavorite={id=>{handleToggleFavorite(id);setTmdbInfoItem(prev=>prev?.id===id?{...prev,isFavorite:!prev.isFavorite}:prev);}}
        onSchedule={item=>{if(!isChildProfile)setScheduleSelection([item]);}}
        onOpenSeries={(item) => { setCatalogTargetSeason(undefined); setFollowEpisode(undefined); setSelectedSeriesItem(item); }}
      />

      {/* Series Detail & Episodes Selection Modal */}
      <SeriesDetailModal
        seriesItem={selectedSeriesItem}
        isFavorite={!!selectedSeriesItem && activeFavoriteItems.some(item=>item.id===selectedSeriesItem.id)}
        onToggleFavorite={item=>handleToggleFavorite(item.id,item)}
        activePlaylist={activePlaylist}
        isOpen={!!selectedSeriesItem}
        onClose={() => { setSelectedSeriesItem(null); setCatalogTargetSeason(undefined); setFollowEpisode(undefined); }}
        onPlayEpisode={(episode, seriesItem, upcoming) => { if (canAccessMedia(seriesItem)) handlePlayEpisode(episode, seriesItem, upcoming); }}
        onDownloadEpisode={handleDownloadEpisode}
        onScheduleEpisodes={handleScheduleEpisodes}
        initialSeason={catalogTargetSeason}
        initialEpisode={followEpisode}
        profileId={historyProfileId}
      />

      {scheduleSelection.length > 0 && !isChildProfile && <ScheduleDownloadModal
        items={scheduleSelection}
        onClose={() => setScheduleSelection([])}
        onSaved={() => {
          setScheduleSelection([]);
          void refreshScheduled();
          setCurrentScreen('downloads');
          showToast('Zamanlanmış indirme kuyruğuna eklendi.');
        }}
      />}

      {/* Real Video Player Modal */}
      {activePlayerMedia && <Suspense fallback={<div className="fixed inset-0 z-[100] bg-black/90 flex items-center justify-center text-[#00f0ff]">Oynatıcı hazırlanıyor…</div>}><VideoPlayerModal
        key={activePlayerMedia.id}
        profileId={historyProfileId}
        media={activePlayerMedia}
        initialPosition={watchHistory.find(entry => entry.id === activePlayerMedia.id && !entry.completed)?.positionSeconds}
        isOpen={!!activePlayerMedia}
        onClose={() => setActivePlayerMedia(null)}
        onProgress={(media, positionSeconds, durationSeconds, completed) => {
          const entries = WatchHistoryService.record(historyProfileId, media, positionSeconds, durationSeconds, completed);
          if (profileRef.current === historyProfileId) setWatchHistory(entries);
        }}
      /></Suspense>}

      {familyDialogMode && isAdminProfile && <FamilyProfilesModal
        mode={familyDialogMode}
        configuration={familyConfiguration}
        catalog={catalogItems}
        activePlaylistName={activePlaylist?.name}
        onCreate={(config) => { setFamilyConfiguration(config); setCurrentProfileId('parent'); setFamilyDialogMode('manage'); showToast('Çocuk profili hazır. Şimdi erişim kategorilerini seç.'); }}
        onSave={(config) => { FamilyProfilesService.save(config); setFamilyConfiguration(config); setFamilyDialogMode(null); showToast('Profil ayarları kaydedildi.'); }}
        onSelect={selectFamilyProfile}
        onClose={() => setFamilyDialogMode(null)}
      />}

      {isCloudBackupOpen && isAdminProfile && <CloudBackupModal
        onClose={() => setIsCloudBackupOpen(false)}
        onRestored={() => {
          setIsCloudBackupOpen(false);
          window.location.reload();
        }}
      />}

      {!isChildProfile && isCastOpen && <CastModal state={castState} media={castCandidate} onClose={()=>setIsCastOpen(false)} onChange={updateCast} onSend={sendToTv}/>}
      {!isChildProfile && isCastConnected && !isCastOpen && <button onClick={()=>setIsCastOpen(true)} className="fixed left-3 right-3 bottom-24 z-40 rounded-xl bg-[#12353a] border border-[#00f0ff]/40 p-2 text-xs text-[#00f0ff] truncate">TV · {castState.name} · {castState.title||'Yayın seç'} · Kontroller</button>}

      {/* Quick Search Dialog Modal */}
      {isSearchOpen && (
        <div className="fixed inset-0 z-50 flex items-start justify-center pt-20 px-4 bg-black/80 backdrop-blur-sm">
          <div className="w-full max-w-md bg-[#1c1b1d] rounded-3xl p-4 border border-white/10 shadow-2xl flex flex-col gap-3">
            <div className="relative flex items-center">
              <SearchIcon className="w-4 h-4 absolute left-3.5 text-[#00f0ff]" />
              <input
                autoFocus
                type="text"
                value={globalSearchTerm}
                onChange={(e) => setGlobalSearchTerm(e.target.value)}
                placeholder="Kanal veya içerik adı yazın..."
                className="w-full bg-[#201f21] rounded-2xl pl-11 pr-10 py-3 text-xs text-[#e5e1e4] placeholder:text-[#849495] border border-white/5 focus:outline-none focus:border-[#00f0ff]/50"
              />
              <button
                onClick={() => setIsSearchOpen(false)}
                className="absolute right-3 text-[#b9cacb] hover:text-white cursor-pointer"
              >
                <CloseIcon className="w-4 h-4" />
              </button>
            </div>
            <div className="flex flex-col gap-1 max-h-60 overflow-y-auto no-scrollbar">
              {relatedCatalog.length === 0 ? (
                <div className="p-4 text-center text-xs text-[#849495]">
                  Arama yapmak için önce bir playlist ekleyin.
                </div>
              ) : (
                relatedCatalog
                  .filter(
                    (c) =>
                      !globalSearchTerm ||
                      c.title.toLowerCase().includes(globalSearchTerm.toLowerCase()) ||
                      c.category.toLowerCase().includes(globalSearchTerm.toLowerCase())
                  )
                  .map((item) => (
                    <button
                      key={item.id}
                      onClick={() => {
                        setIsSearchOpen(false);
                        if (item.type === 'series') {
                          setSelectedSeriesItem(item);
                        } else {
                          safePlay(item);
                        }
                      }}
                      className="flex items-center justify-between p-2 rounded-xl hover:bg-[#201f21] text-left transition-colors cursor-pointer"
                    >
                      <div className="flex items-center gap-2.5 min-w-0">
                        <img
                          src={item.poster}
                          alt=""
                          className="w-9 h-9 rounded-lg object-cover shrink-0"
                          onError={(e) => {
                            (e.target as HTMLImageElement).src =
                              'https://images.unsplash.com/photo-1594909122845-11baa439b7bf?w=400&auto=format&fit=crop&q=80';
                          }}
                        />
                        <div className="flex flex-col min-w-0">
                          <span className="font-headline text-xs font-semibold text-white truncate">
                            {item.title}
                          </span>
                          <span className="text-[10px] text-[#b9cacb]">{item.category}</span>
                        </div>
                      </div>
                      <PlayCircle className="w-5 h-5 text-[#00f0ff] shrink-0" />
                    </button>
                  ))
              )}
            </div>
          </div>
        </div>
      )}

      {/* Profile Dialog */}
      {isProfileOpen && !isChildProfile && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/80 backdrop-blur-sm">
          <div className="w-full max-w-sm bg-[#1c1b1d] rounded-3xl p-5 border border-white/10 shadow-2xl flex flex-col gap-4 text-center items-center">
            <div className="w-16 h-16 rounded-full bg-gradient-to-tr from-[#0566d9] to-[#00f0ff] flex items-center justify-center text-white text-2xl font-bold shadow-lg">
              BT
            </div>
            <div className="flex flex-col">
              <span className="font-headline text-base font-bold text-white">Bahri Tuğtekin</span>
              <span className="text-xs text-[#00f0ff] font-mono">{userEmail}</span>
              <span className="text-[11px] text-[#4edea3] mt-1 font-semibold">
                ✓ Kalıcı Depolama Etkin
              </span>
            </div>
            <div className="w-full grid grid-cols-2 gap-2 text-xs">
              <div className="p-2.5 rounded-xl bg-[#201f21] border border-white/5">
                <span className="text-[10px] text-[#849495] block">Bağlı Playlist</span>
                <span className="font-headline font-bold text-sm text-white">
                  {playlists.length} Adet
                </span>
              </div>
              <div className="p-2.5 rounded-xl bg-[#201f21] border border-white/5">
                <span className="text-[10px] text-[#849495] block">İndirilen Arşiv</span>
                <span className="font-headline font-bold text-sm text-[#00f0ff]">
                  {downloads.length} Öğe
                </span>
              </div>
            </div>
            <div className="flex flex-col gap-2 w-full pt-1">
              {isAdminProfile && <button onClick={() => { setIsProfileOpen(false); setIsCloudBackupOpen(true); }}
                className="w-full py-3 rounded-xl bg-[#28333a] text-[#bafaff] border border-[#00f0ff]/20 text-sm font-bold">
                ☁️ Google Drive · Yedekle ve Geri Yükle
              </button>}
              {isAdminProfile && <button onClick={startFamilySetup}
                className="w-full py-3 rounded-xl bg-[#00f0ff] text-[#00363a] text-sm font-bold">
                {familyConfiguration ? 'Aile Profillerini Yönet' : 'Çocuk Profili ve PIN Oluştur'}
              </button>}
              {familyConfiguration && <button onClick={() => { setIsProfileOpen(false); setActivePlayerMedia(null); setCurrentProfileId(null); }}
                className="w-full py-2.5 rounded-xl bg-[#26262a] text-white text-xs font-semibold border border-white/10">
                Profil Değiştir
              </button>}
              <button
                onClick={() => {
                  setCurrentScreen('onboarding');
                  setIsProfileOpen(false);
                  showToast('Başlangıç ekranına geçildi.');
                }}
                className="w-full py-2.5 rounded-full bg-[#201f21] hover:bg-[#2a2a2c] text-xs font-semibold text-[#ffb4ab] border border-white/5 cursor-pointer"
              >
                Başlangıç Ekranı
              </button>
              <button
                onClick={() => setIsProfileOpen(false)}
                className="w-full py-2.5 rounded-full bg-[#00f0ff] text-[#00363a] font-headline text-xs font-bold shadow-[0_0_10px_rgba(0,240,255,0.4)] cursor-pointer"
              >
                Kapat
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

