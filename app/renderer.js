/* Local UI only. The isolated preload owns filesystem access. */
const api=window.filmEdge;
const $=id=>document.getElementById(id);
const icon=name=>`<svg class="icon" aria-hidden="true"><use href="#i-${name}"/></svg>`;
let catalog,defaults,demo,items=[],selectedId=null,presets=[],activePreset='',busy=false,importing=false;
let saveTimer,toastTimer,compare=false,spaceCompare=false,dragDepth=0;
let bootInfo,selectingOutput=false;
let previewScene=null,photoNodes=[],pan=null,wheelTimer,wheelGesture=false;
let cropDraft=null,cropViewport=null,reorder=null,suppressItemClick=false;
const Crop=window.FilmEdgeCrop;
const Queue=window.FilmEdgeQueue;
const {schedule:schedulePreview,adjust:adjustPreview,cancel:cancelPreview}=window.FilmEdgePreview.createPreviewScheduler(requestPreview);
const histories=new Map();
function current(){return items.find(i=>i.id===selectedId);}
function editSettings(){return cropDraft?.settings||current()?.settings;}
function copy(value){return structuredClone(value);}
function canReorder(){return !busy&&!selectingOutput&&!cropDraft&&items.length>=2;}
function setBusy(value){busy=value;for(const id of ['exportCurrent','exportAll','applyAll'])$(id).disabled=busy||selectingOutput||!items.length;$('chooseOutput').disabled=busy||selectingOutput;$('reverseList').disabled=!canReorder();$('photoList').classList.toggle('reorderable',canReorder());if(busy)stopReorder();}
function showOutputDirectory(directory){
  bootInfo.outputDir=directory;const pathText=document.createElement('bdi');pathText.dir='ltr';pathText.textContent=directory;$('outputPath').replaceChildren(pathText);
  $('outputLocation').title=`打开保存位置：${directory}`;$('openExportsTop').title=`打开保存位置：${directory}`;
}
async function chooseOutput(){
  if(busy||selectingOutput)return;selectingOutput=true;setBusy(busy);
  try{const result=await api.chooseOutput();if(!result.canceled){showOutputDirectory(result.outputDir);notify('已更改保存位置，下次打开时继续使用');}}
  catch(e){notify(`保存位置未更改：${e.message}`,true);}
  finally{selectingOutput=false;setBusy(busy);refreshControls();}
}
function notify(message,error=false,action=false){
  clearTimeout(toastTimer);$('toastText').textContent=message;$('toast').classList.toggle('error',error);$('toastAction').hidden=!action;$('toast').hidden=false;
  toastTimer=setTimeout(()=>$('toast').hidden=true,error?10000:6500);
}
function showErrors(title,errors){
  $('errorTitle').textContent=title;$('errorDetails').replaceChildren();
  for(const e of errors){const p=document.createElement('p'),strong=document.createElement('strong'),span=document.createElement('span');strong.textContent=e.name;span.textContent=e.message;p.append(strong,span);$('errorDetails').append(p);}
  $('errorDialog').showModal();
}
function remember(){
  if(cropDraft){cropDraft.history.push(JSON.stringify(cropDraft.settings));if(cropDraft.history.length>40)cropDraft.history.shift();$('cropUndo').disabled=false;return;}
  const item=current();if(!item)return;const stack=histories.get(item.id)||[];
  const state=JSON.stringify(item.settings);if(stack.at(-1)!==state)stack.push(state);if(stack.length>40)stack.shift();histories.set(item.id,stack);$('undo').disabled=!stack.length;
}
function undo(){if(cropDraft){const saved=cropDraft.history.pop();if(saved)cropDraft.settings=JSON.parse(saved);$('cropUndo').disabled=!cropDraft.history.length;drawPhoto();return;}const item=current(),stack=histories.get(selectedId);if(!item||!stack?.length)return;item.settings=JSON.parse(stack.pop());activePreset='';refreshControls();schedulePreview(0);persist();}
function persist(){
  if(cropDraft)return;
  clearTimeout(saveTimer);saveTimer=setTimeout(()=>api.saveState({settings:current()?.settings||defaults,presets}).catch(e=>notify(`配方未能保存：${e.message}`,true)),400);
}
function update(values,{history=true,refresh=true,delay=80,fromSlider=false}={}) {
  const item=current();if(!item)return;if(history)remember();Object.assign(editSettings(),values);if(!cropDraft)activePreset='';
  if(refresh)refreshControls();
  const local=Object.keys(values).every(k=>['cropX','cropY','zoom','exportFormat','quality','longEdge','autoNumber'].includes(k));
  if(local&&previewScene)drawPhoto();
  else if(!local&&fromSlider&&$('quickPreview').checked)adjustPreview();
  else schedulePreview(delay);
  persist();
}
function fitPreview(){
  if(!previewScene)return;const stage=cropDraft?$('cropStage'):$('stage'),view=cropViewport||{width:previewScene.widthMM,height:previewScene.heightMM},css=getComputedStyle(stage),w=stage.clientWidth-parseFloat(css.paddingLeft)-parseFloat(css.paddingRight),h=stage.clientHeight-parseFloat(css.paddingTop)-parseFloat(css.paddingBottom),k=Math.min(w/view.width,h/view.height);
  $('preview').style.width=`${Math.max(1,view.width*k)}px`;$('preview').style.height=`${Math.max(1,view.height*k)}px`;
}
function drawPhoto(){
  if(!previewScene||!current())return;const s=editSettings(),box=Crop.box(previewScene,s);
  for(const image of photoNodes)for(const key of ['x','y','width','height'])image.setAttribute(key,box[key]);
  const fraction=Crop.retained(previewScene,s);$('cropNote').hidden=fraction>.985;
  $('cropNote').textContent=`按所选画幅取景，保留约 ${Math.round(fraction*100)}% 画面 · 可在裁切页面调整`;
  const factor=s.longEdge>0?Math.min(1,s.longEdge/Math.max(previewScene.nativeWidth,previewScene.nativeHeight)):1;
  $('outputSize').textContent=`导出 ${Math.round(previewScene.nativeWidth*factor)} × ${Math.round(previewScene.nativeHeight*factor)} px`;
  $('zoomValue').textContent=`${s.zoom.toFixed(2)}×`;$('zoomIn').disabled=s.zoom>=3;$('zoomOut').disabled=s.zoom<=1;
  if(cropDraft){$('cropZoom').value=s.zoom;$('cropZoomValue').value=`${s.zoom.toFixed(2)}×`;$('cropRetained').textContent=`${Math.round(fraction*100)}%`;}
}
const motion=Crop.frameCoalescer(value=>{
  const item=current();if(!item||item.id!==value.id)return;Object.assign(editSettings(),value.settings);if(!cropDraft)activePreset='';drawPhoto();
},requestAnimationFrame,cancelAnimationFrame);
function installCropCanvas(){
  if(!cropDraft||!previewScene)return;
  for(const node of $('preview').querySelectorAll('[data-fe-crop-only]'))node.remove();
  const p=previewScene,source=$('preview').querySelector('[data-fe-photo]'),[a,b,c,d]=p.photoLinear,[tx,ty]=p.photoCenter,transform=`matrix(${a} ${b} ${c} ${d} ${tx} ${ty})`;
  if(!source)return;
  for(const child of $('preview').children)if(child.tagName.toLowerCase()!=='defs'){child.setAttribute('data-fe-composite','true');child.style.display='none';}
  const box=Crop.box(p,{zoom:1,cropX:0,cropY:0}),corners=[[0,0],[p.widthMM,p.heightMM],...[[box.x,box.y],[box.x+box.width,box.y],[box.x,box.y+box.height],[box.x+box.width,box.y+box.height]].map(([x,y])=>[a*x+c*y+tx,b*x+d*y+ty])];
  const minX=Math.min(...corners.map(v=>v[0])),maxX=Math.max(...corners.map(v=>v[0])),minY=Math.min(...corners.map(v=>v[1])),maxY=Math.max(...corners.map(v=>v[1])),pad=Math.max(maxX-minX,maxY-minY)*.08;
  cropViewport={x:minX-pad,y:minY-pad,width:maxX-minX+2*pad,height:maxY-minY+2*pad};
  const NS='http://www.w3.org/2000/svg',make=(tag,attrs)=>{const el=document.createElementNS(NS,tag);for(const[k,v]of Object.entries(attrs))el.setAttribute(k,v);return el;};
  // Keep mask allocation within the visible crop viewport. A vast mask
  // causes Chromium to allocate oversized offscreen GPU surfaces.
  const bounds={x:cropViewport.x,y:cropViewport.y,width:cropViewport.width,height:cropViewport.height};
  const mask=make('mask',{id:'feCropOutside','data-fe-crop-only':'true',maskUnits:'userSpaceOnUse',...bounds});
  mask.append(make('rect',{...bounds,fill:'white'}));
  const inside=make('g',{transform});inside.append(make('rect',{x:-p.gateWidth/2,y:-p.gateHeight/2,width:p.gateWidth,height:p.gateHeight,fill:'black'}));mask.append(inside);$('preview').querySelector('defs').append(mask);
  const ghost=make('g',{'data-fe-crop-only':'true',mask:'url(#feCropOutside)',opacity:.28}),photo=source.cloneNode();
  const placement=make('g',{transform});placement.append(photo);ghost.append(placement);$('preview').append(ghost);
  const aperture=make('mask',{id:'feCropInside','data-fe-crop-only':'true',maskUnits:'userSpaceOnUse',...bounds});aperture.append(make('rect',{...bounds,fill:'black'}));const selected=make('g',{transform});selected.append(make('rect',{x:-p.gateWidth/2,y:-p.gateHeight/2,width:p.gateWidth,height:p.gateHeight,fill:'white'}));aperture.append(selected);$('preview').querySelector('defs').append(aperture);
  const clearPhoto=make('g',{'data-fe-crop-only':'true',mask:'url(#feCropInside)'}),upright=make('g',{transform});upright.append(source.cloneNode());clearPhoto.append(upright);$('preview').append(clearPhoto);
  const guide=make('g',{'data-fe-crop-only':'true',transform,'pointer-events':'none',fill:'none'});
  guide.append(make('rect',{x:-p.gateWidth/2,y:-p.gateHeight/2,width:p.gateWidth,height:p.gateHeight,stroke:'#e6d1a4','stroke-width':1.2,'vector-effect':'non-scaling-stroke'}));
  const grid=make('path',{id:'feCropGrid',d:[1,2].map(i=>`M${-p.gateWidth/2+p.gateWidth*i/3} ${-p.gateHeight/2}v${p.gateHeight} M${-p.gateWidth/2} ${-p.gateHeight/2+p.gateHeight*i/3}h${p.gateWidth}`).join(' '),stroke:'#fff','stroke-width':.7,opacity:.5,'vector-effect':'non-scaling-stroke'});grid.style.display=$('cropGrid').checked?'':'none';guide.append(grid);$('preview').append(guide);
  $('preview').setAttribute('viewBox',`${cropViewport.x} ${cropViewport.y} ${cropViewport.width} ${cropViewport.height}`);photoNodes=Array.from($('preview').querySelectorAll('[data-fe-photo]'));fitPreview();drawPhoto();
}
function enterCrop(){
  if(!current()||!previewScene||busy||cropDraft)return;motion.flush();clearTimeout(wheelTimer);wheelGesture=false;
  cropDraft={id:selectedId,settings:copy(current().settings),history:[]};compare=false;spaceCompare=false;setCompare();document.body.classList.add('cropping');document.querySelector('.workspace').hidden=true;$('cropPage').hidden=false;$('cropStage').prepend($('preview'));
  $('cropFilename').textContent=current().name;$('cropFormat').textContent=catalog.formats.find(f=>f.id===current().settings.format).label;
  $('cropRatio').textContent=`取景比例 ${(previewScene.gateWidth/previewScene.gateHeight).toFixed(2)} : 1`;$('cropUndo').disabled=true;installCropCanvas();refreshControls();$('cropStage').focus();
}
function leaveCrop(apply){
  if(!cropDraft)return;motion.flush();clearTimeout(wheelTimer);wheelGesture=false;pan=null;
  const changes={cropX:cropDraft.settings.cropX,cropY:cropDraft.settings.cropY,zoom:cropDraft.settings.zoom};cropDraft=null;cropViewport=null;
  for(const node of $('preview').querySelectorAll('[data-fe-crop-only]'))node.remove();photoNodes=Array.from($('preview').querySelectorAll('[data-fe-photo]'));
  for(const node of $('preview').querySelectorAll('[data-fe-composite]')){node.style.display='';node.removeAttribute('data-fe-composite');}
  $('stage').insertBefore($('preview'),$('originalPreview'));$('preview').setAttribute('viewBox',`0 0 ${previewScene.widthMM} ${previewScene.heightMM}`);$('cropPage').hidden=true;document.querySelector('.workspace').hidden=false;document.body.classList.remove('cropping');$('cropStage').classList.remove('panning');
  if(apply){update(changes);notify('已应用当前照片的构图');}else{refreshControls();drawPhoto();}
  fitPreview();$('openCrop').focus();
}
function fillCatalog(){
  const groups=new Map();
  for(const stock of catalog.stocks){const maker=stock.name.split(' ')[0];if(!groups.has(maker)){const group=document.createElement('optgroup');group.label=maker;groups.set(maker,group);$('stockId').append(group);}const opt=document.createElement('option');opt.value=stock.id;opt.textContent=stock.name;groups.get(maker).append(opt);}
  for(const[group,label]of[['135','135 胶片'],['120','120 中画幅'],['cine','电影胶片']]){const el=document.createElement('optgroup');el.label=label;for(const f of catalog.formats.filter(f=>f.group===group)){const opt=document.createElement('option');opt.value=f.id;opt.textContent=f.label;el.append(opt);}$('format').append(el);}
}
function refreshPresets(){
  $('presetSelect').replaceChildren();const option=document.createElement('option');option.value='';option.textContent='未保存的样式';$('presetSelect').append(option);
  for(const p of presets){const opt=document.createElement('option');opt.value=p.id;opt.textContent=p.name;$('presetSelect').append(opt);}
  $('presetSelect').value=activePreset;$('deletePreset').disabled=!activePreset;
}
function refreshControls(){
  const item=current(),s=item?.settings||defaults;
  for(const el of document.querySelectorAll('[data-setting]')){
    const key=el.dataset.setting;if(el.type==='checkbox')el.checked=!!s[key];else el.value=s[key];
    const output=document.querySelector(`output[for="${el.id}"]`);if(output)output.value=key==='quality'?`${s[key]}%`:`${Number(s[key]).toFixed(2)}×`;
    el.disabled=!item;
  }
  const stock=catalog.stocks.find(x=>x.id===s.stockId),format=catalog.formats.find(x=>x.id===s.format);
  $('stockName').textContent=stock.shortName;$('stockDetail').textContent=`${stock.name.split(' ')[0].toUpperCase()} · ISO ${stock.iso||'—'}`;$('stockSwatch').style.background=stock.swatch;
  for(const b of $('viewControl').querySelectorAll('button')){b.classList.toggle('active',b.dataset.view===s.view);b.disabled=!item||((format.group==='cine'||format.id==='135_sprocket')&&b.dataset.view==='filed');}
  $('perforationField').hidden=format.group!=='120';
  $('rotationLabel').textContent=`片边旋转 ${s.rotation*90}°`;
  const dateSupported=['135','135_half','120_645'].includes(s.format);
  $('dateEnabled').disabled=!item||!dateSupported;$('dateFields').hidden=!dateSupported||!s.dateEnabled;
  $('dateHint').textContent=dateSupported?(s.format==='120_645'?'6×4.5 的日期印在片边，沿胶片排列。':'复刻日期后背的七段数码与点阵字模。'):'日期后背支持 135、半格和 6×4.5 画幅。';
  $('datePlacement').disabled=s.format==='120_645'||s.dateStyle==='data';$('dateCorner').disabled=s.datePlacement==='between'||s.format==='120_645'||s.dateStyle==='data';
  $('qualityField').hidden=s.exportFormat!=='jpeg';$('alphaHint').hidden=!(s.exportFormat==='jpeg'&&s.holes==='transparent');
  $('zoomValue').textContent=`${s.zoom.toFixed(2)}×`;$('zoomIn').disabled=!item||s.zoom>=3;$('zoomOut').disabled=!item||s.zoom<=1;
  $('undo').disabled=!histories.get(selectedId)?.length;$('reset').disabled=!item;
  $('applyAll').disabled=busy||selectingOutput||items.length<2||!!cropDraft;$('reverseList').disabled=!canReorder();$('photoList').classList.toggle('reorderable',canReorder());$('exportCurrent').disabled=busy||selectingOutput||!item||!!cropDraft;$('exportAll').disabled=busy||selectingOutput||!items.length||!!cropDraft;$('chooseOutput').disabled=busy||selectingOutput;$('openCrop').disabled=busy||!previewScene;$('openCropBottom').disabled=busy||!previewScene;
  refreshPresets();
}
function stopReorder(){
  if(!reorder)return;
  if(reorder.raf)cancelAnimationFrame(reorder.raf);
  if(reorder.active&&reorder.el){try{reorder.el.releasePointerCapture(reorder.pointerId);}catch{}}
  reorder.el?.classList.remove('dragging');
  reorder.ghost?.remove();
  reorder.line?.remove();
  document.body.classList.remove('reordering');
  reorder=null;
}
function updateReorderTarget(clientY){
  if(!reorder||!reorder.active)return;
  const list=$('photoList'),nodes=Array.from(list.querySelectorAll('.photo-item'));
  if(!nodes.length)return;
  let insertAt=nodes.length;
  for(let i=0;i<nodes.length;i++){
    const rect=nodes[i].getBoundingClientRect();
    if(clientY<rect.top+rect.height/2){insertAt=i;break;}
  }
  const toIndex=Queue.insertionToMoveIndex(reorder.fromIndex,insertAt,items.length);
  reorder.toIndex=toIndex;
  if(toIndex===reorder.fromIndex){reorder.line.hidden=true;return;}
  const listRect=list.getBoundingClientRect();
  const y=insertAt<nodes.length
    ?nodes[insertAt].getBoundingClientRect().top-listRect.top+list.scrollTop-4
    :nodes[nodes.length-1].getBoundingClientRect().bottom-listRect.top+list.scrollTop+2;
  reorder.line.style.top=`${Math.max(1,y)}px`;
  reorder.line.hidden=false;
}
function tickReorderAutoScroll(){
  if(!reorder||!reorder.active)return;
  const list=$('photoList'),rect=list.getBoundingClientRect(),edge=36;
  let delta=0;
  if(reorder.clientY<rect.top+edge&&list.scrollTop>0)delta=-Math.ceil(((rect.top+edge-reorder.clientY)/edge)*10);
  else if(reorder.clientY>rect.bottom-edge&&list.scrollTop+list.clientHeight<list.scrollHeight)delta=Math.ceil(((reorder.clientY-(rect.bottom-edge))/edge)*10);
  if(delta){list.scrollTop+=delta;updateReorderTarget(reorder.clientY);}
  reorder.raf=requestAnimationFrame(tickReorderAutoScroll);
}
function startReorderPointer(e,el,id){
  if(e.button!==0||!canReorder()||e.target.closest('.remove'))return;
  const fromIndex=items.findIndex(i=>i.id===id);
  if(fromIndex<0)return;
  stopReorder();
  const rect=el.getBoundingClientRect();
  reorder={id,fromIndex,toIndex:fromIndex,el,pointerId:e.pointerId,startX:e.clientX,startY:e.clientY,clientY:e.clientY,offsetY:e.clientY-rect.top,left:rect.left,width:rect.width,active:false,ghost:null,line:null,raf:null};
}
function onReorderMove(e){
  if(!reorder||e.pointerId!==reorder.pointerId)return;
  reorder.clientY=e.clientY;
  if(!reorder.active){
    if(Math.hypot(e.clientX-reorder.startX,e.clientY-reorder.startY)<5)return;
    reorder.active=true;
    try{reorder.el.setPointerCapture(e.pointerId);}catch{}
    reorder.el.classList.add('dragging');
    const ghost=reorder.el.cloneNode(true);
    ghost.classList.remove('dragging');
    ghost.classList.add('photo-drag-ghost');
    ghost.querySelector('.remove')?.remove();
    ghost.style.left=`${reorder.left}px`;
    ghost.style.width=`${reorder.width}px`;
    ghost.style.top=`${e.clientY-reorder.offsetY}px`;
    document.body.append(ghost);
    const line=document.createElement('div');
    line.className='photo-drop-line';
    line.hidden=true;
    $('photoList').append(line);
    reorder.ghost=ghost;
    reorder.line=line;
    document.body.classList.add('reordering');
    reorder.raf=requestAnimationFrame(tickReorderAutoScroll);
  }
  reorder.ghost.style.top=`${e.clientY-reorder.offsetY}px`;
  updateReorderTarget(e.clientY);
  e.preventDefault();
}
function onReorderEnd(e,commit){
  if(!reorder||e.pointerId!==reorder.pointerId)return;
  const {fromIndex,toIndex,active}=reorder;
  stopReorder();
  if(!active)return;
  suppressItemClick=true;
  setTimeout(()=>{suppressItemClick=false;},0);
  if(commit&&toIndex!==fromIndex)moveItem(fromIndex,toIndex);
}
function moveItem(fromIndex,toIndex){
  if(!canReorder())return false;
  const result=Queue.moveQueueItem(items,fromIndex,toIndex);
  if(!result.changed)return false;
  const list=$('photoList'),scrollTop=list.scrollTop;
  items=result.items;
  renderList();
  list.scrollTop=scrollTop;
  refreshControls();
  return true;
}
function reverseList(){
  if(cropDraft){notify('先应用或取消当前裁切，再调整顺序');return;}
  if(!canReorder())return;
  stopReorder();
  const prevSelected=selectedId;
  const result=Queue.reverseQueue(items,selectedId);
  if(!result.changed)return;
  items=result.items;
  if(result.selectedId&&result.selectedId!==prevSelected)select(result.selectedId);
  else{renderList();refreshControls();}
  $('photoList').scrollTop=0;
  notify(`已倒序排列 ${items.length} 张照片`);
}
function renderList(){
  stopReorder();
  $('photoList').replaceChildren();
  const reorderable=canReorder();
  $('photoList').classList.toggle('reorderable',reorderable);
  items.forEach((item,index)=>{
    const el=document.createElement('div');el.className='photo-item'+(item.id===selectedId?' selected':'');el.role='listitem';el.tabIndex=0;el.title=reorderable?`${item.name} · 拖动调整顺序`:item.name;el.dataset.id=item.id;
    const thumb=document.createElement('div');thumb.className='photo-thumb';
    const img=document.createElement('img');img.src=item.thumbnail;img.alt='';img.draggable=false;
    const badge=document.createElement('span');badge.className='photo-index';badge.textContent=String(index+1).padStart(2,'0');
    thumb.append(img,badge);
    const info=document.createElement('div'),name=document.createElement('strong'),detail=document.createElement('small');name.textContent=item.name;detail.textContent=`${item.width} × ${item.height}`;info.append(name,detail);
    const remove=document.createElement('button');remove.className='icon-button remove';remove.innerHTML=icon('close');remove.title='从列表移除';remove.setAttribute('aria-label',`移除 ${item.name}`);remove.addEventListener('click',e=>{e.stopPropagation();removeItem(item.id);});
    el.append(thumb,info,remove);
    el.addEventListener('pointerdown',e=>startReorderPointer(e,el,item.id));
    el.addEventListener('click',()=>{if(!suppressItemClick)select(item.id);});
    el.addEventListener('keydown',e=>{
      if(e.key==='Enter'||e.key===' '){e.preventDefault();select(item.id);}
      else if(e.altKey&&(e.key==='ArrowUp'||e.key==='ArrowDown')){
        e.preventDefault();
        const from=items.findIndex(x=>x.id===item.id),to=from+(e.key==='ArrowDown'?1:-1);
        if(moveItem(from,to))$('photoList').querySelector(`[data-id="${CSS.escape(item.id)}"]`)?.focus();
      }
    });
    $('photoList').append(el);
  });
  $('libraryCount').textContent=String(items.length).padStart(2,'0');$('exportCount').textContent=items.length;
  $('selectionPosition').textContent=items.length?`${String(items.findIndex(i=>i.id===selectedId)+1).padStart(2,'0')} / ${String(items.length).padStart(2,'0')}`:'00 / 00';
}
function select(id){
  motion.cancel();pan=null;previewScene=null;photoNodes=[];$('preview').replaceChildren();$('stage').classList.remove('panning');
  selectedId=id;const item=current();activePreset='';compare=false;spaceCompare=false;setCompare();renderList();refreshControls();
  $('preview').toggleAttribute('hidden',!item);$('emptyState').hidden=!!item;$('stageGuide').hidden=!item;$('demoBadge').hidden=!item?.demo;
  $('currentName').textContent=item?.name||'尚未导入照片';$('sourceSize').textContent=item?`${item.width} × ${item.height} · ${item.format.toUpperCase()}`:'';
  $('frameSummary').textContent='';$('outputSize').textContent='';$('cropNote').hidden=true;
  $('originalPreview').src=item?.thumbnail||'';if(item)schedulePreview(0);else{cancelPreview();$('previewBusy').hidden=true;}
}
function removeItem(id){const idx=items.findIndex(i=>i.id===id);items=items.filter(i=>i.id!==id);histories.delete(id);api.remove([id]).catch(()=>{});if(selectedId===id)select(items[Math.min(idx,items.length-1)]?.id||null);else{renderList();refreshControls();}}
function setCompare(){const shown=compare||spaceCompare;$('showOriginal').classList.toggle('active',shown);$('showFrame').classList.toggle('active',!shown);$('preview').toggleAttribute('hidden',shown||!current());$('originalPreview').hidden=!shown||!current();$('stageGuide').hidden=shown||!current();}
async function requestPreview(quick,isCurrent){
  const item=current();if(!item)return;const s=copy(editSettings());$('previewBusy').hidden=false;
  try{
    const result=await api.preview(item.id,s,quick);if(!isCurrent()||selectedId!==item.id)return;
    const doc=new DOMParser().parseFromString(result.svg,'image/svg+xml'),svg=doc.documentElement;
    if(svg.nodeName!=='svg')throw new Error('预览图格式无效');
    $('preview').setAttribute('viewBox',svg.getAttribute('viewBox'));$('preview').replaceChildren(...Array.from(svg.childNodes,child=>document.importNode(child,true)));
    previewScene=result.scene;photoNodes=Array.from($('preview').querySelectorAll('[data-fe-photo]'));if(cropDraft)installCropCanvas();fitPreview();drawPhoto();$('previewBusy').hidden=true;$('originalPreview').src=result.original;$('openCrop').disabled=busy;$('openCropBottom').disabled=busy;
    $('frameSummary').textContent=`${result.format} · ${result.stock}`;$('outputSize').textContent=`导出 ${result.width} × ${result.height} px`;
    drawPhoto();
    setCompare();
  }catch(e){if(isCurrent()){$('previewBusy').hidden=true;notify(`预览失败：${e.message}`,true);}}
}
async function importImages(folder=false,files){
  if(cropDraft){notify('先应用或取消当前裁切，再导入照片');return;}
  if(importing)return;importing=true;$('importCard').disabled=true;
  try{
    const result=files?await api.importFiles(Array.from(files)):await api.importDialog(folder);
    const template=copy(current()?.settings||defaults);let added=0,first=null;
    if(result.items.length&&items.length===1&&items[0].demo)items=[];
    for(const photo of result.items){if(items.some(x=>x.id===photo.id))continue;const s={...template,frameSeed:items.length+1,cropX:0,cropY:0,zoom:1,rotation:0};items.push({...photo,settings:s});if(!first)first=photo.id;added++;}
    if(first)select(first);else if(result.items.length)select(result.items[0].id);
    if(added)notify(`已导入 ${added} 张照片${result.errors.length?`，${result.errors.length} 张未能读取`:''}`);
    if(result.errors.length)showErrors('部分照片未能导入',result.errors);
    else if(folder&&!result.items.length)notify('未选择文件夹，或文件夹中没有支持的照片');
  }catch(e){notify(`导入失败：${e.message}`,true);}finally{importing=false;$('importCard').disabled=false;}
}
async function exportPhotos(all){
  if(cropDraft){notify('先应用或取消当前裁切，再导出照片');return;}
  if(busy||selectingOutput||!current())return;
  const config=copy(current().settings),targets=all?items:[current()];
  const jobs=targets.map((item,index)=>{
    const s={...copy(item.settings),exportFormat:config.exportFormat,quality:config.quality,longEdge:config.longEdge,exportSuffix:config.exportSuffix};
    if(all&&config.autoNumber)s.frameNumber=((Math.max(1,config.frameNumber)-1+index)%99)+1;
    return{id:item.id,settings:s};
  });
  setBusy(true);$('exportProgress').hidden=false;$('progressBar').value=0;$('progressBar').max=jobs.length;$('cancelExport').disabled=false;$('progressText').textContent=`准备导出 ${jobs.length} 张照片…`;$('toast').hidden=true;
  try{
    const result=await api.export(jobs);const count=result.completed.length;
    const folder=result.outputDir.split(/[\\/]/).filter(Boolean).at(-1)||result.outputDir;
    $('toastAction').title=result.outputDir;
    notify(`${result.cancelled?'已停止导出，':''}${count} 张照片已保存至「${folder}」${result.errors.length?`，${result.errors.length} 张失败`:''}`,!!result.errors.length,count>0);
    if(result.errors.length)showErrors('部分照片未能导出',result.errors);
  }catch(e){notify(`导出失败：${e.message}`,true);}finally{setBusy(false);refreshControls();$('exportProgress').hidden=true;}
}
function bind(){
  for(const id of ['openCrop','openCropBottom'])$(id).addEventListener('click',enterCrop);
  for(const id of ['cropBack','cropCancel'])$(id).addEventListener('click',()=>leaveCrop(false));$('cropApply').addEventListener('click',()=>leaveCrop(true));
  $('cropZoom').addEventListener('pointerdown',remember);$('cropZoom').addEventListener('input',()=>{if(cropDraft)update(Crop.zoom(previewScene,cropDraft.settings,Number($('cropZoom').value)),{history:false,refresh:false});});
  $('cropReset').addEventListener('click',()=>update({zoom:1,cropX:0,cropY:0},{refresh:false}));$('cropUndo').addEventListener('click',undo);$('cropGrid').addEventListener('change',()=>{const grid=$('feCropGrid');if(grid)grid.style.display=$('cropGrid').checked?'':'none';});
  $('quickPreview').addEventListener('change',()=>{
    const quickPreview=$('quickPreview').checked;
    api.saveState({quickPreview}).catch(e=>notify(`预览偏好未能保存：${e.message}`,true));
    if(!quickPreview&&current())schedulePreview(0);
  });
  for(const el of document.querySelectorAll('[data-setting]')){
    const continuous=el.type==='range'||el.type==='text';
    if(el.type==='range')el.addEventListener('pointerdown',remember);
    if(el.type==='text')el.addEventListener('focus',remember);
    const changed=()=>{
      const key=el.dataset.setting;let value=el.type==='checkbox'?el.checked:el.type==='range'||el.type==='number'||key==='longEdge'?Number(el.value):el.value;
      if(el.type==='number'){if(!el.value||!Number.isFinite(value))return;value=Math.max(Number(el.min),Math.min(Number(el.max),Math.round(value)));el.value=value;}
      const values={[key]:value};
      if(['format','orientation','rotation'].includes(key))Object.assign(values,{cropX:0,cropY:0,zoom:1});
      if(key==='format'&&(value==='135_sprocket'||catalog.formats.find(f=>f.id===value).group==='cine'))values.view='strip';
      update(values,{history:!continuous,refresh:el.type!=='text',delay:el.type==='text'?220:60,fromSlider:el.type==='range'});
      if(el.type==='text'){$('presetSelect').value='';$('deletePreset').disabled=true;}
    };
    el.addEventListener(continuous?'input':'change',changed);
    if(el.type==='range')el.addEventListener('keydown',e=>{if(e.key.startsWith('Arrow'))remember();});
  }
  for(const b of $('viewControl').querySelectorAll('button'))b.addEventListener('click',()=>update({view:b.dataset.view}));
  for(const id of ['addPhotos','importCard','emptyImport'])$(id).addEventListener('click',()=>importImages());
  $('addFolder').addEventListener('click',()=>importImages(true));
  $('reverseList').addEventListener('click',reverseList);
  $('showDemo').addEventListener('click',()=>{if(!items.some(x=>x.id===demo.id))items.push({...demo,settings:copy(defaults)});select(demo.id);});
  $('clearList').addEventListener('click',()=>{stopReorder();api.remove(items.map(i=>i.id)).catch(()=>{});items=[];histories.clear();select(null);});
  $('rotateBorder').addEventListener('click',()=>{if(current())update({rotation:(current().settings.rotation+1)%4,cropX:0,cropY:0,zoom:1});});
  $('shuffleFrame').addEventListener('click',()=>update({frameSeed:crypto.getRandomValues(new Uint32Array(1))[0]&0x7fffffff}));
  $('shuffleCamera').addEventListener('click',()=>update({cameraSeed:crypto.getRandomValues(new Uint32Array(1))[0]&0x7fffffff}));
  $('reset').addEventListener('click',()=>{if(!current())return;remember();const s=current().settings;current().settings={...copy(defaults),frameSeed:s.frameSeed};activePreset='';refreshControls();schedulePreview(0);persist();notify('已重置当前照片，可使用撤销恢复');});
  $('undo').addEventListener('click',undo);
  $('zoomIn').addEventListener('click',()=>{if(current()&&previewScene)update(Crop.zoom(previewScene,current().settings,current().settings.zoom+.1));});
  $('zoomOut').addEventListener('click',()=>{if(current()&&previewScene)update(Crop.zoom(previewScene,current().settings,current().settings.zoom-.1));});
  $('fit').addEventListener('click',()=>update({zoom:1,cropX:0,cropY:0}));
  $('showFrame').addEventListener('click',()=>{compare=false;setCompare();});$('showOriginal').addEventListener('click',()=>{compare=true;setCompare();});
  $('applyAll').addEventListener('click',()=>{if(!current())return;const s=current().settings;for(const item of items){if(item.id===selectedId)continue;const own=item.settings;item.settings={...copy(s),frameSeed:own.frameSeed,cropX:own.cropX,cropY:own.cropY,zoom:own.zoom,orientation:own.orientation,rotation:own.rotation};}notify(`已将样式应用到 ${items.length} 张照片，保留各自构图`);});
  $('exportCurrent').addEventListener('click',()=>exportPhotos(false));$('exportAll').addEventListener('click',()=>exportPhotos(true));
  $('cancelExport').addEventListener('click',()=>{api.cancelExport();$('cancelExport').disabled=true;$('progressText').textContent='完成正在导出的照片后停止…';});
  $('chooseOutput').addEventListener('click',chooseOutput);
  for(const id of ['openExportsTop','outputLocation'])$(id).addEventListener('click',()=>api.openExports().catch(e=>notify(e.message,true)));
  $('toastAction').addEventListener('click',()=>api.openExports(true).catch(e=>notify(e.message,true)));
  $('toastDismiss').addEventListener('click',()=>$('toast').hidden=true);
  $('savePreset').addEventListener('click',()=>{if(!current())return;const stock=catalog.stocks.find(s=>s.id===current().settings.stockId),format=catalog.formats.find(f=>f.id===current().settings.format);$('presetName').value=`${stock.shortName} · ${format.label}`.slice(0,40);$('presetDialog').showModal();$('presetName').select();});
  for(const id of ['closePresetDialog','cancelPreset'])$(id).addEventListener('click',()=>$('presetDialog').close());
  $('presetForm').addEventListener('submit',e=>{e.preventDefault();const name=$('presetName').value.trim();if(!name||!current())return;const preset={id:crypto.randomUUID(),name,settings:{...copy(current().settings),cropX:0,cropY:0,zoom:1}};presets.push(preset);activePreset=preset.id;refreshPresets();persist();$('presetDialog').close();notify(`已保存配方「${name}」`);});
  $('presetSelect').addEventListener('change',()=>{const preset=presets.find(p=>p.id===$('presetSelect').value);if(!preset||!current())return;remember();const own=current().settings;current().settings={...copy(preset.settings),frameSeed:own.frameSeed,cropX:own.cropX,cropY:own.cropY,zoom:own.zoom};activePreset=preset.id;refreshControls();schedulePreview(0);persist();});
  $('deletePreset').addEventListener('click',()=>{const p=presets.find(x=>x.id===activePreset);presets=presets.filter(x=>x.id!==activePreset);activePreset='';refreshPresets();persist();if(p)notify(`已删除配方「${p.name}」`);});
  for(const id of ['closeErrorDialog','dismissErrors'])$(id).addEventListener('click',()=>$('errorDialog').close());
  api.onProgress(value=>{
    $('progressBar').max=value.total;
    $('progressBar').value=value.done;
    if(!$('cancelExport').disabled)$('progressText').textContent=`导出 ${value.done} / ${value.total} · ${value.name}`;
  });
  api.onMenu(action=>{if(action==='import')importImages();if(action==='folder')importImages(true);if(action==='reverseList')reverseList();if(action==='export')exportPhotos(false);if(action==='exportAll')exportPhotos(true);if(action==='chooseOutput')chooseOutput();if(action==='openExports')api.openExports().catch(e=>notify(e.message,true));if(action==='compare'){compare=!compare;setCompare();}});
  document.addEventListener('keydown',e=>{
    if(reorder&&e.key==='Escape'){e.preventDefault();stopReorder();return;}
    if(cropDraft){if(e.key==='Escape'){e.preventDefault();leaveCrop(false);}else if((e.metaKey||e.ctrlKey)&&e.key==='z'){e.preventDefault();undo();}else if(e.key==='Enter'&&!e.target.matches('input')){e.preventDefault();leaveCrop(true);}return;}
    if(e.target.matches('input,select,textarea')||document.querySelector('dialog[open]'))return;
    if(e.code==='Space'){e.preventDefault();spaceCompare=true;setCompare();}
    if((e.metaKey||e.ctrlKey)&&e.key==='z'){e.preventDefault();undo();}
    if(e.key==='ArrowLeft'||e.key==='ArrowRight'){const idx=items.findIndex(i=>i.id===selectedId),next=idx+(e.key==='ArrowRight'?1:-1);if(items[next])select(items[next].id);e.preventDefault();}
  });
  document.addEventListener('keyup',e=>{if(e.code==='Space'){spaceCompare=false;setCompare();}});window.addEventListener('blur',()=>{spaceCompare=false;setCompare();stopReorder();});
  window.addEventListener('pointermove',onReorderMove);
  window.addEventListener('pointerup',e=>onReorderEnd(e,true));
  window.addEventListener('pointercancel',e=>onReorderEnd(e,false));
  $('cropStage').addEventListener('pointerdown',e=>{if(!cropDraft||!previewScene||!$('preview').contains(e.target)||e.button!==0)return;remember();const box=$('preview').getBoundingClientRect();pan={id:selectedId,x:e.clientX,y:e.clientY,start:copy(editSettings()),plan:previewScene,scale:box.width/cropViewport.width};$('cropStage').setPointerCapture(e.pointerId);$('cropStage').classList.add('panning');e.preventDefault();});
  $('cropStage').addEventListener('pointermove',e=>{if(!pan||!cropDraft)return;motion.push({id:pan.id,settings:Crop.pan(pan.plan,pan.start,e.clientX-pan.x,e.clientY-pan.y,pan.scale)});});
  const stopPan=()=>{if(pan)motion.flush();pan=null;$('cropStage').classList.remove('panning');};$('cropStage').addEventListener('pointerup',stopPan);$('cropStage').addEventListener('pointercancel',stopPan);$('cropStage').addEventListener('lostpointercapture',stopPan);
  $('cropStage').addEventListener('wheel',e=>{
    if(!cropDraft||!previewScene)return;e.preventDefault();if(!wheelGesture){remember();wheelGesture=true;}
    motion.flush();const rect=$('preview').getBoundingClientRect(),point=[cropViewport.x+(e.clientX-rect.left)/rect.width*cropViewport.width,cropViewport.y+(e.clientY-rect.top)/rect.height*cropViewport.height];
    motion.push({id:selectedId,settings:Crop.zoom(previewScene,editSettings(),editSettings().zoom*Math.exp(-e.deltaY*(e.ctrlKey?.008:.0015)),point)});
    clearTimeout(wheelTimer);wheelTimer=setTimeout(()=>{motion.flush();wheelGesture=false;},180);
  },{passive:false});
  new ResizeObserver(fitPreview).observe($('stage'));
  new ResizeObserver(fitPreview).observe($('cropStage'));
  document.addEventListener('dragover',e=>{e.preventDefault();if(e.dataTransfer)e.dataTransfer.dropEffect='copy';});
  document.addEventListener('dragenter',e=>{e.preventDefault();if([...e.dataTransfer.types].includes('Files')){dragDepth++;$('dropOverlay').hidden=false;}});
  document.addEventListener('dragleave',e=>{e.preventDefault();dragDepth--;if(dragDepth<=0){dragDepth=0;$('dropOverlay').hidden=true;}});
  document.addEventListener('drop',e=>{e.preventDefault();dragDepth=0;$('dropOverlay').hidden=true;if(e.dataTransfer.files.length)importImages(false,e.dataTransfer.files);});
}
async function start(){
  try{
    bootInfo=await api.bootstrap();({catalog,defaults,presets,demo}=bootInfo);
    $('quickPreview').checked=bootInfo.quickPreview===true;
    const isMac=bootInfo.platform==='darwin';
    document.body.classList.toggle('mac',isMac);
    $('addPhotos').title=`导入照片 · ${isMac?'⌘O':'Ctrl+O'}`;
    showOutputDirectory(bootInfo.outputDir);fillCatalog();bind();items=[{...demo,settings:copy(defaults)}];select(demo.id);
  }catch(e){$('currentName').textContent='启动未完成';notify(`启动失败：${e.message}`,true);}
}
start();
