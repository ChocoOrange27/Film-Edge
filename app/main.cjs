const {app,BrowserWindow,ipcMain,dialog,Menu,shell,nativeImage}=require('electron');
const path=require('node:path');
const fs=require('node:fs');
const fsp=require('node:fs/promises');
let workspace;
try{
  workspace=require('../src/workspace.cjs').resolveWorkspace({
    explicit:process.env.FILM_EDGE_WORKSPACE,packaged:app.isPackaged,execPath:process.execPath,
    sourceRoot:path.resolve(__dirname,'..'),installHint:path.join(__dirname,'../film-edge.install.json'),
    defaultWorkspace:process.platform==='darwin'?path.join(app.getPath('appData'),'Film Edge'):undefined,
  });
}
catch(error){app.whenReady().then(()=>{dialog.showErrorBox('请连接外置工作区',error.message);app.exit(1);});return;}
const dataDir=path.join(workspace,'.film-edge-data'),tempDir=path.join(workspace,'.tmp/runtime');
process.env.FILM_EDGE_WORKSPACE=workspace;
try{for(const dir of [dataDir,tempDir,path.join(dataDir,'cache'),path.join(dataDir,'logs'),path.join(dataDir,'crashes')])fs.mkdirSync(dir,{recursive:true});}
catch(error){
  const instructions=process.platform==='win32'
    ?'请将完整的 Film Edge 应用目录解压或复制到可写的文件夹，再打开 Film Edge.exe。'
    :'请确认应用数据目录所在的磁盘可写，再打开 Film Edge。';
  app.whenReady().then(()=>{dialog.showErrorBox('无法创建应用数据目录',`${instructions}\n\n${dataDir}\n${error.message}`);app.exit(1);});
  return;
}
for(const key of ['TMPDIR','TMP','TEMP'])process.env[key]=tempDir;
app.setPath('userData',dataDir);app.setPath('sessionData',path.join(dataDir,'cache'));app.setPath('temp',tempDir);app.setPath('crashDumps',path.join(dataDir,'crashes'));app.setAppLogsPath(path.join(dataDir,'logs'));
app.commandLine.appendSwitch('disk-cache-dir',path.join(dataDir,'cache'));app.commandLine.appendSwitch('disable-http-cache');
const {catalog}=require('../src/settings.cjs');
const images=require('../src/images.cjs');
const {BatchExporter}=require('../src/batch.cjs');
const batch=new BatchExporter(images.exportImage,images.exportBatchOptions);
const {Preferences}=require('../src/preferences.cjs');
const records=new Map();let win,choosingOutput=false,lastExportDirectory;
const stateFile=path.join(dataDir,'preferences.json');
const preferences=new Preferences(stateFile,path.join(workspace,'exports'));
async function saveState(value){
  const patch={};
  if(value?.settings!==undefined)patch.settings=value.settings;
  if(value?.presets!==undefined)patch.presets=value.presets;
  if(typeof value?.quickPreview==='boolean')patch.quickPreview=value.quickPreview;
  await preferences.update(patch);return true;
}
async function chooseOutputDirectory(){
  if(batch.running)throw new Error('导出完成后再更改保存位置');
  if(choosingOutput)throw new Error('请先完成当前的文件夹选择');
  choosingOutput=true;
  try{
    const selected=await dialog.showOpenDialog(win,{title:'选择照片保存位置',buttonLabel:'保存到此文件夹',defaultPath:preferences.outputDir,properties:['openDirectory','createDirectory']});
    if(selected.canceled||!selected.filePaths.length)return{canceled:true,outputDir:preferences.outputDir};
    const directory=path.resolve(selected.filePaths[0]);
    if(!(await fsp.stat(directory)).isDirectory())throw new Error('请选择文件夹作为保存位置');
    await fsp.access(directory,fs.constants.W_OK);
    await preferences.update({outputDir:directory});
    return{canceled:false,outputDir:preferences.outputDir};
  }finally{choosingOutput=false;}
}
async function openExports(last=false){
  const directory=last&&lastExportDirectory?lastExportDirectory:preferences.outputDir;
  await fsp.mkdir(directory,{recursive:true});const error=await shell.openPath(directory);if(error)throw new Error(error);return true;
}
function guard(event){if(!win||event.sender!==win.webContents||event.senderFrame!==win.webContents.mainFrame)throw new Error('无效的应用请求');}
function handle(name,fn){ipcMain.handle(name,async(event,...args)=>{guard(event);return fn(...args);});}
async function importPaths(paths){
  const results=[],errors=[];
  for(const file of paths.slice(0,5000)) {
    try{
      if(typeof file!=='string'||!path.isAbsolute(file))continue;
      const existing=[...records.values()].find(r=>r.file===file&&!r.demo);if(existing){results.push(images.publicImage(existing));continue;}
      const record=await images.readImage(file);records.set(record.id,record);results.push(images.publicImage(record));
    }catch(e){errors.push({name:path.basename(String(file)),message:e.message});}
  }return{items:results,errors};
}
handle('bootstrap',async()=>{
  let demo=[...records.values()].find(r=>r.demo);
  if(!demo){demo=await images.readImage(path.join(__dirname,'../assets/demo-street.jpg'),'demo',true);records.set(demo.id,demo);}
  const saved=preferences.snapshot();
  return{catalog:{formats:catalog.formats,stocks:catalog.stocks.map(({look,edgeWords,...s})=>s)},defaults:saved.settings,presets:saved.presets,demo:images.publicImage(demo),outputDir:saved.outputDir,quickPreview:saved.quickPreview,workspace,platform:process.platform,version:app.getVersion()};
});
handle('import:dialog',async(folder=false)=>{
  const selected=await dialog.showOpenDialog(win,{title:folder?'导入照片文件夹':'导入照片',defaultPath:workspace,properties:folder?['openDirectory']:['openFile','multiSelections'],filters:folder?undefined:[{name:'照片 · JPEG / PNG / TIFF',extensions:['jpg','jpeg','png','tif','tiff']}]});
  if(selected.canceled)return{items:[],errors:[]};
  return importPaths(folder?await images.collectImages(selected.filePaths[0]):selected.filePaths);
});
handle('import:paths',async(paths)=>{
  if(!Array.isArray(paths))throw new Error('无效的文件列表');
  const files=[];
  for(const p of paths.slice(0,5000)){if(typeof p!=='string'||!path.isAbsolute(p))continue;try{const st=await fsp.stat(p);if(st.isDirectory())files.push(...await images.collectImages(p));else files.push(p);}catch{}}
  return importPaths(files);
});
handle('images:remove',async(ids)=>{if(Array.isArray(ids))for(const id of ids)if(id!=='demo')records.delete(id);return true;});
handle('preview',async(id,input,quick)=>{const record=records.get(id);if(!record)throw new Error('照片已从列表移除，请重新导入');return images.preview(record,input,quick===true);});
handle('state:save',saveState);
handle('export:cancel',async()=>{batch.cancel();return true;});
handle('exports:choose',chooseOutputDirectory);
handle('exports:open',last=>openExports(last===true));
handle('export:start',jobs=>{
  if(choosingOutput)throw new Error('请先完成保存位置选择');
  if(batch.running)throw new Error('已有导出任务正在运行');
  const directory=preferences.outputDir;lastExportDirectory=directory;
  return batch.run(jobs,id=>records.get(id),directory,value=>win?.webContents.send('export:progress',value));
});
function menu() {
  const send=name=>win?.webContents.send('menu',name);
  const template=[...(process.platform==='darwin'?[{label:'Film Edge',submenu:[{role:'about'},{type:'separator'},{role:'hide'},{role:'hideOthers'},{role:'unhide'},{type:'separator'},{role:'quit'}]}]:[]),
    {label:'文件',submenu:[{label:'导入照片…',accelerator:'CmdOrCtrl+O',click:()=>send('import')},{label:'导入文件夹…',accelerator:'CmdOrCtrl+Shift+O',click:()=>send('folder')},{label:'倒序照片列表',click:()=>send('reverseList')},{type:'separator'},{label:'导出当前照片',accelerator:'CmdOrCtrl+E',click:()=>send('export')},{label:'导出全部照片',accelerator:'CmdOrCtrl+Shift+E',click:()=>send('exportAll')},{label:'选择保存位置…',click:()=>send('chooseOutput')},{label:'打开导出文件夹',click:()=>send('openExports')},{type:'separator'},{role:process.platform==='darwin'?'close':'quit'}]},
    {label:'编辑',submenu:[{role:'undo'},{role:'redo'},{type:'separator'},{role:'cut'},{role:'copy'},{role:'paste'},{role:'selectAll'}]},
    {label:'视图',submenu:[{label:'查看原图 / 边框',accelerator:'\\',click:()=>send('compare')},{role:'togglefullscreen'}]},
    {label:'窗口',submenu:[{role:'minimize'},{role:'zoom'},...(process.platform==='darwin'?[{role:'front'}]:[])]}];
  if(!app.isPackaged)template.push({label:'开发',submenu:[{role:'reload'},{role:'toggleDevTools'}]});
  Menu.setApplicationMenu(Menu.buildFromTemplate(template));
}
app.setName('Film Edge');
app.setAboutPanelOptions({applicationName:'Film Edge',applicationVersion:app.getVersion(),copyright:'Based on SpektraLab by JamesQiu2005 · GPL-3.0-or-later',credits:'独立胶片边框工具。原项目胶卷数据、字模和布局的跨平台移植。'});
async function createWindow() {
  win=new BrowserWindow({width:1440,height:960,minWidth:1080,minHeight:720,backgroundColor:'#171b1d',title:'Film Edge',titleBarStyle:process.platform==='darwin'?'hiddenInset':'default',trafficLightPosition:{x:18,y:22},icon:path.join(__dirname,'../assets/icon.png'),webPreferences:{preload:path.join(__dirname,'preload.cjs'),contextIsolation:true,nodeIntegration:false,sandbox:true,webSecurity:true}});
  win.webContents.setWindowOpenHandler(()=>({action:'deny'}));win.webContents.on('will-navigate',e=>e.preventDefault());
  win.webContents.session.setPermissionRequestHandler((_wc,_permission,callback)=>callback(false));
  win.webContents.session.webRequest.onBeforeRequest({urls:['http://*/*','https://*/*']},(_details,callback)=>callback({cancel:true}));
  if(process.platform==='darwin')app.dock.setIcon(nativeImage.createFromPath(path.join(__dirname,'../assets/icon.png')));
  menu();await win.loadFile(path.join(__dirname,'index.html'));
  win.on('closed',()=>{win=null;});
}
app.whenReady().then(async()=>{
  if(process.argv.includes('--verify-build')){
    if(process.platform==='darwin'||(process.platform==='win32'&&process.arch==='x64'))process.env.FILM_EDGE_NATIVE_REQUIRED='1';
    const target=path.join(workspace,'test-output/packaged-verification');await fsp.mkdir(target,{recursive:true});
    const record=await images.readImage(path.join(__dirname,'../assets/demo-street.jpg'),'verification',true),outputs=[];
    for(const exportFormat of ['jpeg','png','tiff'])outputs.push(await images.exportImage(record,{exportFormat,holes:'transparent',longEdge:1200},target));
    const {versions}=require('sharp');
    const sharpBinary=Object.keys(require.cache).find(file=>/^sharp.*\.node$/.test(path.basename(file)));
    if(process.platform==='win32'&&app.isPackaged){
      const addonDir=path.resolve(__dirname,'../node_modules/@img',`sharp-win32-${process.arch}`);
      if(!sharpBinary?.startsWith(addonDir+path.sep))throw new Error('Bundled Windows Sharp addon was not loaded');
      if(process.arch==='x64'&&outputs.some(output=>output.compositor!=='vulkan'))throw new Error('Windows GPU export compositing was not used');
    }
    const report={version:app.getVersion(),electron:process.versions.electron,platform:process.platform,arch:process.arch,packaged:app.isPackaged,sharp:{version:versions.sharp,libvips:versions.vips,binary:sharpBinary},native:require('../src/native-material.cjs').getInfo(),paths:{workspace,userData:app.getPath('userData'),sessionData:app.getPath('sessionData'),temp:app.getPath('temp'),logs:app.getPath('logs'),crashDumps:app.getPath('crashDumps'),defaultOutput:preferences.defaultOutput},outputs};
    const physicalWorkspace=await fsp.realpath(workspace);
    for(const p of Object.values(report.paths)){
      if(p===workspace||p.startsWith(workspace+path.sep))continue;
      // Electron can canonicalize paths such as /tmp and /private/tmp differently.
      const physicalPath=await fsp.realpath(p);
      if(physicalPath!==physicalWorkspace&&!physicalPath.startsWith(physicalWorkspace+path.sep))throw new Error('A runtime data directory escaped the workspace: '+p);
    }
    await fsp.writeFile(path.join(target,'report.json'),JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));app.quit();
  }else await createWindow();
}).catch(e=>{if(process.argv.includes('--verify-build')){console.error(e);app.exit(1);}else{dialog.showErrorBox('Film Edge 无法启动',`${e.message}\n\n数据目录：${dataDir}`);app.quit();}});
app.on('window-all-closed',()=>app.quit());
app.on('before-quit',()=>require('../src/native-material.cjs').dispose());
app.on('activate',()=>{if(!BrowserWindow.getAllWindows().length)createWindow();});
