import { isAdultCategory } from './smartTrFilter';
import type {ThemeId} from './profileThemes';
import type { MediaItem } from '../types';

export type ChildAge = 3 | 7 | 13 | 16;
export interface FamilyProfile {
  id: string;
  name: string;
  kind: 'adult' | 'child';
  role?: 'admin' | 'member';
  ageLimit?: ChildAge;
  icon?: string;
  theme?: ThemeId;
  pinSalt?: string;
  pinHash?: string;
  childPolicyVersion?: number;
  previousChildPermissions?: { categories:string[]; itemIds:string[] };
  allowedCategories: string[];
  allowedItemIds: string[];
}
export interface FamilyConfiguration {
  version: 1;
  pinDisabled?: boolean;
  profiles: FamilyProfile[];
  pinSalt: string;
  pinHash: string;
}

const CONFIG_KEY = 'xiptvplay_family_profiles_v1';
const ATTEMPTS_KEY = 'xiptvplay_family_pin_attempts_v1';

const hex = (array: Uint8Array) => Array.from(array, b => b.toString(16).padStart(2, '0')).join('');
const bytes = (hexString: string) => new Uint8Array((hexString.match(/.{2}/g) || []).map(part => parseInt(part, 16)));

async function hashPin(pin: string, salt: string): Promise<string> {
  const material = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({
    name: 'PBKDF2', salt: bytes(salt) as BufferSource, iterations: 180000, hash: 'SHA-256',
  }, material, 256);
  return hex(new Uint8Array(bits));
}

export const FamilyProfilesService = {
  get(): FamilyConfiguration | null {
    try {
      const value = localStorage.getItem(CONFIG_KEY);
      if (!value) return null;
      const config = JSON.parse(value) as FamilyConfiguration;
      if(!(config?.version === 1 && Array.isArray(config.profiles) && config.profiles.length >= 1 && typeof config.pinSalt === 'string' && typeof config.pinHash === 'string'))return null;
      let changed=false;
      const profiles=config.profiles.map(p=>{if(p.kind!=='child'||p.childPolicyVersion===2)return p;changed=true;return {...p,childPolicyVersion:2,previousChildPermissions:{categories:[...p.allowedCategories],itemIds:[...p.allowedItemIds]},allowedCategories:[],allowedItemIds:[]};});
      const next={...config,profiles};if(changed)localStorage.setItem(CONFIG_KEY,JSON.stringify(next));return next;
    } catch { return null; }
  },
  async create(pin: string, childName: string, ageLimit: ChildAge): Promise<FamilyConfiguration> {
    if (!/^\d{4,6}$/.test(pin)) throw new Error('PIN 4-6 rakam olmalı.');
    const salt = hex(crypto.getRandomValues(new Uint8Array(16)));
    const config: FamilyConfiguration = {
      version: 1,
      pinSalt: salt,
      pinHash: await hashPin(pin, salt),
      profiles: [
        { id: 'parent', name: 'Ana Profil', kind: 'adult', role: 'admin', allowedCategories: [], allowedItemIds: [] },
        { id: 'child', name: childName.trim() || 'Çocuk', kind: 'child', ageLimit, childPolicyVersion:2, allowedCategories: [], allowedItemIds: [] },
      ],
    };
    localStorage.setItem(CONFIG_KEY, JSON.stringify(config));
    return config;
  },
  save(config: FamilyConfiguration): void {
    localStorage.setItem(CONFIG_KEY, JSON.stringify(config));
  },
  async add(config: FamilyConfiguration, options: { name: string; kind: 'adult' | 'child'; ageLimit?: ChildAge; pin?: string; copyFromId?: string }): Promise<FamilyConfiguration> {
    const name = options.name.trim().slice(0, 32);
    if (!name) throw new Error('Profil adı gerekli.');
    if (options.pin && !/^\d{4,6}$/.test(options.pin)) throw new Error('PIN 4–6 rakam olmalı.');
    const template = options.copyFromId ? config.profiles.find(p => p.id === options.copyFromId && p.kind === 'child') : null;
    const profile: FamilyProfile = {
      id: 'profile-' + crypto.randomUUID(), name, kind: options.kind, role: 'member',
      ageLimit: options.kind === 'child' ? (options.ageLimit || 7) : undefined,
      childPolicyVersion: options.kind==='child'?2:undefined,
      allowedCategories: options.kind === 'child' && template && template.ageLimit===(options.ageLimit||7) ? [...template.allowedCategories] : [],
      allowedItemIds: options.kind === 'child' && template && template.ageLimit===(options.ageLimit||7) ? [...template.allowedItemIds] : [],
    };
    if (options.kind === 'adult' && options.pin) {
      profile.pinSalt = hex(crypto.getRandomValues(new Uint8Array(16)));
      profile.pinHash = await hashPin(options.pin, profile.pinSalt);
    }
    const next = { ...config, profiles: [...config.profiles, profile] };
    this.save(next);
    return next;
  },
  async setProfilePin(config: FamilyConfiguration, id: string, pin: string): Promise<FamilyConfiguration> {
    if(id==='parent')throw new Error('Yönetici PIN’i çocuk koruması için korunur.');
    if(pin&&!/^\d{4,6}$/.test(pin))throw new Error('PIN 4–6 rakam olmalı.');
    const salt=pin?hex(crypto.getRandomValues(new Uint8Array(16))):undefined;
    const hash=salt?await hashPin(pin,salt):undefined;
    return {...config,profiles:config.profiles.map(p=>p.id===id&&p.kind==='adult'?{...p,pinSalt:salt,pinHash:hash}:p)};
  },
  delete(config: FamilyConfiguration, id: string): FamilyConfiguration {
    if (id === 'parent') throw new Error('Ana Profil silinemez.');
    const next = { ...config, profiles: config.profiles.filter(p => p.id !== id) };
    this.save(next);
    return next;
  },
  async changeGlobalPin(config: FamilyConfiguration, pin: string): Promise<FamilyConfiguration> {
    if(pin && !/^\d{4,6}$/.test(pin))throw new Error('PIN 4–6 rakam olmalı.');
    const salt=pin?hex(crypto.getRandomValues(new Uint8Array(16))):'';
    const next={...config,pinDisabled:!pin,pinSalt:salt,pinHash:pin?await hashPin(pin,salt):'',profiles:config.profiles.map(p=>({...p,pinSalt:undefined,pinHash:undefined}))};
    localStorage.removeItem(ATTEMPTS_KEY);return next;
  },
  async verifyProfilePin(pin: string, profile: FamilyProfile, config: FamilyConfiguration): Promise<boolean> {
    if(config.pinDisabled===true)return true;
    if (profile.id === 'parent') return this.verifyPin(pin, config);
    if (!profile.pinHash || !profile.pinSalt) return this.verifyPin(pin, config);
    return this.verifyPin(pin, { ...config, pinHash: profile.pinHash, pinSalt: profile.pinSalt });
  },
  async verifyPin(pin: string, config: FamilyConfiguration): Promise<boolean> {
    if(config.pinDisabled===true)return true;
    let guard: { count: number; until: number } = { count: 0, until: 0 };
    try { guard = JSON.parse(localStorage.getItem(ATTEMPTS_KEY) || '{}'); } catch {}
    if ((guard.until || 0) > Date.now()) {
      throw new Error('Çok sayıda hatalı deneme. 30 saniye sonra yeniden deneyin.');
    }
    if (!/^\d{4,6}$/.test(pin)) return false;
    const actual = await hashPin(pin, config.pinSalt);
    const valid = actual.length === config.pinHash.length && actual.split('').reduce((v, char, i) => v | (char.charCodeAt(0) ^ config.pinHash.charCodeAt(i)), 0) === 0;
    if (valid) {
      localStorage.removeItem(ATTEMPTS_KEY);
    } else {
      const count = (guard.count || 0) + 1;
      localStorage.setItem(ATTEMPTS_KEY, JSON.stringify({ count: count >= 5 ? 0 : count, until: count >= 5 ? Date.now() + 30000 : 0 }));
    }
    return valid;
  },
  categoryKey(item: MediaItem): string {
    return `${item.playlistId || ''}::${item.type}::${(item.category || 'Genel').trim()}`;
  },
  allows(profile: FamilyProfile | null, item: MediaItem): boolean {
    if (!profile || profile.kind === 'adult') return true;
    if (profile.childPolicyVersion !== 2 || isAdultCategory(item.category) || isAdultCategory(item.title)) return false;
    return profile.allowedItemIds.includes(item.id) || (Boolean(item.parentSeriesId) && profile.allowedItemIds.includes(item.parentSeriesId!)) || profile.allowedCategories.includes(this.categoryKey(item));
  },
};
