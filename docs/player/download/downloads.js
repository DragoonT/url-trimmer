import {showToast, initDropdown} from '../ui/ui.js';
import {addCreateCookieButton} from '../account/cookies.js';
import {exampleHome, exampleResponse, usesExample} from '../example/example.js';
import {icon} from '../ui/icons.js';
const panel=document.createElement('div');
panel.className='download-view';panel.hidden=true;
panel.innerHTML=`<form class="card download-form trim-page">
<div class="section-head"><h2>Trim URL</h2><button type="button" class="btn btn-ghost" id="downloadClose">Back to playlist</button></div>
<p class="trim-caption">URL</p>
<label class="trim-url">${icon('link')}<input class="input" name="url" type="text" required placeholder="Paste video or media URL here"><button type="button" class="trim-clear" id="clearUrl" aria-label="Clear URL">${icon('x')}</button></label>
<p class="trim-caption">Type</p>
<select class="input trim-native" name="format"><option value="video">Video</option><option value="music">Music</option><option value="image">Image</option><option value="gif">GIF</option></select>
<div class="trim-tabs" id="formatTabs" role="tablist" aria-label="Type"><button type="button" data-format="video">${icon('video')}Video</button><button type="button" data-format="music">${icon('music')}Music</button><button type="button" data-format="image">${icon('image')}Image</button><button type="button" data-format="gif">${icon('gif')}GIF</button></div>
<p class="trim-caption">Format</p>
<div class="trim-format">
<label class="field" id="downloadVideoType">Video type<select class="input" name="video_type"><option value="mp4">MP4</option><option value="webm">WebM</option><option value="mkv">MKV</option><option value="mov">MOV</option></select></label>
<label class="field" id="downloadAudioType" hidden>Music type<select class="input" name="audio_type"><option value="mp3">MP3</option><option value="m4a">M4A</option><option value="ogg">OGG</option><option value="opus">Opus</option><option value="flac">FLAC</option><option value="wav">WAV</option><option value="aac">AAC</option></select></label>
<label class="field" id="downloadImageType" hidden>Image type<select class="input" name="image_type"><option value="jpg">JPG</option><option value="png">PNG</option><option value="webp">WebP</option><option value="bmp">BMP</option><option value="tiff">TIFF</option></select></label>
<label class="field" id="downloadQuality">Video quality<select class="input" name="quality"><option value="best">Best available</option><option>1080</option><option>720</option><option>480</option><option>360</option></select></label>
<label class="field" id="downloadAudioQuality" hidden>Music quality<select class="input" name="audio_quality"><option value="best">Best</option><option value="320">320 kbps</option><option value="256">256 kbps</option><option value="192">192 kbps</option><option value="128">128 kbps</option><option value="96">96 kbps</option><option value="64">64 kbps</option></select></label>
</div>
<p class="trim-caption">Save to</p>
<div class="trim-save">${icon('folder')}Download/TrimPlaylist</div>
<button type="button" class="trim-thumb" id="thumbCheck" aria-pressed="false"><span class="trim-thumb-mark">○</span><span><b>Save thumbnail</b><small id="thumbHint">Off. The cover image is not downloaded.</small></span></button>
<input type="hidden" name="thumb" value="">
<p class="trim-caption">Download type</p>
<select class="input trim-native" name="source_kind"><option value="video">Single video</option><option value="playlist">Playlist</option></select>
<div class="trim-seg" id="downloadTypeSeg"><button type="button" data-source="video">Single video</button><button type="button" data-source="playlist">Playlist</button></div>
<p class="muted" id="downloadPlaylist" hidden>Playlist downloads always use Full mode and each video’s original title.</p>
<p class="trim-caption" id="downloadModeLabel">Mode</p>
<label class="field trim-native" id="downloadMode">Mode<select class="input" name="mode"><option value="full">Full download</option><option value="trim">Trim</option></select></label>
<div class="trim-seg" id="downloadModeSeg"><button type="button" data-mode="full">Full download</button><button type="button" data-mode="trim">Trim</button></div>
<div id="downloadName"><p class="trim-caption">Filename (optional)</p><input class="input" name="name" placeholder="Use original title"><p class="muted">Leave this empty to keep the name from the link.</p></div>
<div id="downloadTrim" hidden><p class="trim-caption">Start</p><input class="input" name="start" placeholder="0:00"><p class="trim-caption">End</p><input class="input" name="end" placeholder="3:30"><p class="muted">The saved file is cut from Start to End.</p></div>
<label class="field">Authentication<select class="input" name="auth_source"><option value="cookie">Cookie file</option><option value="platform">Platform account</option><option value="extension">Extension account</option><option value="none" selected>No authentication</option></select></label>
<div id="authPlatform" hidden><label class="field">Platform<select class="input" name="platform"><option value="youtube">YouTube</option><option value="facebook">Facebook</option><option value="instagram">Instagram</option><option value="x">X / Twitter</option><option value="tiktok">TikTok</option><option value="twitch">Twitch</option></select></label><div id="accountList" class="account-list"></div><div id="extensionConnect"><a id="connectPlatform" class="btn trim-solid" target="_blank" rel="noopener noreferrer">Connect with the extension</a><p class="muted">Extension account is the browser connection. It uses Trim Playlist Account Connector and connects the same way as before.</p></div><div id="appSignInBox" hidden><button type="button" id="appSignIn" class="btn trim-solid">Sign in</button><p id="appSignInStatus" class="muted">Sign in inside Trim Playlist. Your session is saved on this computer.</p></div></div>
<label class="field" id="authCookie">Cookies<input type="hidden" name="cookies" value=""><div id="cookieSelect"></div></label><label class="field">Volume multiplier<input class="input" name="volume" type="number" min="0" max="10" step="0.1" value="1"><span class="muted">1 = original volume · 2 = boost</span></label>
<p class="muted">Add a saved file to a playlist from the playlist screen.</p>
<section id="playlistPicker" class="playlist-picker" hidden aria-label="Choose playlist items"></section><div class="trim-foot"><div class="download-progress" role="progressbar" aria-valuemin="0" aria-valuemax="100" hidden><div></div></div><p id="downloadStatus" role="status"></p><button class="btn trim-download" type="submit">${icon('download')}<span>Start download</span></button></div>
</form>`;
document.querySelector('.app').append(panel);
const form=panel.querySelector('form'),status=panel.querySelector('#downloadStatus');
function customSelect(input, options, host){
 const root=document.createElement('div');root.className='dropdown download-select';
 const trigger=document.createElement('button');trigger.type='button';trigger.className='input dropdown-trigger';trigger.setAttribute('aria-expanded','false');trigger.setAttribute('aria-haspopup','listbox');
 const label=document.createElement('span');trigger.append(label);trigger.insertAdjacentHTML('beforeend',icon('chevron-down'));
 const menu=document.createElement('div');menu.className='dropdown-menu';menu.setAttribute('role','listbox');root.append(trigger,menu);
 function syncLabel(){label.textContent=[...menu.children].find(b=>b.dataset.value===input.value)?.textContent||menu.firstChild?.textContent||'None';}
 function fill(values){menu.replaceChildren();values.forEach(([value,text])=>{const b=document.createElement('button');b.type='button';b.className='dropdown-item';b.dataset.value=value;b.textContent=text;b.setAttribute('role','option');menu.append(b);});label.textContent=values.find(([v])=>v===input.value)?.[1]||values[0]?.[1]||'None';}
 fill(options);initDropdown({root,trigger,menu,onSelect:(value,text)=>{input.value=value;label.textContent=text;input.dispatchEvent(new Event('change',{bubbles:true}));}});
 trigger.addEventListener('keydown',e=>{if(e.key==='Escape'){menu.classList.remove('open');trigger.setAttribute('aria-expanded','false');}if(e.key==='ArrowDown'){e.preventDefault();menu.classList.add('open');menu.querySelector('button')?.focus();}});
 menu.addEventListener('keydown',e=>{const buttons=[...menu.querySelectorAll('button')];let i=buttons.indexOf(document.activeElement);if(e.key==='ArrowDown'||e.key==='ArrowUp'){e.preventDefault();buttons[(i+(e.key==='ArrowDown'?1:-1)+buttons.length)%buttons.length]?.focus();}if(e.key==='Escape'){menu.classList.remove('open');trigger.focus();}});
 if(host)host.append(root);else input.after(root);return {fill,trigger,syncLabel,setDisabled(disabled){trigger.disabled=disabled;trigger.setAttribute('aria-disabled',String(disabled));if(disabled){menu.classList.remove('open');trigger.setAttribute('aria-expanded','false');}}};
}
const selects={};
for(const select of [...form.querySelectorAll('select')]){const options=[...select.options].map(o=>[o.value,o.textContent]);const input=document.createElement('input');input.type='hidden';input.name=select.name;input.value=select.value;select.replaceWith(input);selects[input.name]=customSelect(input,options);}
for(const [name,mark] of [['video_type','video'],['audio_type','music'],['image_type','image']])selects[name].trigger.insertAdjacentHTML('afterbegin',icon(mark,'icon trim-mark'));
const cookies=customSelect(form.elements.cookies,[['','No cookies']],panel.querySelector('#cookieSelect'));
const cookieStatus=document.createElement('span');cookieStatus.className='muted';cookieStatus.setAttribute('role','status');panel.querySelector('#cookieSelect').after(cookieStatus);
let cookieRequest;
function refreshCookies(){
 if(cookieRequest)return cookieRequest;
 cookieStatus.textContent='Reading cookies folder…';
 cookieRequest=(async()=>{try{
  let names;
  if(await usesExample()) names=exampleResponse('/api/cookies');
  else {
   const response=await fetch('/api/cookies',{cache:'no-store'});
   if(!response.ok)throw Error('Cookies request failed (HTTP '+response.status+')');
   names=await response.json();
  }
  if(!Array.isArray(names)||names.some(n=>typeof n!=='string'))throw Error('Invalid cookies response');
  if(!names.includes(form.elements.cookies.value))form.elements.cookies.value='';
  cookies.fill([['','No cookies'],...names.map(n=>[n,n])]);
  cookieStatus.textContent=names.length?names.length+' cookie files found':(await usesExample()?'No cookie files yet. Create one with Manual .txt or Import .txt file.':'No .txt files found in the server’s cookies folder.');
 }catch(e){cookieStatus.textContent=e.message;showToast(e.message,'error');}
 finally{cookieRequest=null;}})();
 return cookieRequest;
}
cookies.trigger.addEventListener('click',refreshCookies);
refreshCookies();
panel.querySelector('#authCookie').append(addCreateCookieButton(panel.querySelector('#authCookie'), async name=>{form.elements.cookies.value=name;await refreshCookies();cookies.syncLabel();}));

const app=document.querySelector('.app'),menu=document.querySelector('#appMenu'),switchButton=document.querySelector('#appSwitch');
const websiteHome=document.querySelector('#websiteHome');
if(websiteHome) websiteHome.href=exampleHome();
const libraryView=document.querySelector('.library');
const settingsView=document.createElement('section');
settingsView.className='library settings-view';
settingsView.hidden=true;
settingsView.innerHTML=`<div class="card"><div class="section-head"><h2>Settings</h2></div>
<p class="label">Theme</p>
<div class="row gap-2" style="margin:8px 0 18px"><button type="button" class="btn btn-outline" id="themeDark">Dark</button><button type="button" class="btn btn-outline" id="themeLight">Light</button></div>
<p class="label">Update</p>
<p class="muted" id="thisVersion"></p>
<p class="muted" id="latestLine">Latest version</p>
<div class="row gap-2" style="margin-top:8px"><button type="button" class="btn btn-primary" id="applyUpdate" hidden>Update</button><button type="button" class="btn btn-ghost" id="checkUpdate">Check for update</button></div>
</div>`;
const aboutView=document.createElement('section');
aboutView.className='library about-view';
aboutView.hidden=true;
aboutView.innerHTML=`<div class="card"><div class="section-head"><h2>About</h2></div>
<h2>Trim Playlist</h2>
<p class="muted">Keep a playlist and download or trim a video URL. Trim URL saves the file. Add it to a playlist yourself.</p>
<p><a class="btn btn-primary" href="https://github.com/DragoonT/url-trimmer" target="_blank" rel="noreferrer">GitHub</a></p>
</div>`;
app.append(settingsView,aboutView);

function selectView(view){
  const url=view==='url';
  const settings=view==='settings';
  const about=view==='about';
  app.classList.toggle('url-view',url);
  app.classList.toggle('page-settings',settings);
  app.classList.toggle('page-about',about);
  panel.hidden=!url;
  settingsView.hidden=!settings;
  aboutView.hidden=!about;
  if(libraryView) libraryView.hidden=url||settings||about;
  if(url) refreshCookies();
  const titles={url:'Trim URL',settings:'Settings',about:'About'};
  const title=titles[view]||'Trim Playlist';
  document.querySelector('#appTitle').textContent=title;
  document.title=title;
  menu.hidden=true;
  switchButton.setAttribute('aria-expanded','false');
}
switchButton.onclick=()=>{menu.hidden=!menu.hidden;switchButton.setAttribute('aria-expanded',String(!menu.hidden));};
menu.querySelectorAll('[data-view]').forEach(button=>button.onclick=()=>selectView(button.dataset.view));

const APP_VERSION = '0.2.3';
const APP_BUILT = 1798442374519;

function newerVersion(remote, local) {
  const a = String(remote).split('.').map(Number);
  const b = String(local).split('.').map(Number);
  for (let i = 0; i < 3; i++) {
    if ((a[i] || 0) !== (b[i] || 0)) return (a[i] || 0) > (b[i] || 0);
  }
  return false;
}

function updateReady(info) {
  const remote = String(info.version || '');
  if (!remote) return false;
  if (newerVersion(remote, APP_VERSION)) return true;
  return remote === APP_VERSION && Number(info.built || 0) > APP_BUILT;
}

function downloadUrl(info) {
  const agent = navigator.userAgent || '';
  if (/Windows/i.test(agent)) return info.windows || '';
  if (/Linux/i.test(agent)) return info.linux || info.other || '';
  if (/Macintosh|Mac OS X/i.test(agent) && !/iPhone|iPad/i.test(agent)) return info.macos || info.other || '';
  return info.other || info.windows || '';
}

function paintTheme(){
  const dark=document.documentElement.classList.contains('dark');
  const darkBtn=settingsView.querySelector('#themeDark');
  const lightBtn=settingsView.querySelector('#themeLight');
  if(darkBtn) darkBtn.className=dark?'btn btn-primary':'btn btn-outline';
  if(lightBtn) lightBtn.className=dark?'btn btn-outline':'btn btn-primary';
}
function chooseTheme(mode){
  document.documentElement.classList.toggle('dark',mode!=='light');
  try{localStorage.setItem('trim-theme',mode)}catch(e){}
  paintTheme();
}
settingsView.querySelector('#themeDark').onclick=()=>chooseTheme('dark');
settingsView.querySelector('#themeLight').onclick=()=>chooseTheme('light');
paintTheme();
settingsView.querySelector('#thisVersion').textContent='This version '+APP_VERSION;

function checkForUpdate() {
  const latest=settingsView.querySelector('#latestLine');
  const apply=settingsView.querySelector('#applyUpdate');
  latest.textContent='Checking…';
  apply.hidden=true;
  fetch('https://dragoont.github.io/url-trimmer/latest.json?t='+Date.now(), { cache: 'no-store' })
    .then((r) => r.json())
    .then((info) => {
      // Each OS can be released on its own, so prefer that OS's version.
      const agent = navigator.userAgent || '';
      const os = /Windows/i.test(agent) ? 'windows' : /Linux/i.test(agent) ? 'linux' : /Macintosh|Mac OS X/i.test(agent) ? 'macos' : '';
      const own = info.versions?.[os];
      if (own) info = {...info, ...own};
      const remote = String(info.version || '');
      latest.textContent = remote ? 'Latest version '+remote : 'Latest version unavailable';
      if (updateReady(info)) {
        const href = downloadUrl(info) || info.notes || 'https://github.com/DragoonT/url-trimmer/releases/latest';
        apply.hidden=false;
        apply.onclick=()=>{ window.location.href=href; };
        const same=remote===APP_VERSION;
        latest.textContent=same?'A newer '+remote+' build is ready.':'Version '+remote+' is ready. You are on '+APP_VERSION+'.';
      }
    })
    .catch(() => {
      latest.textContent="Couldn't check for updates. Connect to the internet and try again.";
    });
}
settingsView.querySelector('#checkUpdate').onclick=checkForUpdate;

function openModal(title, contentNode){
  const overlay=document.createElement('div');
  overlay.className='modal-overlay';
  overlay.style.display='flex';
  const modal=document.createElement('div');
  modal.className='modal';
  const head=document.createElement('div');
  head.style.cssText='display:flex;align-items:center;justify-content:space-between;margin-bottom:10px;';
  const h=document.createElement('b');h.textContent=title;
  const close=document.createElement('button');close.className='btn btn-ghost';close.textContent='✕';
  close.onclick=()=>overlay.remove();
  head.appendChild(h);head.appendChild(close);
  modal.appendChild(head);modal.appendChild(contentNode);
  overlay.appendChild(modal);
  overlay.onclick=(e)=>{if(e.target===overlay)overlay.remove();};
  document.body.appendChild(overlay);
}
document.addEventListener('click',event=>{if(!event.target.closest('.app-switch')){menu.hidden=true;switchButton.setAttribute('aria-expanded','false');}});
panel.querySelector('#downloadClose').onclick=()=>selectView('playlist');
function paintChoice(root, attr, value){
 for(const button of root.querySelectorAll('button')) button.classList.toggle('on', button.dataset[attr]===value);
}
function updateDownloadType(){
 const playlist=form.elements.source_kind.value==='playlist';
 if(playlist)form.elements.mode.value='full';
 selects.mode.fill(playlist?[['full','Full download']]:[['full','Full download'],['trim','Trim']]);
 selects.mode.syncLabel();
 selects.mode.setDisabled(playlist);
 panel.querySelector('#downloadPlaylist').hidden=!playlist;
 panel.querySelector('#downloadModeLabel').hidden=playlist;
 panel.querySelector('#downloadModeSeg').hidden=playlist;
 panel.querySelector('#downloadName').hidden=playlist;
 panel.querySelector('#downloadTrim').hidden=playlist||form.elements.mode.value!=='trim';
 paintChoice(panel.querySelector('#downloadTypeSeg'),'source',form.elements.source_kind.value);
 paintChoice(panel.querySelector('#downloadModeSeg'),'mode',form.elements.mode.value);
}
form.elements.source_kind.onchange=updateDownloadType;
form.elements.mode.onchange=updateDownloadType;
function updateFormat(){const format=form.elements.format.value;const audio=format==='music'||format==='mp3';const video=format==='video'||format==='mp4';const quality=panel.querySelector('#downloadQuality');quality.hidden=audio;panel.querySelector('#downloadVideoType').hidden=!video;panel.querySelector('#downloadAudioType').hidden=!audio;const lossy=audio&&!['flac','wav'].includes(form.elements.audio_type.value);panel.querySelector('#downloadAudioQuality').hidden=!lossy;panel.querySelector('#downloadImageType').hidden=format!=='image';const choices=format==='image'?[['best','Best'],['1920','1920'],['1280','1280'],['720','720'],['480','480']]:format==='gif'?[['best','Best'],['720','720'],['480','480'],['360','360'],['240','240']]:[['best','Best'],['1080','1080'],['720','720'],['480','480'],['360','360']];if(!choices.some(([value])=>value===form.elements.quality.value))form.elements.quality.value='best';selects.quality.fill(choices);selects.quality.trigger.querySelector('.trim-mark')?.remove();if(format==='gif')selects.quality.trigger.insertAdjacentHTML('afterbegin',icon('gif','icon trim-mark'));paintChoice(panel.querySelector('#formatTabs'),'format',format);}
form.elements.format.onchange=updateFormat;
form.elements.audio_type.onchange=updateFormat;
panel.querySelector('#formatTabs').onclick=event=>{const button=event.target.closest('button');if(!button)return;form.elements.format.value=button.dataset.format;form.elements.format.dispatchEvent(new Event('change',{bubbles:true}));};
panel.querySelector('#downloadTypeSeg').onclick=event=>{const button=event.target.closest('button');if(!button)return;form.elements.source_kind.value=button.dataset.source;form.elements.source_kind.dispatchEvent(new Event('change',{bubbles:true}));};
panel.querySelector('#downloadModeSeg').onclick=event=>{const button=event.target.closest('button');if(!button||form.elements.source_kind.value==='playlist')return;form.elements.mode.value=button.dataset.mode;form.elements.mode.dispatchEvent(new Event('change',{bubbles:true}));};
panel.querySelector('#clearUrl').onclick=()=>{form.elements.url.value='';form.elements.url.dispatchEvent(new Event('input',{bubbles:true}));};
function paintThumb(){const on=form.elements.thumb.value==='1';panel.querySelector('#thumbCheck').setAttribute('aria-pressed',String(on));panel.querySelector('.trim-thumb-mark').textContent=on?'✓':'○';panel.querySelector('#thumbHint').textContent=on?'The cover image is saved with the file.':'Off. The cover image is not downloaded.';}
panel.querySelector('#thumbCheck').onclick=()=>{form.elements.thumb.value=form.elements.thumb.value==='1'?'':'1';paintThumb();form.elements.thumb.dispatchEvent(new Event('change',{bubbles:true}));};
paintThumb();
updateDownloadType();
updateFormat();
const picker=panel.querySelector('#playlistPicker');
let preview=null,busy=false;
function clearPreview(){form.querySelector('[type=submit]').disabled=busy;preview=null;picker.hidden=true;picker.replaceChildren();form.querySelector('[type=submit] span').textContent='Start download';}
function platformForUrl(url){try{const host=new URL(url.includes('://')?url:'https://'+url).hostname.toLowerCase();if(host.includes('youtube.com')||host==='youtu.be'||host.endsWith('.youtu.be'))return 'youtube';if(host.includes('facebook.com'))return 'facebook';if(host.includes('instagram.com'))return 'instagram';if(host==='x.com'||host.endsWith('.x.com')||host.includes('twitter.com'))return 'x';if(host.includes('tiktok.com'))return 'tiktok';if(host.includes('twitch.tv'))return 'twitch';}catch(e){}return '';}
function choosePlatform(platform,source='platform'){form.elements.platform.value=platform;selects.platform.syncLabel();form.elements.auth_source.value=source;selects.auth_source.syncLabel();updateAuthentication();form.dispatchEvent(new Event('trim-auth'));}
function usePlatformAuth(){
 const platform=platformForUrl(form.elements.url.value.trim());if(!platform)return;
 const source=form.elements.auth_source.value;
 // Keep a cookie file or extension account the user picked.
 if(source==='cookie'&&form.elements.cookies.value)return;
 choosePlatform(platform,source==='extension'?'extension':'platform');
}
async function offerSignIn(platform){
 if(form.elements.auth_source.value==='cookie'&&form.elements.cookies.value)return;
 const source=form.elements.auth_source.value==='extension'?'extension':'platform';
 choosePlatform(platform,source);
 try{const accounts=await (await fetch('/api/accounts',{cache:'no-store'})).json();if(accounts.some(a=>a.platform===platform&&a.connected))return;}catch(e){}
 if(source==='platform')panel.querySelector('#appSignIn').click();
}
function requestData(){const data=Object.fromEntries(new FormData(form));data.playlist=data.source_kind==='playlist';if(data.playlist)data.mode='full';if(data.auth_source!=='cookie')data.cookies='';data.thumb=form.elements.thumb.value==='1';return data;}
form.addEventListener('input',clearPreview);form.addEventListener('change',clearPreview);
async function waitJob(id,progress){let job;do{await new Promise(r=>setTimeout(r,500));const r=await fetch('/api/downloads/'+id,{cache:'no-store'});if(!r.ok)throw Error('Could not read download progress');job=await r.json();progress(job);}while(job.status==='running');if(job.status==='error'){const error=Error(job.message);error.job=job;throw error;}return job;}
async function addDownloadedToPlaylist(job){
  const paths=Array.isArray(job.paths)?job.paths.filter(Boolean):[];
  if(!paths.length||await usesExample()) return 0;
  let playlistId='';
  try{
    const session=await (await fetch('/api/session',{cache:'no-store'})).json();
    playlistId=session.playlistId||'';
  }catch(e){}
  if(!playlistId){
    const created=await (await fetch('/api/playlists',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({name:'Downloads'})})).json();
    playlistId=created.id||'';
  }
  if(!playlistId) return 0;
  let added=0;
  for(const file of paths){
    const title=String(file).split(/[\\/]/).pop().replace(/\.[^.]+$/,'');
    const response=await fetch('/api/playlists/'+encodeURIComponent(playlistId)+'/items',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({path:file,title})});
    if(response.ok) added+=1;
  }
  selectView('playlist');
  if(added&&window.trimShowPlaylist) await window.trimShowPlaylist(playlistId);
  return added;
}
function showPicker(result,data){
 preview={data,key:JSON.stringify(requestData()),selected:new Set()};picker.hidden=false;picker.replaceChildren();
 const heading=document.createElement('h3');heading.textContent=result.title;picker.append(heading);
 const hint=document.createElement('p');hint.className='muted';hint.textContent=data.mode==='trim'?'Choose one video to trim.':'Choose one or more videos to download. Nothing has been downloaded yet.';picker.append(hint);
 const count=document.createElement('p');count.className='muted';picker.append(count);
 const list=document.createElement('div');list.className='playlist-picker-list';picker.append(list);
 const submit=form.querySelector('[type=submit]');
 const sync=()=>{count.textContent=preview.selected.size+' selected · '+result.items.length+' items';submit.querySelector('span').textContent='Download selected';submit.disabled=busy||!preview.selected.size;};
 for(const item of result.items){
  const row=document.createElement('button');row.type='button';row.className='playlist-choice';row.setAttribute('role','checkbox');row.setAttribute('aria-checked','false');row.disabled=!item.available;
  const check=document.createElement('span');check.className='choice-check';check.innerHTML=icon('check');
  const label=document.createElement('span');label.textContent=item.index+'. '+item.title+(item.available?'':' · Unavailable');row.append(check,label);list.append(row);
  row.onclick=()=>{if(data.mode==='trim'){preview.selected.clear();list.querySelectorAll('[aria-checked]').forEach(b=>b.setAttribute('aria-checked','false'));}else if(preview.selected.has(item.index)){preview.selected.delete(item.index);row.setAttribute('aria-checked','false');sync();return;}preview.selected.add(item.index);row.setAttribute('aria-checked','true');sync();};
 }
 const cancel=document.createElement('button');cancel.type='button';cancel.className='btn btn-ghost';cancel.textContent='Cancel selection';cancel.onclick=()=>{clearPreview();submit.disabled=false;status.textContent='Selection cancelled';};picker.append(cancel);sync();picker.scrollIntoView({behavior:'smooth',block:'nearest'});
}
form.onsubmit=async e=>{e.preventDefault();const button=form.querySelector('[type=submit]');if(busy)return;busy=true;button.disabled=true;let selecting=false;
 const progress=panel.querySelector('.download-progress');progress.hidden=false;progress.firstElementChild.style.width='0%';
 try{
  usePlatformAuth();
  let data=requestData();
  if(!data.playlist&&!preview){
   status.textContent='Checking URL and loading playlist items…';
   const r=await fetch('/api/downloads/preview',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)});const response=await r.json();if(!r.ok)throw Error(response.error);
   const result=await waitJob(response.id,job=>status.textContent=job.message);
   if(JSON.stringify(data)!==JSON.stringify(requestData())){status.textContent='Settings changed. Click Start download again.';return;}
   if(result.is_playlist){showPicker(result,data);selecting=true;return;}
  }
  if(preview){if(preview.key!==JSON.stringify(requestData()))throw Error('Settings changed. Load the playlist again.');data={...preview.data,selected_items:[...preview.selected]};if(!data.selected_items.length)throw Error('Choose at least one video');}
  const r=await fetch('/api/downloads',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)});const response=await r.json();if(!r.ok)throw Error(response.error);
  const finished=await waitJob(response.id,job=>{panel.querySelector('.download-progress div').style.width=(job.percent||0)+'%';panel.querySelector('.download-progress').setAttribute('aria-valuenow',job.percent||0);status.textContent=job.message+(job.percent!=null?' · '+Number(job.percent).toFixed(1)+'%':'')+(job.files?.length?' · '+job.files.length+' files saved':'');});
  clearPreview();
  const added=await addDownloadedToPlaylist(finished);
  showToast(added?'Saved and added to the playlist':'Download complete','success');
 }catch(error){status.textContent=error.message;showToast(error.message,'error');if(error.job?.sign_in)await offerSignIn(error.job.sign_in);}
 finally{busy=false;button.disabled=selecting?!preview?.selected.size:false;}
};

// Persist the downloader separately from playback fields in the shared session.
let draftTimer, draftTouched=false, draftReady=false;
let draftWrites=Promise.resolve();
function downloadDraft(){return Object.fromEntries(new FormData(form));}
function saveDownloadDraft(){
 clearTimeout(draftTimer);
 if(!draftReady&&!draftTouched)return;
 const body=JSON.stringify({trimUrlForm:downloadDraft()});
 draftWrites=draftWrites.catch(()=>{}).then(async()=>{
  if(await usesExample()){exampleResponse('/api/session',{method:'PUT',body});return;}
  const response=await fetch('/api/session',{method:'PUT',headers:{'Content-Type':'application/json'},body,keepalive:true});
  if(!response.ok)throw Error('Could not save Trim URL fields');
 });
 draftWrites.catch(error=>showToast(error.message,'error'));
}
function draftChanged(){draftTouched=true;clearTimeout(draftTimer);draftTimer=setTimeout(saveDownloadDraft,250);}
form.addEventListener('input',draftChanged);
form.addEventListener('change',draftChanged);
form.addEventListener('submit',saveDownloadDraft);
window.addEventListener('pagehide',saveDownloadDraft);
document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='hidden')saveDownloadDraft();});
(async()=>{
 try{
  let saved;
  if(await usesExample()) saved=exampleResponse('/api/session').trimUrlForm;
  else {
   const response=await fetch('/api/session',{cache:'no-store'});
   if(!response.ok)throw Error('Could not restore Trim URL fields');
   saved=(await response.json()).trimUrlForm;
  }
  if(saved&&!draftTouched){
   if(saved.format==='mp4')saved.format='video';
   if(saved.format==='mp3')saved.format='music';
   for(const [name,value] of Object.entries(saved)){
    const input=form.elements.namedItem(name);
    if(!input||typeof value!=='string')continue;
    const select=selects[name];
    if(select&&!select.trigger.parentElement.querySelector(`[data-value="${CSS.escape(value)}"]`))continue;
    input.value=value;
    select?.syncLabel();
   }
   updateDownloadType();updateFormat();paintThumb();updateAuthentication();
   await refreshCookies();cookies.syncLabel();
   form.dispatchEvent(new Event('trim-auth'));
  }
 }catch(error){showToast(error.message,'error');}
 finally{draftReady=true;}
})();


// Only the chosen authentication method and platform are displayed.
const accountList=panel.querySelector('#accountList'),connectLink=panel.querySelector('#connectPlatform');
let accountPolling=false,connectingPlatform=null;const accountVersions=new Map();
function updateAuthentication(){
 const source=form.elements.auth_source.value;
 const account=source==='extension'||source==='platform';
 panel.querySelector('#authPlatform').hidden=!account;
 panel.querySelector('#extensionConnect').hidden=source!=='extension';
 panel.querySelector('#appSignInBox').hidden=source!=='platform';
 panel.querySelector('#authCookie').hidden=source!=='cookie';
 connectLink.href=(location.pathname.startsWith('/ui-')?'/':'')+'connect.html?platform='+encodeURIComponent(form.elements.platform.value);
 panel.querySelector('#appSignIn').textContent='Sign in to '+selects.platform.trigger.textContent.trim();
 if(account)refreshAccounts();
}
form.elements.auth_source.onchange=updateAuthentication;
form.elements.platform.onchange=()=>{accountList.replaceChildren();updateAuthentication();};
connectLink.onclick=async event=>{
 connectingPlatform={platform:form.elements.platform.value,previous:accountVersions.get(form.elements.platform.value)||0};
 // The desktop window ignores links that open a new tab, so the app opens the browser.
 if(!location.pathname.startsWith('/ui-'))return;
 event.preventDefault();
 try{const r=await fetch('/api/accounts/browser',{method:'POST',headers:{'Content-Type':'application/json','X-Trim-Playlist':'1'},body:JSON.stringify({platform:form.elements.platform.value})});const data=await r.json();if(!r.ok)throw Error(data.error);showToast('Finish connecting in your browser','success');}
 catch(error){showToast(error.message||'Could not open the browser','error');}
};
panel.querySelector('#appSignIn').onclick=async()=>{
 const platform=form.elements.platform.value;
 connectingPlatform={platform,previous:accountVersions.get(platform)||0};
 const statusLine=panel.querySelector('#appSignInStatus');
 const say=text=>{statusLine.textContent=text;const online=document.querySelector('#onlineAppSignInStatus');if(online)online.textContent=text;};
 if(!window.pywebview?.api?.sign_in){
  try{const r=await fetch('/api/accounts/signin',{method:'POST',headers:{'Content-Type':'application/json','X-Trim-Playlist':'1'},body:JSON.stringify({platform})});if(r.ok){say('Sign in in the window that opened, then start the download again.');return;}}catch(e){}
 const pages={youtube:'https://accounts.google.com/ServiceLogin?service=youtube&hl=en&passive=true&continue=https%3A%2F%2Fm.youtube.com%2F',facebook:'https://m.facebook.com/login',instagram:'https://www.instagram.com/accounts/login/',x:'https://x.com/i/flow/login',tiktok:'https://www.tiktok.com/login',twitch:'https://www.twitch.tv/login'};const opened=window.open(pages[platform],'trim-platform-signin','width=420,height=760');say(opened?'Sign-in window opened, the same page the app uses.':'Allow the sign-in window, then choose Sign in again.');return;}
 say('Opening sign-in in the app window…');
 try{const result=await window.pywebview.api.sign_in(platform);if(result&&result.error)throw Error(result.error);}
 catch(error){say(error.message||'Could not open sign-in');}
};
async function refreshAccounts(){
 if(accountPolling||!['extension','platform'].includes(form.elements.auth_source.value))return;accountPolling=true;
 try{
  const r=await fetch('/api/accounts',{cache:'no-store'});if(!r.ok)throw Error('Could not load account connection');
  const accounts=await r.json();const account=accounts.find(a=>a.platform===form.elements.platform.value);accountList.replaceChildren();if(!account)return;
  const row=document.createElement('div');row.className='account-row';const text=document.createElement('span');text.textContent=account.name+' · '+(account.connected?'Signed in (saved session)':'Not connected');row.append(text);
  if(account.connected){const button=document.createElement('button');button.type='button';button.className='btn btn-ghost';button.textContent='Disconnect';button.onclick=async()=>{button.disabled=true;try{const r=await fetch('/api/accounts/'+account.platform,{method:'DELETE',headers:{'X-Trim-Playlist':'1'}});if(!r.ok)throw Error('Could not disconnect');accountPolling=false;await refreshAccounts();}catch(error){showToast(error.message,'error');button.disabled=false;}};row.append(button);}
  accountList.append(row);
  panel.querySelector('#appSignIn').textContent=(account.connected?'Open ':'Sign in to ')+account.name+(account.connected?' again':'');
  if(account.connected&&connectingPlatform?.platform===account.platform&&account.updatedAt!==connectingPlatform.previous){connectingPlatform=null;panel.querySelector('#appSignInStatus').textContent='Signed in. Start the download again.';form.dispatchEvent(new Event('trim-auth'));showToast(account.name+' session connected','success');}
  accountVersions.set(account.platform,account.updatedAt);
 }catch(error){accountList.textContent=error.message;}finally{accountPolling=false;}
}
window.trimOfferSignIn=offerSignIn;
updateAuthentication();
setInterval(()=>{if((app.classList.contains('url-view')||connectingPlatform)&&document.visibilityState==='visible')refreshAccounts();},2500);
