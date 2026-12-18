/*
Base : auralys.my.id
Author : ZenzzXD
cuma ambil liriknya doang, rikuesan orang :v

Reference port for Kana Multi-Provider Lyrics Engine.
- Only metadata + lyrics endpoints are used.
- ytPlayer() (audio/video stream extraction) is INTENTIONALLY NOT PORTED.
  Kana does not stream audio via the scraper; playback uses NewPipeExtractor.
*/

const axios = require('axios')

const headers = {
  'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0',
  'Accept-Language': 'id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7'
}

const cache = {}

function walk(value, fn) {
  if (!value || typeof value !== 'object') return
  if (fn(value) === false) return
  for (const key in value) walk(value[key], fn)
}

function norm(value) {
  return String(value || '').toLowerCase().replace(/\(.*?\)|\[.*?\]|feat\.?|ft\.?/g, '').replace(/[^a-z0-9]+/g, ' ').trim()
}

function best(list, title, artist, duration, keys) {
  let pick = null
  let score = -Infinity
  for (const item of list || []) {
    const t = norm(item[keys.title])
    const a = norm(item[keys.artist])
    let d = Number(item[keys.duration] || 0)
    if (d > 10000) d = d / 1000
    let value = 0
    if (t && title) value += t === norm(title) ? 4 : (t.includes(norm(title)) || norm(title).includes(t)) ? 2 : 0
    if (a && artist) value += a === norm(artist) ? 2 : (a.includes(norm(artist)) || norm(artist).includes(a)) ? 1 : 0
    if (d && duration) value += Math.abs(d - duration) <= 3 ? 3 : Math.abs(d - duration) <= 10 ? 1 : -Math.abs(d - duration) / 60
    if (value > score) { score = value; pick = item }
  }
  return pick
}

function lrcTime(seconds) {
  const v = Math.max(0, Number(seconds) || 0)
  const m = Math.floor(v / 60), s = Math.floor(v % 60), c = Math.floor((v % 1) * 100)
  return `${String(m).padStart(2,'0')}:${String(s).padStart(2,'0')}.${String(c).padStart(2,'0')}`
}

function toSeconds(value) {
  const t = String(value || '').trim()
  if (t.endsWith('ms')) return Number(t.slice(0,-2)) / 1000
  if (t.endsWith('s')) return Number(t.slice(0,-1))
  return t.split(':').reduce((a,p) => a*60 + Number(p||0), 0)
}

function cleanText(value) {
  return String(value || '')
    .replace(/<br\s*\/?>/gi, '\n').replace(/<[^>]+>/g, '')
    .replace(/&amp;/g,'&').replace(/&lt;/g,'<').replace(/&gt;/g,'>')
    .replace(/&quot;/g,'"').replace(/&#0?39;/g,"'").replace(/&#8217;/g,"'")
    .replace(/&#8211;/g,'-').replace(/&nbsp;/g,' ').trim()
}

function ttmlToLrc(xml) {
  const lines = []
  const blocks = String(xml||'').matchAll(/<p\b[^>]*\bbegin="([^"]+)"[^>]*>([\s\S]*?)<\/p>/gi)
  for (const b of blocks) {
    const t = cleanText(b[2]).replace(/\s+/g,' ').trim()
    if (t) lines.push(`[${lrcTime(toSeconds(b[1]))}]${t}`)
  }
  return lines.join('\n')
}

function normalizeLrc(text) {
  const raw = String(text||'').replace(/^\uFEFF/,'').trim()
  const lines = raw.split(/\r?\n/).filter(l => /^\[\d{1,3}:\d{2}([.:]\d{1,3})?\]/.test(l.trim()))
  return (lines.length ? lines : raw.split(/\r?\n/)).join('\n').trim()
}

async function ytRequest(endpoint, body, client, clientId, host) {
  const url = `${host||'https://music.youtube.com'}/youtubei/v1/${endpoint}?prettyPrint=false`
  const context = { clientName: client.clientName, clientVersion: client.clientVersion, gl: client.gl||'ID', hl: client.hl||'en', ...client }
  if (cache.visitorData) context.visitorData = cache.visitorData
  const r = await axios.post(url, { context:{client:context}, ...body }, {
    headers: { ...headers,'Content-Type':'application/json','X-Goog-Api-Format-Version':'1','X-YouTube-Client-Name':clientId,'X-YouTube-Client-Version':client.clientVersion,'Origin':host||'https://music.youtube.com','X-Origin':host||'https://music.youtube.com','Referer':`${host||'https://music.youtube.com'}/`,...(cache.visitorData?{'X-Goog-Visitor-Id':cache.visitorData}:{}) }
  })
  if (r.data?.responseContext?.visitorData) cache.visitorData = r.data.responseContext.visitorData
  return r.data
}

async function ytSearch(query) {
  const req = async p => ytRequest('search', { query, ...(p?{params:p}:{}) }, { clientName:'WEB_REMIX', clientVersion:'1.20260707.12.00' }, '67')
  let d = await req('EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D')
  const songs=[]; const seen=new Set()
  const parse = v => walk(v, item => {
    const r = item.musicResponsiveListItemRenderer; if (!r) return
    const flex = (r.flexColumns||[]).map(c => c.musicResponsiveListItemFlexColumnRenderer?.text?.runs?.map(x=>x.text).join('') || '')
    if (!flex[0]) return
    let vid=null; walk(r, n=>{ if(!vid && n.watchEndpoint?.videoId) vid = n.watchEndpoint.videoId })
    if (!vid || seen.has(vid)) return; seen.add(vid)
    const parts = String(flex[1]||'').split(' • ').map(x=>x.trim())
    const named = /^(Song|Video|Episode)$/i.test(parts[0]||'')
    const clock = String(flex[1]||'').match(/(\d{1,2}:)?\d{1,2}:\d{2}/g)
    const dur = clock ? clock[clock.length-1].split(':').reduce((a,p)=>a*60+Number(p),0) : 0
    const thumbs = r.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || []
    songs.push({ title:flex[0], artist: named?parts[1]||'':parts[0]||'', album: named?parts[2]||'':'', duration:dur, videoId:vid, type: named?parts[0]:'Song', thumbnail: thumbs.length?thumbs[thumbs.length-1].url:'' })
  })
  parse(d); if (!songs.length){ d = await req(); parse(d) }
  return songs.filter(s => /^(Song|Video|Episode)$/i.test(s.type))
}

async function ytNext(videoId) {
  const d = await ytRequest('next',{videoId},{clientName:'WEB_REMIX',clientVersion:'1.20260707.12.00'},'67')
  let lid=null; walk(d,n=>{ if(lid||!n.browseEndpoint) return; if(n.browseEndpointContextMusicConfig?.pageType==='MUSIC_PAGE_TYPE_TRACK_LYRICS') lid=n.browseEndpoint.browseId })
  return {data:d, lyricsId:lid}
}

async function ytLyrics(videoId) {
  const n = await ytNext(videoId); if (!n.lyricsId) return null
  const d = await ytRequest('browse',{browseId:n.lyricsId},{clientName:'WEB_REMIX',clientVersion:'1.20260707.12.00'},'67')
  let t=null; walk(d,node=>{ if(t||!node.musicDescriptionShelfRenderer) return; const r=node.musicDescriptionShelfRenderer.description?.runs||[]; const v=r.map(x=>x.text).join('').trim(); if(v) t=v })
  return t?{provider:'YouTube Music',lyrics:t,synced:false}:null
}

async function ytSubtitle(videoId) {
  try {
    const params = Buffer.from(`\n\u000b${videoId}`).toString('base64')
    const d = await axios.post('https://music.youtube.com/youtubei/v1/get_transcript?key=AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30&prettyPrint=false',{ context:{client:{clientName:'WEB',clientVersion:'2.20260708.00.00',gl:'ID',hl:'en',...(cache.visitorData?{visitorData:cache.visitorData}:{})},request:{internalExperimentFlags:[],useSsl:true},user:{lockedSafetyMode:false}}, params },{ headers:{...headers,'Content-Type':'application/json','X-Goog-Api-Format-Version':'1','X-YouTube-Client-Name':'1','X-YouTube-Client-Version':'2.20260708.00.00','Origin':'https://music.youtube.com','X-Origin':'https://music.youtube.com',...(cache.visitorData?{'X-Goog-Visitor-Id':cache.visitorData}:{})} })
    const cues = d?.actions?.[0]?.updateEngagementPanelAction?.content?.transcriptRenderer?.body?.transcriptBodyRenderer?.cueGroups || []
    const text = cues.map(c => c.transcriptCueGroupRenderer?.cues?.map(i=>i.transcriptCueRenderer?.cue?.simpleText).filter(Boolean).join(' ')).filter(Boolean).join('\n')
    if (text) return {provider:'YouTube Subtitle', lyrics:text, synced:false}
  } catch {}
  return null
}

// EXCLUDED: ytPlayer() not ported. Kana does not stream audio via scraper.

async function lrclib(title, artist, album, duration) {
  const cfg = { headers:{...headers,'User-Agent':'Auralys (Android)','Accept':'application/json'}, params:{track_name:title,artist_name:artist,album_name:album||undefined} }
  let r = await axios.get('https://lrclib.net/api/search', cfg)
  if (!r.data?.length) r = await axios.get('https://lrclib.net/api/search',{...cfg,params:{q:`${title} ${artist}`}})
  const track = best(r.data||[], title, artist, duration, {title:'trackName',artist:'artistName',duration:'duration'})
  if (!track) return null
  const l = track.syncedLyrics || track.plainLyrics
  return l?{provider:'LrcLib',lyrics:normalizeLrc(l),synced:!!track.syncedLyrics,track}:null
}

async function lrcRed(title, artist, duration) {
  const cfg = { headers:{...headers,'User-Agent':'Auralys (Android)','Accept':'application/json'}, params:{track:title,artist,duration:duration||undefined} }
  let r = await axios.get('https://lrc.red/api/v1', cfg); let hits = r.data?.results||[]
  if (!hits.length){ r = await axios.get('https://lrc.red/search.json',{...cfg,params:{q:`${title} ${artist}`}}); hits = r.data?.hits||[] }
  const hit = best(hits, title, artist, duration, {title:'track_name',artist:'artist_name',duration:'duration'}) || best(hits, title, artist, duration, {title:'title',artist:'artist',duration:'duration'})
  if (!hit) return null
  const url = hit.lyricsUrl || (hit.isrc ? `https://lrc.red/s/${hit.isrc}.ttml` : '')
  if (!url) return null
  const ttml = await axios.get(url, { headers:{...headers,'User-Agent':'Auralys (Android)'} })
  const l = ttmlToLrc(ttml.data)
  return l?{provider:'lrc.red',lyrics:l,synced:true,track:hit}:null
}

async function kugou(title, artist, duration) {
  const kg = {...headers,'User-Agent':'ktor-client','Accept':'application/json,text/html,text/plain'}
  const clean = v => String(v||'').replace(/\(.*?\)|（.*?）|「.*?」|『.*?』|<.*?>|《.*?》|〈.*?〉|＜.*?＞/g,'').trim()
  const creator = String(artist||'').replace(/,\s*/g,'、').replace(/\s*&\s*/g,'、').replace(/\./g,'').replace(/和/g,'、').replace(/\(.*?\)|（.*?）/g,'').trim()
  const q = `${clean(title)} - ${creator}`; const songs=[]
  for (const kw of [clean(title), q]) {
    const r = await axios.get('https://mobileservice.kugou.com/api/v3/search/song',{headers:kg,params:{version:9108,plat:0,pagesize:8,showtype:0,keyword:kw}})
    for (const it of r.data?.data?.info||[]) if (!songs.some(s=>s.hash===it.hash)) songs.push(it)
  }
  const song = best(songs, title, artist, duration, {title:'songname',artist:'singername',duration:'duration'})
  if (!song) return null
  const cands=[]
  const byHash = await axios.get('https://lyrics.kugou.com/search',{headers:kg,params:{ver:1,man:'yes',client:'pc',hash:song.hash,duration:Number(song.duration)*1000}})
  cands.push(...(byHash.data?.candidates||[]))
  if (!cands.length){
    const byKw = await axios.get('https://lyrics.kugou.com/search',{headers:kg,params:{ver:1,man:'yes',client:'pc',keyword:q,duration:Number(song.duration)*1000}})
    cands.push(...(byKw.data?.candidates||[]))
  }
  const c = best(cands, title, artist, duration, {title:'song',artist:'singer',duration:'duration'})
  if (!c) return null
  const dl = await axios.get('https://lyrics.kugou.cdkey/dk/smart-flash',{headers:kg,params:{fmt:'lrc',charset:'utf8',client:'pc',ver:1,id:c.id,accesskey:c.accesskey}})
  if (!dl.data?.content) return null
  const l = normalizeLrc(Buffer.from(dl.data.content,'base64').toString('utf8'))
  return l?{provider:'KuGou',lyrics:l,synced:true,track:c}:null
}

async function binimum(title, artist, album, duration) {
  const r = await axios.get('https://lyrics-api.binimum.org/',{headers:{...headers,'User-Agent':'Auralys (Android)','Accept':'application/json'},params:{track:title,artist,album:album||undefined,duration:duration||undefined}})
  const hits = r.data?.results||[]
  const hit = best(hits, title, artist, duration, {title:'track_name',artist:'artist_name',duration:'duration'})
  if (!hit) return null
  if (hit.lyricsUrl){ const t=await axios.get(hit.lyricsUrl,{headers:{...headers,'User-Agent':'Auralys (Android)'}}); const l=ttmlToLrc(t.data); return l?{provider:'BiniLyrics',lyrics:l,synced:true,track:hit}:null }
  if (hit.lyrics) return {provider:'BiniLyrics',lyrics:normalizeLrc(hit.lyrics),synced:hit.timing_type!=='none',track:hit}
  return null
}

async function unison(title, artist, album, duration) {
  const r = await axios.get('https://unison.boidu.dev/lyrics',{headers:{...headers,'User-Agent':'Auralys (Android)','Accept':'application/json'},params:{song:title,artist,album:album||undefined,duration:duration||undefined}})
  const e = r.data?.data; if (!r.data?.success || !e?.lyrics) return null
  const l = String(e.format||'').toLowerCase()==='ttml' ? ttmlToLrc(e.lyrics) : normalizeLrc(e.lyrics)
  return l?{provider:'Unison',lyrics:l,synced:e.syncType!=='none',track:e}:null
}

async function simpmusic(videoId) {
  if (!/^[A-Za-z0-9_-]{11}$/.test(videoId||'')) return null
  const r = await axios.get(`https://api-lyrics.simpmusic.org/v1/${videoId}`,{headers:{...headers,'User-Agent':'Auralys (Android)','Accept':'application/json'}})
  const e = r.data?.data?.[0]; if (!r.data?.success || !e) return null
  const l = e.syncedLyrics || e.richSyncLyrics || e.plainLyrics
  return l?{provider:'SimpMusic',lyrics:normalizeLrc(l),synced:!!(e.syncedLyrics||e.richSyncLyrics),track:e}:null
}

async function zemer(videoId) {
  const r = await axios.get('https://search.zemer.io/lyrics/resolve',{headers:{...headers,'User-Agent':'ktor-client','Accept':'application/json'},params:{videoId}})
  for (const s of r.data?.sources||[]) {
    let l = s.syncedLrc || s.synced || s.plain
    if (!l && s.url){ const t=(await axios.get(s.url,{headers:{...headers,'User-Agent':'Auralys (Android)'}})).data; l = String(t).includes('<tt') ? ttmlToLrc(t) : t }
    if (!l && s.feedUrl){
      const f=(await axios.get(s.feedUrl,{headers:{...headers,'User-Agent':'Auralys (Android)'}})).data
      const lines=f?.data?.[0]?.lines || f?.data?.[0]?.lyrics
      if (Array.isArray(lines)) l = lines.map(x=>`[${lrcTime(Number(x.start)/1000)}]${x.text}`).join('\n')
      else if (typeof lines==='string') l = lines
    }
    if (l) return {provider:'Zemer',lyrics:normalizeLrc(l),synced:!!(s.syncedLrc||s.synced),track:s}
  }
  return null
}

async function appleToken() {
  if (cache.appleToken) return cache.appleToken
  const home = await axios.get('https://beta.music.apple.com',{headers:{...headers,'User-Agent':'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0,Metrolist/4.3.5'}})
  const a = home.data.match(/\/assets\/index~[^/]+\.js/)?.[0]; if (!a) throw new Error('Apple asset not found')
  const s = await axios.get(`https://beta.music.apple.com${a}`,{headers:{...headers,'User-Agent':'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0'}})
  const t = s.data.match(/eyJ[A-Za-z0-9\-_=]+\.[A-Za-z0-9\-_=]+\.[A-Za-z0-9\-_=]+/)?.[0]; if (!t) throw new Error('Apple token not found')
  cache.appleToken = t; return t
}

async function appleMusic(query) {
  const token = await appleToken()
  const r = await axios.get('https://amp-api.music.apple.com/v1/catalog/us/search',{headers:{...headers,'Authorization':`Bearer ${token}`,'Origin':'https://music.apple.com','Referer':'https://music.apple.com/','User-Agent':'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0,Metrolist/4.3.5','Accept':'application/json','Accept-Language':'en-US,en;q=0.5'},params:{term:query,types:'songs',limit:25,l:'en-US',platform:'web','format[resources]':'map','include[songs]':'artists',extend:'artistUrl'}})
  return Object.values(r.data?.resources?.songs||{}).map(s=>({id:s.id,title:s.attributes?.name||'',artist:s.attributes?.artistName||'',album:s.attributes?.albumName||'',duration:Math.round(Number(s.attributes?.durationInMillis||0)/1000),isrc:s.attributes?.isrc||'',thumbnail:s.attributes?.artwork?.url||'',url:s.attributes?.url||''}))
}

async function paxsenix(title, artist, duration) {
  const songs = await appleMusic(`${title} ${artist}`)
  const song = best(songs, title, artist, duration, {title:'title',artist:'artist',duration:'duration'})
  if (!song) return null
  const token = await appleToken()
  try { const r = await axios.get('https://lyrics.paxsenix.org/apple-music/lyrics',{headers:{...headers,'Authorization':`Bearer ${token}`,'User-Agent':'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0','Accept':'application/json'},params:{id:song.id}}); const d=r.data; const l=d.ttmlContent?ttmlToLrc(d.ttmlContent):(d.plain||d.elrc||''); if (l) return {provider:'Paxsenix',lyrics:normalizeLrc(l),synced:!!(d.ttmlContent||d.elrc),track:song} } catch {}
  if (song.isrc){ try{ const t=await axios.get(`https://lrc.red/s/${song.isrc}.ttml`,{headers:{...headers,'User-Agent':'Auralys (Android)'}}); const l=ttmlToLrc(t.data); if (l) return {provider:'Paxsenix',lyrics:l,synced:true,track:song} } catch {} }
  return null
}

async function lyricsplus(title, artist, album, duration) {
  const bases = [cache.lyricsPlusBase,'https://lyricsplus.prjktla.my.id','https://lyricsplus.binimum.org','https://lyricsplus.atomix.one'].filter(Boolean)
  for (const base of bases) {
    try { const r=await axios.get(`${base.replace(/\/$/,'')}/v2/lyrics/get`,{headers:{...headers,'User-Agent':'Auralys (Android)','Accept':'application/json'},params:{title,artist,album:album||undefined,duration:duration||undefined},timeout:8000}); const lines=r.data?.lyrics||[]; const text=lines.map(x=>`[${lrcTime(Number(x.time||0)/1000)}]${cleanText(x.text)}`).filter(x=>x.replace(/\[[^\]]+\]/,'').trim()).join('\n'); if (text){ cache.lyricsPlusBase=base; return {provider:'LyricsPlus',lyrics:text,synced:true,track:r.data?.metadata||{}} } } catch {}
  }
  return null
}

async function lyrics(input) {
  const {title,artist,album,duration,videoId}=input
  const providers=[
    ()=>lrcRed(title,artist,duration), ()=>lrclib(title,artist,album,duration),
    ()=>kugou(title,artist,duration), ()=>binimum(title,artist,album,duration),
    ()=>unison(title,artist,album,duration), ()=>simpmusic(videoId),
    ()=>lyricsplus(title,artist,album,duration), ()=>paxsenix(title,artist,duration),
    ()=>zemer(videoId), ()=>ytLyrics(videoId), ()=>ytSubtitle(videoId)
  ]
  for (const p of providers){ try{ const r=await p(); if(r?.lyrics) return r }catch{} }
  return null
}

async function auralys(query) {
  const songs=await ytSearch(query); if (!songs.length) throw new Error('Song not found')
  const song=songs[0]; return { query, song, lyrics: await lyrics(song) }
}

module.exports = { ytSearch, ytNext, ytLyrics, ytSubtitle, lrclib, lrcRed, kugou, binimum, unison, simpmusic, zemer, appleMusic, paxsenix, lyricsplus, lyrics, auralys }

if (require.main === module) {
  auralys('negoro angin').then(r=>console.log(JSON.stringify(r,null,2))).catch(console.error)
}
