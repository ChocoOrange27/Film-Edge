const data = require('./upstream-data.json');
const DEFAULTS=Object.freeze({
  stockId:'kodak_portra_400',format:'135',view:'strip',gate:'auto',holes:'white',
  cameraSeed:42,frameSeed:1,frameNumber:1,rotation:0,orientation:'auto',perforation:'auto',
  edgeText:'',showText:true,edgeBrightness:1,fog:1,leaks:0,
  cropX:0,cropY:0,zoom:1,
  dateEnabled:false,dateStyle:'lcd',dateText:"'26 11 16",datePlacement:'frame',dateCorner:'br',dateSize:1,dateBrightness:1,
  exportFormat:'jpeg',quality:95,longEdge:0,autoNumber:true,exportSuffix:'_film-edge',
});
const limits={cameraSeed:[0,2147483647],frameSeed:[0,2147483647],frameNumber:[0,99],rotation:[0,3],edgeBrightness:[.2,3],fog:[0,4],leaks:[0,4],cropX:[-1,1],cropY:[-1,1],zoom:[1,3],dateSize:[.4,3],dateBrightness:[.2,3],quality:[40,100],longEdge:[0,30000]};
const options={view:['strip','filed'],gate:['auto','square','rounded','eared','kicked','shouldered'],holes:['white','black','transparent'],orientation:['auto','landscape','portrait'],perforation:['auto','none','ks65'],dateStyle:['lcd','dots','data'],datePlacement:['frame','between'],dateCorner:['br','bl','tr','tl'],exportFormat:['jpeg','png','tiff']};
function settings(input={}) {
  const s={...DEFAULTS};
  for(const key of Object.keys(DEFAULTS)) {
    const value=input?.[key];
    if(value===undefined)continue;
    if(limits[key]){const n=Number(value);if(Number.isFinite(n))s[key]=Math.min(limits[key][1],Math.max(limits[key][0],n));}
    else if(options[key]){if(options[key].includes(value))s[key]=value;}
    else if(typeof DEFAULTS[key]==='boolean')s[key]=value===true;
    else if(typeof value==='string')s[key]=value.slice(0,key==='edgeText'?80:100);
  }
  if(!data.stocks.some(x=>x.id===s.stockId))s.stockId=DEFAULTS.stockId;
  if(!data.formats.some(x=>x.id===s.format))s.format=DEFAULTS.format;
  for(const key of ['cameraSeed','frameSeed','frameNumber','rotation','quality','longEdge'])s[key]=Math.round(s[key]);
  s.exportSuffix=s.exportSuffix.replace(/[<>:"/\\|?*\x00-\x1f]/g,'').slice(0,40)||'_film-edge';
  s.dateText=s.dateText.replace(/[^\x20-\x7e]/g,'').slice(0,48);
  s.edgeText=s.edgeText.toUpperCase();
  return s;
}
module.exports={DEFAULTS,settings,catalog:data};
