export const themes=['classic','kids','family','premium','horror','action','comedy'] as const;
export type ThemeId=typeof themes[number];
export const themeLabels:Record<ThemeId,string>={classic:'Klasik',kids:'Çocuk · Keşif Dünyası',family:'Aile Gecesi',premium:'Premium',horror:'Korku',action:'Aksiyon',comedy:'Komedi'};
export function profileTheme(p?:{kind:string;theme?:string}|null):ThemeId{if(p?.kind==='child')return p.theme==='classic'?'classic':'kids';return themes.includes(p?.theme as ThemeId)?p!.theme as ThemeId:'classic';}
const icons:Record<ThemeId,string[]>={classic:['▦','📺','🎬','🎞️','♥','◷'],kids:['🌟','📺','🍿','🎬','⭐','🕒'],family:['🏠','📺','🍿','🎬','💛','🕒'],premium:['▦','▣','🎬','▤','♥','◷'],horror:['🌙','📺','🎬','🎞️','♥','◷'],action:['⚡','📺','🎬','🎞️','★','◷'],comedy:['😄','📺','🍿','🎬','♥','🕒']};
export function menuIcon(theme:ThemeId,id:string){return icons[theme][['all','live','movie','series','favorites','history'].indexOf(id)]||'▦';}
export function categoryIcon(name:string){const n=name.toLocaleLowerCase('tr');return /çocuk|animasyon/.test(n)?'🧸':/spor/.test(n)?'⚽':/komedi/.test(n)?'😄':/korku/.test(n)?'🌙':/aksiyon/.test(n)?'⚡':/belgesel/.test(n)?'🌍':/aile/.test(n)?'🏠':'🎬';}
